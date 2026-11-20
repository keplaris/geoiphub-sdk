# Kotlin Multiplatform

Artifact: `com.geoiphub:traffic-kmp:0.9.0`, targets `androidTarget`, `iosArm64`, `iosSimulatorArm64`,
`iosX64`. A thin facade: Android delegates to `traffic-android`, iOS calls the `GHTraffic` Objective-C facade
of the iOS SDK through cinterop. The host's iOS app must also add the `GeoIPHubTraffic` Swift package (the
KMP framework links against it).

```kotlin
package com.geoiphub.traffic.kmp

expect object GeoIPHub {
    val version: String
    val protocolVersion: String
    fun start(appKey: String, options: GeoIPHubOptions = GeoIPHubOptions())
    fun stop()
    val decision: Decision
    val sessionId: String?
    suspend fun check(action: String, nonce: String? = null, timeoutMs: Long = 0): CheckResult
    fun identify(accountId: String?)
    fun accountHash(appKey: String, accountId: String): String
    fun setConsent(granted: Boolean)
    fun setModuleEnabled(module: Module, enabled: Boolean)
    fun headers(url: String, method: String): Map<String, String>
    suspend fun linkToken(): String?
    fun showBlockScreen()
    fun addListener(listener: GeoIPHubListener): Subscription
}
```

Common types (`GeoIPHubOptions`, `Modules`, `Decision`, `CheckResult`, `SdkError`, enums) are declared in
`commonMain` with the same names and fields as `kotlin.md`, minus Android-only types: `start` gets the
Android `Context` from an `androidx.startup` initializer, and `setLocation`, `protect`, `markSensitive`,
`interceptor` stay platform-specific (`androidMain` / `iosMain` extensions). `kotlinx-coroutines-core` is
allowed in this module only.

## Example

```kotlin
GeoIPHub.start("ak_xxxxxxxxxxxxxxxxxxxxxxxx")
val r = GeoIPHub.check("login", nonce)
if (r.action == Action.BLOCK) showBlocked()
```
