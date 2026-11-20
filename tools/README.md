# Tools

Node 20 or later. No npm dependencies.

| Command | What |
|---|---|
| `node tools/validate-protocol.mjs` | The contract check CI runs: schema lint, samples (valid / invalid / forward), manifest coverage, reason catalogue, data-map coverage of every client field, token vectors against the reference verifier, generated docs up to date |
| `node tools/validate-protocol.mjs --write` | Regenerate `protocol/reasons/README.md`, `protocol/data-map/DATA-MAP.md`, `docs/privacy/generated/*` and the iOS privacy manifest |
| `node tools/validate-protocol.mjs --list-lenient` | Also list invalid samples that only add unknown fields (receivers drop those fields) |
| `node tools/make-token-vectors.mjs` | Re-sign `protocol/token/vectors/` with the committed test keys |
| `node tools/privacy-answers.mjs --platform android\|ios [options]` | Store-form answers for one configuration |

`lib/schema.mjs` is a small JSON Schema 2020-12 validator. It supports only the keywords the schemas use and
fails on any other keyword, so a schema never silently means less than it says. The one extension is
`x-maxBytes` (UTF-8 size of the JSON value). Other validators (Ajv, networknt, JSONSchema.swift) must be
told to ignore `x-` keywords; with that, they give the same results on these schemas.

`lib/jose.mjs` is the reference token verifier (EdDSA verdict tokens, inline tokens with ES256 proofs).
