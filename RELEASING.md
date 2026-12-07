# Releasing the GeoIPHub app SDK

This guide is for the owner. It has two parts:

- **Part A**: create every account and secret once.
- **Part B**: release a version (0.9.0 first).

Short rule: never paste a secret into a file, an issue, a pull request or a chat. Secrets go only into
GitHub settings (Settings > Secrets and variables > Actions) or into a password manager.

## What publishes what today

Read this table first. It shows what the workflows in this repository and in the private integrity
repository really do. "Manual" means no workflow exists yet, so a person runs the step.

| Package | Registry | How it is published today | Secrets used |
|---|---|---|---|
| `com.geoiphub:traffic-android` | Maven Central | `android.yml`, job `publish`, on a tag | `SIGNING_KEY`, `SIGNING_PASSWORD`, `MAVEN_CENTRAL_USERNAME`, `MAVEN_CENTRAL_PASSWORD` |
| `com.geoiphub:traffic-kmp` | Maven Central | **Manual. No publish job exists yet.** | none yet |
| `com.geoiphub:traffic-integrity` (closed) | Maven Central | **Manual. No publish job exists yet** in the integrity repo | none yet |
| `GeoIPHubTraffic` (iOS) | Swift Package Manager (this Git repo) | The Git tag is the release. `ios.yml`, job `release`, checks the version and prints the `Package.swift` line for the integrity binary | `GITHUB_TOKEN` only (automatic) |
| `GeoIPHubIntegrity.xcframework.zip` (closed) | GitHub Release of this repo | **Manual upload.** The integrity repo CI builds it as a build artifact but does not upload it | none yet |
| `@geoiphub/traffic-react-native` | npm | **Manual. No publish job exists yet.** | none yet |
| `@geoiphub/traffic-capacitor` | npm | **Manual. No publish job exists yet.** | none yet |
| `geoiphub_traffic` (Flutter) | pub.dev | **Manual. No publish job exists yet.** | none yet |
| `com.geoiphub.traffic` (Unity) | OpenUPM and Git URL | OpenUPM builds new Git tags by itself after a one-time submission | none |

Other secrets in the workflows:

| Repository | Workflow | Name | Kind | Needed for |
|---|---|---|---|---|
| `keplaris/geoiphub-sdk` | `android.yml` | `MAVEN_PUBLISH_ENABLED` | **variable** (not a secret), value `true` | Turns on the `publish` job. Without it the job is skipped |
| `keplaris/geoiphub-sdk` | `android.yml` | `maven-central` | **environment** | The `publish` job runs in this environment. Put the four Maven secrets here |
| `keplaris/geoiphub-sdk` | `wrappers.yml` | `UNITY_LICENSE`, `UNITY_EMAIL`, `UNITY_PASSWORD` | secrets, optional | Unity EditMode tests. Without them the job prints "skipped" and passes |
| `keplaris/geoiphub-sdk-integrity` | `android.yml`, `ios.yml` | none | | The integrity workflows use no secrets today |

The integrity repository README lists secrets for a future release job (`MAVEN_CENTRAL_USERNAME`,
`MAVEN_CENTRAL_PASSWORD`, `SIGNING_KEY`, `SIGNING_PASSWORD`, `IOS_RELEASE_TOKEN`, an Apple signing
certificate). **No workflow uses them yet.** Do not create them until that job exists.

---

# Part A: accounts and secrets

Do the steps in this order. Some take days (D-U-N-S, Apple and Google checks), so start A1 first.

## A1. D-U-N-S number for Keplaris

**What it is for.** Apple and Google need it to verify an organization account.

**Cost.** Free.

**Steps.**

1. Open https://developer.apple.com/enroll/duns-lookup/ and search for Keplaris.
2. If Keplaris is listed, write down the number.
3. If not, ask for one on the same page. Use the exact legal name and address of the company.
4. Wait. It can take up to 30 days. Apple can use the new number about 2 business days after you get it.

**Give back to us.** Nothing. Keep the number for A2 and A3.

**Gotchas.** The legal name must match everywhere: D-U-N-S, Apple, Google, the website footer.

## A2. Apple Developer Program (organization)

