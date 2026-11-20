# Contract samples

Layout: `<group>/valid/*.json`, `<group>/invalid/*.json`, `<group>/forward/*.json`. `manifest.json` maps
each group to its schema (`schema`) and to extra schemas every valid sample must also match (`also`, for
example the client or server message envelope).

| Folder | Rule |
|---|---|
| `valid/` | Must pass strict validation. SDKs must parse every server sample and be able to produce every client shape |
| `invalid/` | Must fail strict validation. The file name says why. Server parsers refuse them as described below |
| `forward/` | A message from a newer protocol minor: fails strict validation (unknown field) and passes lenient validation. Receivers must accept it and ignore the unknown field |

How each side uses them:

- **SDKs (Kotlin, Swift, wrappers):** load `server/**/valid` and `server/**/forward` and check the parser
  accepts them without error; serialise the SDK's own messages in unit tests and validate them against the
  client schemas (copy this folder into test resources at build time; do not fork it).
- **Core and edge:** every `client/**/valid` must pass `edge/src/protocol.ts` and core normalisation.
  Receivers ignore unknown fields, so an `invalid/` sample whose only fault is an unknown field (for example
  `client/fp/invalid/raw-android-id.json`) is a producer rule: the SDK must never send it and the server
  drops the extra field. Every other `client/**/invalid` sample (it also fails lenient validation) must be
  refused with `bad_message` or `bad_website`. `node tools/validate-protocol.mjs --list-lenient` prints which
  is which.
- **Verifiers and docs:** `token/vectors/` (see `../token/TOKEN-SPEC.md`).
