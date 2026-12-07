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
- `poll` message for answers over the HTTPS fallback.
- `motionOnCheck` option (`sensitive` by default, `always`, `never`): `check()` is fast by default and waits for
  a 1.0 s motion window (hard cap 1.5 s) only for sensitive actions.
- Minimum OS: Android API 23, iOS 15.
- Retention: session data is kept for the plan's history window (7, 30 or 365 days), then deleted. The keyed
  install link record is deleted 12 months after the install was last seen.
- Flutter: the action enum is `GeoIPHubAction`. Unity: the static class is `GeoIPHubTraffic` in
  `GeoIPHub.Traffic`. Kotlin Multiplatform: `setLocation` on iOS.

### Known gaps

- Size. The Android release AAR is 194.3 KB, over the 150 KB target. The iOS arm64 slice is 580.5 KB with the
  Swift Package Manager default (-O) and 505.5 KB with -Osize, which the React Native, Flutter and Capacitor pods
  now use for Release builds (measured on the GitHub macOS 26 runner; Xcode 27.2 gives 566.5 KB and 491.9 KB).
  The target is 500 KB. CI gates are set just above the real sizes (Android 200 KB, iOS 600 KB at -O and
  520 KB at -Osize) so the numbers cannot grow unnoticed.
