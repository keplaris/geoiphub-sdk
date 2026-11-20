import { existsSync, readdirSync, readFileSync, statSync, writeFileSync, mkdirSync } from "node:fs";
import { dirname, join, relative, resolve, sep } from "node:path";
import { fileURLToPath } from "node:url";
import { SchemaSet, readJson, walkFiles } from "./lib/schema.mjs";
import { decode, verifyInline, verifyToken } from "./lib/jose.mjs";
import { PRIVACY_PRESETS, renderDataMap, renderPreset, renderReasons, renderXcprivacy } from "./lib/render.mjs";

const repo = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const protocol = join(repo, "protocol");
const WRITE = process.argv.includes("--write");
const LIST_LENIENT = process.argv.includes("--list-lenient");
const producerOnly = [];
const BETA_LIVE = ["app_cert_mismatch", "app_key_attest_failed", "app_unrecognized"];
const UNSAMPLED = ["client/message.schema.json", "server/message.schema.json", "token/claims-common.schema.json", "common.schema.json"];
const failures = [];
const stats = { schemas: 0, valid: 0, invalid: 0, forward: 0, vectors: 0, reasons: 0, dataMap: 0, generated: 0 };
const fail = (m) => failures.push(m);
const rel = (p) => relative(repo, p).split(sep).join("/");

const set = new SchemaSet(join(protocol, "schemas"));
stats.schemas = set.docs.size;
for (const p of set.problems) fail(`schema ${p}`);

const manifest = readJson(join(protocol, "samples", "manifest.json"));
const sampleRoot = join(protocol, "samples");
const groups = [];
const findGroups = (dir) => {
  for (const name of readdirSync(dir).sort()) {
    const p = join(dir, name);
    if (!statSync(p).isDirectory()) continue;
    if (["valid", "invalid", "forward"].includes(name)) {
      const g = relative(sampleRoot, dir).split(sep).join("/");
      if (!groups.includes(g)) groups.push(g);
    } else findGroups(p);
  }
};
findGroups(sampleRoot);

const reasonCodesInSamples = new Set();
const collectReasons = (v) => {
  if (Array.isArray(v)) v.forEach(collectReasons);
  else if (v && typeof v === "object") {
    for (const [k, x] of Object.entries(v)) {
      if (k === "r" && Array.isArray(x)) x.forEach((c) => reasonCodesInSamples.add(c));
      else collectReasons(x);
    }
  }
};

const sampledSchemas = new Set();
for (const g of groups) {
  const m = manifest[g];
  if (!m) {
    fail(`samples/${g}: not in manifest.json`);
    continue;
  }
  for (const kind of ["valid", "invalid", "forward"]) {
    const dir = join(sampleRoot, g, kind);
    if (!existsSync(dir)) continue;
    for (const f of readdirSync(dir).filter((x) => x.endsWith(".json")).sort()) {
      const file = join(dir, f);
      let data;
      try {
        data = readJson(file);
      } catch (e) {
        fail(`${rel(file)}: not JSON`);
        continue;
      }
      const name = rel(file);
      let errs;
      try {
        errs = set.validate(m.schema, data);
      } catch (e) {
        fail(`${name}: ${e.message}`);
        continue;
      }
      if (kind === "valid") {
        stats.valid++;
        sampledSchemas.add(m.schema.split("#")[0]);
        if (errs.length) fail(`${name}: should be valid: ${errs.slice(0, 4).join("; ")}`);
        for (const also of m.also || []) {
          const e2 = set.validate(also, data);
          if (e2.length) fail(`${name}: should also match ${also}: ${e2.slice(0, 3).join("; ")}`);
        }
        collectReasons(data);
      } else if (kind === "invalid") {
        stats.invalid++;
        if (!errs.length) fail(`${name}: should be invalid but validates`);
        else if (set.validate(m.schema, data, { lenient: true }).length === 0) producerOnly.push(name);
      } else {
        stats.forward++;
        if (!errs.length) fail(`${name}: forward sample must fail strict validation`);
        const lenient = set.validate(m.schema, data, { lenient: true });
        if (lenient.length) fail(`${name}: forward sample must pass lenient validation: ${lenient.slice(0, 3).join("; ")}`);
      }
    }
  }
}
for (const g of Object.keys(manifest)) if (!groups.includes(g)) fail(`manifest.json: group ${g} has no sample folder`);
for (const f of walkFiles(join(protocol, "schemas"), ".schema.json")) {
  const r = relative(join(protocol, "schemas"), f).split(sep).join("/");
  if (r.startsWith("meta/") || UNSAMPLED.includes(r)) continue;
  if (!sampledSchemas.has(r)) fail(`schemas/${r}: no valid sample`);
}

