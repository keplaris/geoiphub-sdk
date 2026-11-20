# Protocol versioning

## Version fields

| Field | Meaning | Today |
|---|---|---|
| `hello.v` | Transport version. Changes only for a breaking change | `1` |
| `hello.pv` | Protocol minor version of the sender, read as `1.<pv>` | `0` (protocol 1.0) |
| Token claim `pv` | Claim set version, `"1.<minor>"` | `"1.0"` |
| `catalogue.json` / `data-map.json` `version` | Same `1.<minor>` as the protocol that introduced the newest entry | `1.0` |
| Package versions | SDK release version, independent of the protocol | `0.9.0` |

SDK 0.9.0 speaks protocol 1.0.

## Compatible (minor) changes

Bump `pv` by one. Allowed:

- a new optional field in any message, token or API body;
- a new message type;
- a new enum value, if old receivers can map it to the safe default (section 1 of `README.md`);
- a new reason code, or a new data-map row for a new field.

Every receiver already ignores unknown fields and message types, so old SDKs and old servers keep working.

## Breaking (major) changes

Anything else: removing or renaming a field, changing a type or a meaning, a new required field, a new
signing algorithm without a transition period.

- A breaking change gets `v: 2` and its own schema folder (`schemas/v2/`).
- **The server accepts v1 and v2 side by side for at least 12 months after the first SDK that sends v2 is
  released.** Apps stay installed for years, so the window counts from the SDK release, not from the server
  change.
- The server never answers "please upgrade". An old SDK always fails open.
- Token claims follow the same rule: a verifier that knows `pv` 1.x keeps working for every 1.x token.

## Order of a change

1. Change the schemas, samples, catalogue and data map here. `node tools/validate-protocol.mjs` must pass.
2. Ship the server (edge and core) that accepts the new fields.
3. Ship the SDKs that send them.

An SDK must never be released with a field the production server does not accept.

## Deprecation

A field to be removed in the next major is marked `"deprecated": true` in its schema for at least one minor
release, and listed in `CHANGELOG.md`.
