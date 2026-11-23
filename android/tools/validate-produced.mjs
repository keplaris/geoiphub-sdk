import { readdirSync, statSync } from "node:fs";
import { dirname, join, relative, resolve, sep } from "node:path";
import { fileURLToPath } from "node:url";
import { SchemaSet, readJson } from "../../tools/lib/schema.mjs";

const here = dirname(fileURLToPath(import.meta.url));
const protocol = resolve(here, "..", "..", "protocol");
const out = resolve(process.argv[2] ?? join(here, "..", "traffic", "build", "contract"));
const set = new SchemaSet(join(protocol, "schemas"));
const manifest = readJson(join(protocol, "samples", "manifest.json"));

const files = [];
const walk = (d) => {
  for (const n of readdirSync(d).sort()) {
    const p = join(d, n);
    if (statSync(p).isDirectory()) walk(p);
    else if (n.endsWith(".json")) files.push(p);
  }
};
try {
  walk(out);
} catch {
  console.error(`no produced messages in ${out}; run the unit tests first`);
  process.exit(1);
}
if (files.length === 0) {
  console.error(`no produced messages in ${out}`);
  process.exit(1);
}

let failed = 0;
for (const f of files) {
  const group = relative(out, dirname(f)).split(sep).join("/");
  const m = manifest[group];
  if (!m) {
    console.error(`${group}: not a sample group in manifest.json`);
    failed++;
    continue;
  }
  const data = readJson(f);
  const errs = [...set.validate(m.schema, data), ...m.also.flatMap((s) => set.validate(s, data))];
  if (errs.length) {
    failed++;
    console.error(`FAIL ${group}/${relative(dirname(f), f)}: ${errs.slice(0, 5).join("; ")}`);
  }
}
console.log(`android produced messages: ${files.length} checked, ${failed} failed`);
process.exit(failed ? 1 : 0);