const catalogue = readJson(join(protocol, "reasons", "catalogue.json"));
for (const e of set.validate("meta/reason-catalogue.schema.json", catalogue)) fail(`reasons/catalogue.json: ${e}`);
const appCodes = catalogue.reasons.map((r) => r.code);
const webCodes = catalogue.reused_web_reasons.map((r) => r.code);
const allCodes = new Set([...appCodes, ...webCodes]);
stats.reasons = appCodes.length;
if (new Set(appCodes).size !== appCodes.length) fail("reasons: duplicate app reason code");
for (const c of webCodes) if (appCodes.includes(c)) fail(`reasons: ${c} is both an app reason and a reused web reason`);
const live = catalogue.reasons.filter((r) => r.status === "beta-live").map((r) => r.code).sort();
if (live.join() !== [...BETA_LIVE].sort().join()) fail(`reasons: beta-live set must be ${BETA_LIVE.join(", ")}, got ${live.join(", ")}`);
for (const r of catalogue.reasons) {
  if (r.customer_set && r.weight !== null) fail(`reasons: ${r.code} is customer-set and must have weight null`);
  if (!r.customer_set && r.weight === null) fail(`reasons: ${r.code} needs a weight`);
  if (r.trust && !(r.weight < 0)) fail(`reasons: trust reason ${r.code} needs a negative weight`);
}
for (const c of reasonCodesInSamples) if (!allCodes.has(c) && !/^a[0-9]$/.test(c)) fail(`samples: reason ${c} is not in the catalogue`);

const known = { all: new Set(), leaf: new Set() };
const collectPaths = (node, file, prefix) => {
  if (node.$ref) {
    const r = set.resolveRef(file, node.$ref);
    return collectPaths(r.node, r.file, prefix);
  }
  let children = false;
  if (node.properties) {
    for (const [k, v] of Object.entries(node.properties)) {
      if (k === "t") continue;
      children = true;
      const p = `${prefix}.${k}`;
      known.all.add(p);
      if (!collectPaths(v, file, p)) known.leaf.add(p);
    }
  }
  for (const k of ["oneOf", "anyOf"]) {
    if (node[k]) for (const b of node[k]) if (collectPaths(b, file, prefix)) children = true;
  }
  return children;
};
const roots = [
  ["hello", "client/hello.schema.json"],
  ["fp.app", "client/fp.schema.json#/$defs/app"],
  ["udp", "client/udp.schema.json"],
  ["ev", "client/ev.schema.json"],
  ["account", "client/account.schema.json"],
  ["check", "client/check.schema.json"],
  ["inline", "client/inline.schema.json"],
  ["link", "client/link.schema.json"],
  ["pong", "client/pong.schema.json"],
];
for (const [prefix, ref] of roots) {
  const { file, node } = set.schemaFor(ref);
  known.all.add(prefix);
  collectPaths(node, file, prefix);
}
const dataMap = readJson(join(protocol, "data-map", "data-map.json"));
for (const e of set.validate("meta/data-map.schema.json", dataMap)) fail(`data-map.json: ${e}`);
const mapPaths = dataMap.entries.map((e) => e.path);
stats.dataMap = mapPaths.length;
if (new Set(mapPaths).size !== mapPaths.length) fail("data-map: duplicate path");
const covers = (list, p) => list.some((x) => p === x || p.startsWith(`${x}.`));
for (const p of [...mapPaths, ...dataMap.plumbing]) {
  if (p.startsWith("server.")) continue;
  if (!known.all.has(p)) fail(`data-map: ${p} is not a field of any client message`);
}
for (const leaf of [...known.leaf].sort()) {
  if (!covers(mapPaths, leaf) && !covers(dataMap.plumbing, leaf)) fail(`data-map: field ${leaf} is not described`);
}
for (const r of catalogue.reasons) {
  for (const f of r.facts) if (!known.all.has(f) && !mapPaths.includes(f)) fail(`reasons: ${r.code} names unknown fact ${f}`);
}