**What it is for.**

- Testing App Attest and DeviceCheck on real iPhones with the sample app.
- Signing the closed `GeoIPHubIntegrity.xcframework`, if we decide to sign it. Today no workflow signs it.
- The SDK itself does not need Apple to publish. Swift Package Manager installs it from this Git repository.

**Cost.** 99 USD per year.

**Steps.**

1. Create or use an Apple Account for the company (not a personal one). Turn on two-factor authentication.
2. Open https://developer.apple.com/programs/enroll/ and choose **Organization**.
3. Enter the D-U-N-S number from A1, the legal name and a company website (`https://geoiphub.com`).
4. Apple may phone you to confirm you can sign for the company. Answer that call.
5. Pay the fee.
6. When the account is active, note the **Team ID** (Membership details page).

**App Attest and DeviceCheck keys.** The server checks App Attest with Apple's public root, so GeoIPHub
needs no key for it. DeviceCheck keys belong to each customer: the customer uploads their own key in the
dashboard (`docs/integration/ios.md`). For our own sample app tests only:

1. Open https://developer.apple.com/account/resources/authkeys/list.
2. Create a key with **DeviceCheck** enabled. Download the `.p8` file once. Store it in the password manager.

**Give back to us.** The Team ID (not secret). No GitHub secret is needed today.

**Gotchas.**

- If we later sign the xcframework in CI, the integrity repo needs a new job and new secrets. Tell us first;
  we will add the job and give you the exact secret names.
- Renew every year. If the membership ends, signing stops working.

## A3. Google Play Console (organization)

**What it is for.** Testing Play Integrity with our sample app, and the Play SDK Console (A4).

**Cost.** 25 USD, one time.

**Steps.**

1. Use a company Google account with two-step verification.
2. Open https://play.google.com/console/signup and choose **An organization**.
3. Enter the D-U-N-S number, legal name, address, website and a contact phone and email.
4. Google verifies the organization and the contact details. This can take several days.
5. Pay the fee.

**Give back to us.** Nothing.

**Gotchas.** The organization name and address must match the D-U-N-S record exactly, or verification fails.

## A4. Play SDK Console (SDK Index)

**What it is for.** It lists our Android SDK in Google Play SDK Index. App developers then see our SDK in
Play Console, and we can send them messages about versions.

**Cost.** Free.

**Steps.**

1. Do this after the first Maven Central release (Part B), because Google looks for the published package.
2. Open https://play.google.com/sdk-console/ with the same company Google account.
3. Create an organization profile for Keplaris / GeoIPHub.
4. Register the SDK: Maven coordinates `com.geoiphub:traffic-android`. Prove ownership as the console asks.
5. Fill in the data safety section using `docs/privacy/generated/android-default.md`.

**Give back to us.** Nothing.

**Gotchas.** Register only the open SDK first. Add `com.geoiphub:traffic-integrity` when it is on Maven Central.

## A5. Google Cloud project for Play Integrity

**What it is for.** The server decodes Play Integrity tokens with **our** Google service account. Each
customer gives that service account access to their own Cloud project in the dashboard
(`docs/integration/android.md`). The server reads the key from the environment variable
`TRAFFIC_ANALYZER_PLAY_SERVICE_ACCOUNT` (the JSON key, or its base64). This is a **server** setting, not a
GitHub secret.

**Cost.** Free for normal use. The Play Integrity API has a free daily quota.

**Steps.**

1. Open https://console.cloud.google.com/projectcreate and create a project, for example `geoiphub-play-integrity`.
2. Open https://console.cloud.google.com/apis/library/playintegrity.googleapis.com and click **Enable**.
3. Open https://console.cloud.google.com/iam-admin/serviceaccounts and create a service account, for example
   `play-integrity-decoder`. It needs no project role.
4. On the service account, open **Keys > Add key > Create new key > JSON**. The file downloads once.
5. Store the file in the password manager.
6. For our own sample app: in Play Console, link this Cloud project to the sample app (App integrity page).

**Give back to us.** Put the JSON (or its base64) into the core server environment as
`TRAFFIC_ANALYZER_PLAY_SERVICE_ACCOUNT`. Tell us the service account email (not secret); customers need it.

