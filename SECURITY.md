# Security policy

## Reporting a vulnerability

Email **security@geoiphub.com** with a description, the affected version and steps to reproduce. Do not open
a public issue for a vulnerability.

- We answer within 2 working days and give a fix plan within 10 working days.
- We credit reporters in the release notes unless you ask us not to.
- Please give us 90 days, or until a fix ships, before public disclosure.

## Scope

- The SDKs and wrappers in this repository and the published packages.
- Token signing and verification (`protocol/token/`).
- Ways to make the SDK leak data it should not send (see `protocol/data-map/`).

Bypassing a detection is expected and not a vulnerability by itself; if you find a cheap, general bypass,
report it the same way so we can improve the checks.

## Supported versions

During the beta only the latest 0.9.x release gets fixes.

## Test keys

`protocol/token/test-keys.json` is a published test key pair. No GeoIPHub service trusts it.