const vectorDir = join(protocol, "token", "vectors");
for (const f of readdirSync(vectorDir).filter((x) => x.endsWith(".json")).sort()) {
  const v = readJson(join(vectorDir, f));
  const jwks = readJson(resolve(vectorDir, v.jwks));
  const opts = { ...v.verify, jwks };
  const res = v.proof ? verifyInline(v.token, v.proof, { ...opts, method: v.request.method, url: v.request.url }) : verifyToken(v.token, opts);
  const got = res.ok ? "valid" : res.error;
  stats.vectors++;
  if (got !== v.expect) fail(`token/vectors/${f}: expected ${v.expect}, reference verifier says ${got}`);
  if (v.expect === "valid") {
    const d = decode(v.token);
    const claimsSchema = { "gh-verdict+jwt": "token/verdict-claims.schema.json", "gh-inline+jwt": "token/inline-claims.schema.json", "gh-link+jwt": "token/link-claims.schema.json" }[d.header.typ];
    for (const e of set.validate("token/header.schema.json", d.header)) fail(`token/vectors/${f}: header ${e}`);
    for (const e of set.validate(claimsSchema, d.claims)) fail(`token/vectors/${f}: claims ${e}`);
    collectReasons(d.claims);
    if (v.proof) {
      const p = decode(v.proof);
      for (const e of set.validate("token/proof.schema.json#/$defs/header", p.header)) fail(`token/vectors/${f}: proof header ${e}`);
      for (const e of set.validate("token/proof.schema.json#/$defs/claims", p.claims)) fail(`token/vectors/${f}: proof claims ${e}`);
    }
  }
}
for (const e of set.validate("token/jwks.schema.json", readJson(join(protocol, "token", "test-jwks.json")))) fail(`token/test-jwks.json: ${e}`);

const generated = [
  [join(protocol, "reasons", "README.md"), renderReasons(catalogue)],
  [join(protocol, "data-map", "DATA-MAP.md"), renderDataMap(dataMap)],
  [join(repo, "docs", "privacy", "generated", "PrivacyInfo.xcprivacy"), renderXcprivacy(dataMap, PRIVACY_PRESETS["ios-all-options"])],
  ...Object.keys(PRIVACY_PRESETS).map((n) => [join(repo, "docs", "privacy", "generated", `${n}.md`), renderPreset(dataMap, n)]),
];
const shipped = join(repo, "ios", "Sources", "GeoIPHubTraffic", "PrivacyInfo.xcprivacy");
if (existsSync(shipped)) generated.push([shipped, renderXcprivacy(dataMap, PRIVACY_PRESETS["ios-all-options"])]);
for (const [file, text] of generated) {
  stats.generated++;
  if (WRITE) {
    mkdirSync(dirname(file), { recursive: true });
    writeFileSync(file, text);
  } else if (!existsSync(file) || readFileSync(file, "utf8") !== text) {
    fail(`${rel(file)}: out of date, run node tools/validate-protocol.mjs --write`);
  }
}

if (LIST_LENIENT) for (const n of producerOnly) console.log(`producer-only (receivers drop the unknown field): ${n}`);
console.log(`schemas ${stats.schemas}, samples valid ${stats.valid} / invalid ${stats.invalid} / forward ${stats.forward}, token vectors ${stats.vectors}, app reasons ${stats.reasons}, data map rows ${stats.dataMap}, generated files ${stats.generated}${WRITE ? " (written)" : ""}`);
if (failures.length) {
  for (const f of failures) console.error(`FAIL ${f}`);
  console.error(`${failures.length} failure(s)`);
  process.exit(1);
}
console.log("protocol contract OK");