**Gotchas.**

- Never put this JSON into GitHub. It is not used by any workflow.
- Rotate the key once a year: create a new key, update the server, then delete the old key.

## A6. Maven Central (Sonatype Central Portal)

**What it is for.** Publishing `com.geoiphub:traffic-android`, `traffic-kmp` and `traffic-integrity`.

**Cost.** Free.

**Steps: account and namespace.**

1. Open https://central.sonatype.com/ and sign up with the company email (or with the company GitHub account).
2. Open https://central.sonatype.com/publishing/namespaces and click **Add Namespace**. Enter `com.geoiphub`.
3. The portal shows a **verification key**. Add a DNS **TXT** record on `geoiphub.com` (root, name `@`)
   with that key as the value. Our DNS is in Cloudflare.
4. Wait a few minutes. Click **Verify Namespace**. The status becomes "Verified".
5. You can delete the TXT record after the namespace is verified.

**Steps: user token.**

1. Open https://central.sonatype.com/usertoken (Account > Generate User Token).
2. Copy the **username** and **password** of the token. They are shown only once.

**Steps: GPG signing key.** Maven Central needs every file signed.

1. Install GnuPG (`brew install gnupg`).
2. Run `gpg --full-generate-key`. Choose RSA and RSA, 4096 bits, expiry 2 years. Name `GeoIPHub`, email
   `sdk@geoiphub.com`. Set a strong passphrase.
3. Run `gpg --list-secret-keys --keyid-format LONG` and copy the long key id.
4. Upload the public key: `gpg --keyserver keyserver.ubuntu.com --send-keys <KEY_ID>`.
   Also upload it to https://keys.openpgp.org/upload (export it with `gpg --armor --export <KEY_ID>`).
5. Export the private key as text: `gpg --armor --export-secret-keys <KEY_ID> > private.asc`.
6. Make a revocation certificate and keep it with the key in the password manager. Then delete `private.asc`.

**Give back to us.** In `keplaris/geoiphub-sdk`:

1. Settings > Environments > **New environment** named `maven-central`. Add yourself as a required reviewer.
2. In that environment, add four secrets:
   - `MAVEN_CENTRAL_USERNAME`: the token username.
   - `MAVEN_CENTRAL_PASSWORD`: the token password.
   - `SIGNING_KEY`: the full text of `private.asc` (from `-----BEGIN PGP PRIVATE KEY BLOCK-----` to the end).
   - `SIGNING_PASSWORD`: the GPG passphrase.
3. Settings > Secrets and variables > Actions > **Variables** > New repository variable:
   `MAVEN_PUBLISH_ENABLED` = `true`. Set it only when you are ready to release.

**Gotchas.**

- The `publish` job uploads with `publishingType=USER_MANAGED`. Nothing goes public until you click
  **Publish** on https://central.sonatype.com/publishing/deployments. Before that you can click **Drop**.
- A published version can never be changed or deleted. A fix needs a new version.
- `traffic-kmp` and `traffic-integrity` have no publish job and their POMs are not ready: Central requires
  `developers` and `scm` in every POM (missing in `traffic-kmp`) and a sources jar and a javadoc jar
  (missing in `traffic-integrity`). We must fix this before they can be published.
- The GPG key expires. Extend it before the date and upload the public key again.

## A7. npm (`@geoiphub`)

**What it is for.** `@geoiphub/traffic-react-native` and `@geoiphub/traffic-capacitor`.

**Cost.** Free for public packages.

**Steps.**

1. Create a company account on https://www.npmjs.com/signup. Turn on two-factor authentication
   (security key or authenticator app).
2. Open https://www.npmjs.com/org/create and create the organization `geoiphub` (free plan, public packages).
3. Publish the first version by hand (Part B, step B7). Trusted publishing can be set only on a package
   that already exists.
4. After the first publish, open each package on npmjs.com > **Settings** > **Trusted publishing**, choose
   GitHub Actions, organization `keplaris`, repository `geoiphub-sdk`, and the workflow file name we will add.

