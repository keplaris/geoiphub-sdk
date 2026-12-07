# Contributing

Thanks for helping. During the beta we welcome issues, docs fixes and focused pull requests.

New to the code? Start with `docs/DEVELOPING.md`: the big picture, the repository map, how to build and test
each platform, and how to add a signal.

## Rules

- **Protocol first.** A change that touches what the SDK sends or receives starts in `protocol/`: schemas,
  samples, the data map and, for new detections, the reason catalogue. `node tools/validate-protocol.mjs`
  must pass. The server ships support before any SDK sends a new field (`protocol/VERSIONING.md`).
- **Every new field needs a data-map row** (purpose, retention, store-form category). The validator refuses
  a field without one.
- **Same API on every platform.** Public API changes start in `spec/SDK-API.md`.
- **No new permissions** without an issue and a maintainer decision. No runtime permission prompts, ever.
- **Never collect**: advertising ids, hardware ids, phone numbers, installed app lists, clipboard, key
  values, screen content (see `protocol/data-map/DATA-MAP.md`).
- No code comments; clear names instead. Follow the style of nearby code.
- Tests for everything. The SDK must never throw into the host app.

## Pull requests

1. Open an issue first for anything bigger than a small fix.
2. One topic per pull request, with tests.
3. CI must be green (contract tests plus the platform jobs you touched).
4. Sign your commits (`git commit -s`) to certify the Developer Certificate of Origin.

## Not here

Tamper probes live in a closed module and are not open to contributions. Scoring runs on our servers.
