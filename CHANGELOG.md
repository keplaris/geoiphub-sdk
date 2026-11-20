# Changelog

All packages in this repository share one version. Format: Keep a Changelog. Versions follow semver; the
beta uses plain `0.9.x` versions (no pre-release suffix) so every package manager resolves them normally.

## [0.9.0] (beta), unreleased

### Added

- Wire protocol 1.0 for app sessions: `hello` with app identity, `fp` app facts, `udp`, `ev`, `account`,
  `check`, `link`, `inline`; server `cfg`, `decision` with monitor / enforce, `verdict`, `link`, `inline`, scoped
  `err`.
- Signed verdict, inline and link tokens (EdDSA, public JWKS), device-bound inline proofs, signed webhooks.
- Reason catalogue for app sessions: 55 app reasons (3 live, the rest in shadow) plus 19 website reasons that
  apply to apps.
- Data map and generated Google Play Data safety and Apple privacy answers.
- Public SDK API spec for Android, iOS, React Native (with Expo), Flutter, Capacitor, Kotlin Multiplatform
  and Unity.
- Contract validator, token test vectors and CI skeleton.