**Give back to us.** Nothing today. **There is no npm publish job yet.** With trusted publishing the job
needs no npm secret (it uses GitHub OIDC). If you prefer a token, tell us and we will name the secret in the
job; do not create one before that.

**Gotchas.**

- `npm unpublish` works only within 72 hours and only if no other package depends on the version. Use
  `npm deprecate` instead.
- `npm pack` runs `prepack`, which copies the iOS sources into the package. Run it from the repository, not
  from a copy of the folder.

## A8. pub.dev (verified publisher `geoiphub.com`)

**What it is for.** The Flutter package `geoiphub_traffic`, shown as published by `geoiphub.com`.

**Cost.** Free.

**Steps: verify the domain.**

1. Open https://search.google.com/search-console with the company Google account.
2. Add a **Domain** property `geoiphub.com`. Google gives a DNS TXT record.
3. Add that TXT record in Cloudflare. Click **Verify** in Search Console.

**Steps: create the publisher.**

1. Open https://pub.dev/create-publisher with the same Google account.
2. Enter `geoiphub.com`. pub.dev checks Search Console and creates the verified publisher.

**Steps: automated publishing.**

1. Publish the first version by hand (Part B, step B8). pub.dev settings exist only for a package that exists.
2. Move the package to the publisher: https://pub.dev/packages/geoiphub_traffic/admin > Publisher > `geoiphub.com`.
3. On the same admin page, **Automated publishing** > enable publishing from GitHub Actions. Repository
   `keplaris/geoiphub-sdk`, tag pattern `{{version}}` (our tags are plain `0.9.0`).

**Give back to us.** Nothing. **There is no pub.dev publish job yet.** Automated publishing uses GitHub OIDC,
so it needs no secret. We will add the job (it must run in the `flutter/` folder).

**Gotchas.**

- pub.dev never deletes a version. You can **retract** a version within 7 days of publishing it.
- Run `flutter/tool/vendor_ios.sh` before publishing. It copies the iOS SDK sources into the plugin.

## A9. CocoaPods: we do not publish to trunk

CocoaPods trunk became read-only on 2 December 2026. We do not publish any pod to trunk.

- **Native iOS apps** install with Swift Package Manager: in Xcode, File > Add Package Dependencies, URL
  `https://github.com/keplaris/geoiphub-sdk`, version `0.9.0`, product `GeoIPHubTraffic`.
- **React Native**: the podspec `GeoIPHubTrafficReactNative.podspec` ships inside the npm package. React
  Native autolinking adds it to the app's Podfile as a local pod. The npm package already contains the iOS
  sources (`prepack` copies them into `ios/GeoIPHubTraffic`).
- **Flutter**: `flutter/ios/geoiphub_traffic.podspec` is a local pod inside the pub.dev package. It compiles
  the copied sources in `ios/GeoIPHubTrafficVendor`.
- **Capacitor**: `GeoiphubTrafficCapacitor.podspec` ships in the npm package. `npx cap sync` adds it as a
  local pod. The sources are copied to `ios/Vendor` by `prepack`. The package also has a `Package.swift`
  for Capacitor projects that use Swift Package Manager.
- The closed integrity framework is copied into these packages only when `GEOIPHUB_INTEGRITY_XCFRAMEWORK`
  points to it at pack time. Without it the SDK still works and sends `integrity_local: null`.

**Give back to us.** Nothing.

## A10. Unity (OpenUPM and Git URL)

**What it is for.** The Unity package `com.geoiphub.traffic` in `unity/com.geoiphub.traffic`.

**Cost.** Free.

**Steps.**

1. After the Git tag `0.9.0` exists, open https://openupm.com/packages/add/.
2. Enter the repository `keplaris/geoiphub-sdk`. Choose the package `com.geoiphub.traffic` (the form finds
   `package.json` in the subfolder).
3. Submit. OpenUPM opens a pull request on its own repository. After it is merged, OpenUPM builds each new
   Git tag by itself.

**Git URL install** (works without OpenUPM): in Unity, Package Manager > Add package from git URL:
`https://github.com/keplaris/geoiphub-sdk.git?path=unity/com.geoiphub.traffic#0.9.0`

