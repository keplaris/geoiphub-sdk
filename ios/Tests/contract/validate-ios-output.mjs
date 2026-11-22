import { existsSync, readdirSync, readFileSync } from "node:fs";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { SchemaSet } from "../../../tools/lib/schema.mjs";
import { accountHash, verifyInline } from "../../../tools/lib/jose.mjs";
import { createHash, createHmac } from "node:crypto";

const repo = resolve(dirname(fileURLToPath(import.meta.url)), "../../..");
const out = resolve(process.argv[2] || join(repo, ".build/ios-contract"));
const set = new SchemaSet(join(repo, "protocol/schemas"));
const failures = [];
let checked = 0;

if (!existsSync(out)) {
  console.error(`no output folder ${out}; run the iOS tests first`);
  process.exit(1);
}

for (const f of readdirSync(out).filter((x) => x.endsWith(".json")).sort()) {
  const { schema, value } = JSON.parse(readFileSync(join(out, f), "utf8"));
  const errs = set.validate(schema, value);
  checked++;
  if (errs.length) failures.push(`${f} vs ${schema}: ${errs.slice(0, 4).join("; ")}`);
  if (schema !== "client/message.schema.json" && value.t) {
    const env = set.validate("client/message.schema.json", value);
    if (env.length) failures.push(`${f} vs client/message.schema.json: ${env.slice(0, 2).join("; ")}`);
  }
}

const derivedFile = join(out, "derived.vectors");
if (existsSync(derivedFile)) {
  const d = JSON.parse(readFileSync(derivedFile, "utf8"));
  const b64 = (buf) => Buffer.from(buf).toString("base64url");
  if (accountHash(d.accountHash.appKey, d.accountHash.accountId) !== d.accountHash.value) failures.push("account hash differs from the reference");
  if (b64(createHmac("sha256", d.keyed.appKey).update(d.keyed.message).digest()) !== d.keyed.value) failures.push("keyed hash differs from the reference");
  const b = d.binding;
  const bind = createHash("sha256").update(`gh-check-v1\n${b.sid}\n${b.id}\n${b.action}\n${b.nonce ?? ""}\n${b.serverNonce}`).digest("hex");
  if (bind !== b.value) failures.push("check binding differs from the reference");
  const tp = b64(createHash("sha256").update(JSON.stringify({ crv: "P-256", kty: "EC", x: d.thumbprint.x, y: d.thumbprint.y })).digest());
  if (tp !== d.thumbprint.value) failures.push("jwk thumbprint differs from the reference");
  checked += 4;
} else failures.push("derived.vectors missing");

const proofFile = join(out, "inline.proof");
if (existsSync(proofFile)) {
  const p = JSON.parse(readFileSync(proofFile, "utf8"));
  const jwks = JSON.parse(readFileSync(join(repo, "protocol/token/test-jwks.json"), "utf8"));
  const r = verifyInline(p.token, p.proof, { jwks, appKeys: ["ak_Q2hhbmdlTWVJblRlc3RzMDEx"], now: p.now, method: p.method, url: p.url, seenJti: new Set() });
  if (!r.ok) failures.push(`SDK inline proof refused by the reference verifier: ${r.error}`);
  checked++;
} else failures.push("inline.proof missing");

if (failures.length) {
  console.error(failures.join("\n"));
  console.error(`\n${failures.length} problem(s) in ${checked} checks`);
  process.exit(1);
}
console.log(`iOS contract output OK: ${checked} checks`);
