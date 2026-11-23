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
`commonMain` with the same names and fields as `kotlin.md` (including `motionOnCheck: MotionOnCheck`, default
`SENSITIVE`), minus Android-only types: `start` gets the Android `Context` from an `androidx.startup`
initializer, and `protect`, `markSensitive`, `interceptor` stay Android-only (`androidMain` extensions).
`setLocation` is an extension on both platforms: `androidMain` has
`fun GeoIPHub.setLocation(location: android.location.Location?)`, `iosMain` has
`fun GeoIPHub.setLocation(location: HostLocation?)` with the common type

```kotlin
data class HostLocation(val latitude: Double, val longitude: Double, val accuracy: Double? = null,
                        val timestampMs: Long? = null, val mock: Boolean = false)
```

The iOS extension calls `GHTraffic.setLocation(_:)` with the keys of `../wrapper-bridge.md` (`latitude`,
`longitude`, `accuracy`, `timestampMs`, `mock`); `null` clears the location. `kotlinx-coroutines-core` is
allowed in this module only.

## Example

```kotlin
GeoIPHub.start("ak_xxxxxxxxxxxxxxxxxxxxxxxx")
val r = GeoIPHub.check("login", nonce)
if (r.action == Action.BLOCK) showBlocked()
```