**Optional: Unity licence for CI.** The `unity-editmode` job in `wrappers.yml` runs only when the secrets
exist. Follow https://game.ci/docs/github/activation, then add `UNITY_LICENSE`, `UNITY_EMAIL` and
`UNITY_PASSWORD` as repository secrets in `keplaris/geoiphub-sdk`.

**Gotchas.** The version in `unity/com.geoiphub.traffic/package.json` must match the tag, or OpenUPM skips it.

## Summary: what to set where

| Repository | Name | Kind | From step |
|---|---|---|---|
| `keplaris/geoiphub-sdk` | `maven-central` | environment | A6 |
| `keplaris/geoiphub-sdk` (environment `maven-central`) | `MAVEN_CENTRAL_USERNAME` | secret | A6 |
| `keplaris/geoiphub-sdk` (environment `maven-central`) | `MAVEN_CENTRAL_PASSWORD` | secret | A6 |
| `keplaris/geoiphub-sdk` (environment `maven-central`) | `SIGNING_KEY` | secret | A6 |
| `keplaris/geoiphub-sdk` (environment `maven-central`) | `SIGNING_PASSWORD` | secret | A6 |
| `keplaris/geoiphub-sdk` | `MAVEN_PUBLISH_ENABLED` = `true` | variable | A6 |
| `keplaris/geoiphub-sdk` | `UNITY_LICENSE`, `UNITY_EMAIL`, `UNITY_PASSWORD` | secrets, optional | A10 |
| `keplaris/geoiphub-sdk-integrity` | none today | | |
| core server (not GitHub) | `TRAFFIC_ANALYZER_PLAY_SERVICE_ACCOUNT` | server environment | A5 |

Secrets in this public repository are never given to workflows started from forks.

---

# Part B: release 0.9.0

## B1. Check the version everywhere

All packages share one version. From the repository root, this must print only `0.9.0` lines:

```bash
cat VERSION kmp/VERSION
grep -h "VERSION_NAME" android/gradle.properties
grep -h "sdk = " ios/Sources/GeoIPHubTraffic/Core/Version.swift
grep -h '"version"' react-native/package.json capacitor/package.json unity/com.geoiphub.traffic/package.json
grep -h "^version:" flutter/pubspec.yaml
grep -h "s.version " flutter/ios/geoiphub_traffic.podspec
grep -h "nativeAndroid" react-native/package.json
grep -h "geoiphubTrafficAndroidVersion =" capacitor/android/build.gradle
grep -h "traffic-android:" flutter/android/build.gradle unity/com.geoiphub.traffic/Editor/GeoIPHubTrafficDependencies.xml
grep -h "geoiphub-native" kmp/gradle/libs.versions.toml
```

Then:

1. In `CHANGELOG.md`, change `## [0.9.0] (beta), unreleased` to `## [0.9.0] (beta), <date>`.
2. Open a pull request. Wait until all five workflows are green: contract, android, ios, wrappers, verifiers.
3. Merge it to `main`.

## B2. Server first

The production server (edge and core) must accept protocol 1.0 before any SDK ships
(`protocol/VERSIONING.md`). Check that `https://s.geoiphub.com/.well-known/jwks.json` answers with keys.

## B3. Build the integrity module

1. In `keplaris/geoiphub-sdk-integrity`, tag `0.9.0` on `main` and push the tag.
2. Wait for both workflows (`android-integrity`, `ios-integrity`) to pass.
3. Download the build artifacts from the tag runs: `traffic-integrity-release.aar` and
   `GeoIPHubIntegrity.xcframework`. GitHub wraps each artifact in a zip. Unzip the iOS artifact once: inside
   is `GeoIPHubIntegrity.xcframework.zip`. Use that inner file, unchanged, in B4 and B5.

## B4. Put the integrity binary into `Package.swift`

1. Compute the checksum of the zip: `swift package compute-checksum GeoIPHubIntegrity.xcframework.zip`.
2. In a pull request, add the binary target to `Package.swift` with the URL
   `https://github.com/keplaris/geoiphub-sdk/releases/download/0.9.0/GeoIPHubIntegrity.xcframework.zip`
   and that checksum, and make `GeoIPHubTraffic` depend on it. Merge after CI is green.
