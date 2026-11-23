import assert from "node:assert/strict";
import { readdirSync, readFileSync } from "node:fs";
import { dirname, join, resolve } from "node:path";
import { test } from "node:test";
import { fileURLToPath } from "node:url";
import { JwksCache, verifyInline, verifyVerdict } from "./verify.mjs";

const here = dirname(fileURLToPath(import.meta.url));
const vectorDir = resolve(process.env.GEOIPHUB_VECTORS ?? join(here, "..", "..", "..", "protocol", "token", "vectors"));
const read = (f) => JSON.parse(readFileSync(f, "utf8"));
const files = readdirSync(vectorDir).filter((f) => f.endsWith(".json")).sort();

test("vector directory is not empty", () => assert.ok(files.length > 0));

for (const f of files) {
  const v = read(join(vectorDir, f));
  test(v.name, () => {
    const jwks = read(resolve(vectorDir, v.jwks));
    const o = v.verify;
    const r = v.proof
      ? verifyInline(v.token, v.proof, { jwks, appKeys: o.appKeys, now: o.now, allowTest: o.allowTest, method: v.request.method, url: v.request.url, seenJti: new Set() })
      : verifyVerdict(v.token, { jwks, appKeys: o.appKeys, now: o.now, allowTest: o.allowTest, action: o.action, nonce: o.nonce });
    assert.equal(r.ok ? "valid" : r.error, v.expect);
  });
}

test("proof replay is refused", () => {
  const v = read(join(vectorDir, "inline-valid.json"));
  const jwks = read(resolve(vectorDir, v.jwks));
  const seenJti = new Set();
  const opts = { jwks, appKeys: v.verify.appKeys, now: v.verify.now, method: v.request.method, url: v.request.url, seenJti };
  assert.equal(verifyInline(v.token, v.proof, opts).ok, true);
  assert.equal(verifyInline(v.token, v.proof, opts).error, "proof_replay");
});

test("jwks cache refetches on unknown kid at most every 5 minutes", async () => {
  const v = read(join(vectorDir, "verdict-unknown-kid.json"));
  const jwks = read(resolve(vectorDir, v.jwks));
  let clock = 1000;
  let fetches = 0;
  const cache = new JwksCache({ fetchJwks: async () => (fetches++, jwks), clock: () => clock });
  await cache.forToken(v.token);
  clock += 60;
  await cache.forToken(v.token);
  assert.equal(fetches, 1);
  clock += 300;
  await cache.forToken(v.token);
  assert.equal(fetches, 2);
});
