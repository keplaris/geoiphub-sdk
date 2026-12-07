# Privacy form helper

Your app must declare what the SDK collects. The answers depend on which options you turn on, so they are
generated from the data map (`../../protocol/data-map/data-map.json`), never written by hand.

## Ready-made answers

| Configuration | Google Play Data safety | Apple App Privacy |
|---|---|---|
| Default options | `generated/android-default.md` | `generated/ios-default.md` |
| Every option on | `generated/android-all-options.md` | `generated/ios-all-options.md` |
| Child-directed app | `generated/android-child.md` | `generated/ios-child.md` |

The iOS SDK ships `generated/PrivacyInfo.xcprivacy` inside the binary. You do not add it yourself.

## Your exact configuration

```bash
node tools/privacy-answers.mjs --platform android --account --inline
node tools/privacy-answers.mjs --platform ios --touch --loc
node tools/privacy-answers.mjs --platform ios --xcprivacy
```

Flags: `--touch` (touch behaviour), `--a11y` (accessibility summary, Android), `--ra-q` (remote-access app
check, Android), `--loc` (host location), `--account` (`identify()`), `--inline` (inline mode), `--child`,
`--no-integrity`. The dashboard shows the same answers for each app (beta workstream W11 reuses
`tools/lib/render.mjs`).

## What the answers rest on

- Every purpose is fraud prevention and security. Data is not shared, not sold, not used for advertising or
  tracking. GeoIPHub processes it for you; you are the controller.
- Retention: session data is kept for the history window of your GeoIPHub plan, then deleted: 7 days on Free,
  30 days on Starter, 365 days on Business and Enterprise (an Enterprise contract can set another window).
  Daily per-IP counts (no device or account data) are kept for 35 days. The keyed install link record is kept while the install is
  active and deleted 12 months after it was last seen. Details per field: the data map.
- Apple: "App Functionality" covers fraud prevention and security. No tracking, so no ATT prompt.
- Google: SDK data counts as your app's data. "Fraud prevention, security, and compliance" is the purpose.
- The data-type mapping for device environment facts (Diagnostics) and the Apple wording must be checked
  against the store forms at release; that check is on the beta launch list.