3. Skip this step if you release without the integrity module. The SDK works without it.

## B5. Tag the SDK and create the GitHub Release

1. Pull `main`. Tag it: `git tag 0.9.0 && git push origin 0.9.0`.
2. Create the release at once: `gh release create 0.9.0 --verify-tag --title "0.9.0 (beta)" --notes-file <notes>`.
3. Upload the same zip from B3: `gh release upload 0.9.0 GeoIPHubIntegrity.xcframework.zip`.
   The `ios.yml` `release` job waits up to 30 minutes for this file.
4. The tag starts:
   - `android.yml`: tests, emulator tests, then `publish` (only if `MAVEN_PUBLISH_ENABLED` is `true`).
     Approve the `maven-central` environment when GitHub asks.
   - `ios.yml`: package, tests, size, then `release`. Check that the checksum it prints matches B4.
   - `contract.yml`, `wrappers.yml` and `verifiers.yml` do not run on tags.

## B6. Maven Central

1. When `publish` is green, open https://central.sonatype.com/publishing/deployments.
2. Wait until the deployment is "Validated". Read any errors.
3. Click **Publish**. It can take up to 30 minutes to appear.
4. `traffic-integrity` and `traffic-kmp`: no job yet (see A6). Until we add jobs, they are not published.
   Apps then use the open SDK without the integrity module, and Kotlin Multiplatform users wait for a later
   release.

## B7. npm (manual until a job exists)

Wait until B6 is live: the React Native and Capacitor Android code needs `traffic-android` on Maven Central.

```bash
cd react-native && npm ci && npm publish --access public
cd ../capacitor && npm ci && npm publish --access public
```

To include the integrity framework, set `GEOIPHUB_INTEGRITY_XCFRAMEWORK=<path to GeoIPHubIntegrity.xcframework>`
before `npm publish`.

## B8. pub.dev (manual until a job exists)

```bash
cd flutter
tool/vendor_ios.sh
dart pub publish --dry-run
dart pub publish
```

## B9. Unity

1. First time: submit to OpenUPM (A10).
2. Later versions: nothing to do. OpenUPM builds the new tag.

## B10. Verify every registry

| Registry | Check |
|---|---|
| Maven Central | https://central.sonatype.com/artifact/com.geoiphub/traffic-android shows 0.9.0. Build `android/sample` against it |
| Swift Package Manager | A new Xcode project adds `https://github.com/keplaris/geoiphub-sdk` at 0.9.0 and builds |
| npm | `npm view @geoiphub/traffic-react-native version` and `npm view @geoiphub/traffic-capacitor version` print 0.9.0 |
| pub.dev | https://pub.dev/packages/geoiphub_traffic shows 0.9.0 and the verified publisher |
| OpenUPM | https://openupm.com/packages/com.geoiphub.traffic/ shows 0.9.0 |
| Server | A sample app with an `ak_test_` key and the action `test_allow` gets a token that `docs/backend` verifiers accept |

## B11. Roll back or yank

Registries do not let you replace a version. The fix is always a new version (`0.9.1`). Before that:

| Registry | What you can do |
|---|---|
| Maven Central | Before **Publish**: click **Drop**. After: nothing can be removed. Release 0.9.1 |
| Swift Package Manager | Never move or delete a pushed tag. Mark the GitHub Release as broken in its notes. Release 0.9.1 |
| npm | `npm deprecate @geoiphub/traffic-react-native@0.9.0 "Use 0.9.1"` (same for Capacitor). Unpublish only within 72 hours |
| pub.dev | Retract the version within 7 days on the package admin page. After that, publish 0.9.1 |
| OpenUPM | Follows Git tags. Release 0.9.1 |
| Server | New detections are in shadow and new app keys start in monitor mode, so a bad SDK does not block users. Turn enforcement off in the dashboard if needed |

## Known gaps to fix before the next release

- No publish jobs for `traffic-kmp`, `traffic-integrity`, npm and pub.dev.
- `traffic-kmp` POM has no `developers` and `scm`; `traffic-integrity` has no sources and javadoc jars.
- The integrity repo CI does not upload the xcframework to this repo's GitHub Release.
