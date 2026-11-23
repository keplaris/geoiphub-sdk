# GeoIPHub Traffic for Kotlin Multiplatform

Status: **beta (0.9.0)**. Artifact `com.geoiphub:traffic-kmp:0.9.0`, package `com.geoiphub.traffic.kmp`.
Targets: `androidTarget` (minSdk 23), `iosArm64`, `iosSimulatorArm64`, `iosX64` (iOS 15 or later). API reference:
`../spec/platforms/kmp.md` (shared concepts in `../spec/SDK-API.md`).

A thin facade over the native SDKs. It adds no detection logic, never retries, never caches and never
throws: every failure gives `allow` with `failOpen = true` and an `error`.

| Platform | Delegates to | Pinned version |
|---|---|---|
| Android | `com.geoiphub:traffic-android` (Kotlin API) | `0.9.0` exactly |
| iOS | `GHTraffic` Objective-C facade of the `GeoIPHubTraffic` Swift package (cinterop) | `0.9.0` exactly |

## Install

```kotlin
kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation("com.geoiphub:traffic-kmp:0.9.0")
        }
    }
}
```

Android needs nothing else: the Android SDK comes in as a dependency, and an `androidx.startup` initializer
captures the application `Context`, so `GeoIPHub.start` works from common code.

iOS: the KMP library calls the Swift SDK at run time, so the Xcode app must also link it.

1. In Xcode, File > Add Package Dependencies, URL `https://github.com/keplaris/geoiphub-sdk.git`, rule
   **Exact Version** `0.9.0`, product `GeoIPHubTraffic`, added to the app target.
2. Build the shared framework as a static framework (`isStatic = true`) or keep the default dynamic one;
   either way the `GeoIPHubTraffic` symbols are resolved when the app links.

```kotlin
listOf(iosArm64(), iosSimulatorArm64(), iosX64()).forEach {
    it.binaries.framework { baseName = "Shared"; isStatic = true }
}
```

If the Swift package is missing at run time, every call is a no-op and checks return `allow` with error
`unsupported_platform`; the app does not crash.

## Start

Call once, as early as possible: Android `Application.onCreate`, iOS the `App` initialiser or
`application(_:didFinishLaunchingWithOptions:)`.

```kotlin
GeoIPHub.start(
    "ak_xxxxxxxxxxxxxxxxxxxxxxxx",
    GeoIPHubOptions(inline = InlineOptions(hosts = listOf("api.example.com"))),
)
```

If your app removes the `androidx.startup` provider, pass the context yourself from `androidMain`:
`GeoIPHub.start(context, appKey, options)`.

## Check before a sensitive action

```kotlin
suspend fun login(user: String, password: String) {
    val nonce = api.loginNonce()
    val r = GeoIPHub.check("login", nonce)
    if (r.action == Action.BLOCK) return showBlocked()
    api.login(user, password, verdictToken = r.token)
}
```

`check` is a `suspend` function that always returns a `CheckResult`; it never throws. `timeoutMs = 0` uses
`options.checkTimeoutMs`. Send `r.token` to your backend and verify it there
(`../docs/backend/verify-token.md`).

## Everything else

```kotlin
val d: Decision = GeoIPHub.decision
val sid: String? = GeoIPHub.sessionId
GeoIPHub.identify(internalUserId)
GeoIPHub.identify(null)
GeoIPHub.setConsent(true)
GeoIPHub.setModuleEnabled(Module.TOUCH_BEHAVIOUR, false)
val h: Map<String, String> = GeoIPHub.headers("https://api.example.com/v1/pay", "POST")
val link: String? = GeoIPHub.linkToken()
GeoIPHub.showBlockScreen()
val hash = GeoIPHub.accountHash(appKey, internalUserId)

val sub = GeoIPHub.addListener(object : GeoIPHubListener {
    override fun onBlocked(decision: Decision) = navigateToBlocked()
    override fun onError(error: SdkError) = log(error.code.wire)
})
sub.remove()
```

Pass your own stable user id to `identify`, never an email or phone number.

### Android-only (`androidMain`)

```kotlin
GeoIPHub.protect(activity)
GeoIPHub.markSensitive(passwordField)
GeoIPHub.setLocation(location)
val client = OkHttpClient.Builder().addInterceptor(GeoIPHub.interceptor()).build()
```

`setLocation` takes an `android.location.Location` on Android.

### iOS-only (`iosMain`)

```kotlin
GeoIPHub.setLocation(HostLocation(latitude = 52.37, longitude = 4.89, accuracy = 25.0, timestampMs = fixTimeMs))
GeoIPHub.setLocation(null)
```

`setLocation` takes a common `HostLocation` on iOS and passes it to `GHTraffic.setLocation`. Both only take
effect with `modules.hostLocation` on; the SDK never asks for location.

### Inline headers with Ktor

```kotlin
val client = HttpClient {
    install(createClientPlugin("GeoIPHub") {
        onRequest { request, _ ->
            GeoIPHub.headers(request.url.buildString(), request.method.value)
                .forEach { (k, v) -> request.headers.append(k, v) }
        }
    })
}
```

Headers are only returned for the hosts listed in `options.inline.hosts`.

## Test keys

With an `ak_test_` key the actions `test_allow`, `test_challenge`, `test_block`, `test_scam_high`,
`test_agent_undeclared`, `test_unavailable` and `test_timeout` return fixed results.

## Threading

Listener callbacks run on the main thread. `check` and `linkToken` resume in the caller's coroutine context.
`kotlinx-coroutines-core` is a dependency of this module only; the native SDKs do not use it.

## Sample

`sample/` is a Compose Multiplatform app (shared UI, Android app, iOS entry point). It is a separate Gradle
build that includes this library with `includeBuild("..")`.

## Building this library

```bash
./gradlew :traffic-kmp:allTests
```

The Android actual compiles against `com.geoiphub:traffic-android:0.9.0`. When `../android` is a Gradle build,
it is used through a composite build (`-Pgeoiphub.androidBuild=<path>` points at another checkout). Until the Android SDK is published, `-Pgeoiphub.nativeFake=true` swaps
in `native-fake/`, a stand-in with the same public Kotlin API, so the Android code and tests compile.
`-Pgeoiphub.compileSdk=<level>` overrides `compileSdk` (default 36).

The iOS actual uses a hand-written header for the `GHTraffic` facade
(`traffic-kmp/src/nativeInterop/cinterop/GHTraffic.h`) so the library builds without the Swift package. Its
selectors and runtime class name match the header the Swift compiler generates for `GHTraffic` 0.9.0.

## Licence

Apache-2.0.
