# Kotlin / Java (Android)

Artifact: `com.geoiphub:traffic-android:0.9.0` (Maven Central), package `com.geoiphub.traffic`.
Integrity module: `com.geoiphub:traffic-integrity:0.9.0` (binary, added as a dependency of the open
artifact; the open module works without it). minSdk 23, compileSdk 36, Kotlin 2.x, Java 8 bytecode.

```kotlin
package com.geoiphub.traffic

object GeoIPHub {
    const val VERSION: String = "0.9.0"
    const val PROTOCOL_VERSION: String = "1.0"

    @JvmStatic @JvmOverloads
    fun start(context: Context, appKey: String, options: GeoIPHubOptions = GeoIPHubOptions())
    @JvmStatic fun stop()

    @JvmStatic val decision: Decision
    @JvmStatic val sessionId: String?

    @JvmStatic @JvmOverloads
    fun check(action: String, nonce: String? = null, timeoutMs: Long = 0, callback: CheckCallback)
    suspend fun check(action: String, nonce: String? = null, timeoutMs: Long = 0): CheckResult

    @JvmStatic fun identify(accountId: String?)
    @JvmStatic fun accountHash(appKey: String, accountId: String): String

    @JvmStatic fun setConsent(granted: Boolean)
    @JvmStatic fun setModuleEnabled(module: Module, enabled: Boolean)
    @JvmStatic fun setLocation(location: android.location.Location?)

    @JvmStatic fun headers(url: String, method: String): Map<String, String>
    @JvmStatic fun interceptor(): okhttp3.Interceptor

    @JvmStatic fun linkToken(callback: LinkCallback)
    suspend fun linkToken(): String?

    @JvmStatic fun protect(activity: Activity)
    @JvmStatic fun protect(window: Window)
    @JvmStatic fun markSensitive(view: View)
    @JvmStatic @JvmOverloads fun showBlockScreen(activity: Activity? = null)

    @JvmStatic fun addListener(listener: GeoIPHubListener): Subscription
}

fun interface CheckCallback { fun onResult(result: CheckResult) }
fun interface LinkCallback { fun onResult(token: String?) }

interface GeoIPHubListener {
    fun onSessionStarted(sessionId: String) {}
    fun onDecision(decision: Decision) {}
    fun onBlocked(decision: Decision) {}
    fun onCheckCompleted(result: CheckResult) {}
    fun onError(error: SdkError) {}
}
fun interface Subscription { fun remove() }

data class GeoIPHubOptions(
    val collection: Collection = Collection.FULL,
    val consentRequired: Boolean = false,
    val childDirected: Boolean = false,
    val monitorOnly: Boolean = false,
    val blockScreen: Boolean = false,
    val blockScreenText: BlockScreenText? = null,
    val modules: Modules = Modules(),
    val inline: InlineOptions? = null,
    val checkTimeoutMs: Long = 2500,
    val motionOnCheck: MotionOnCheck = MotionOnCheck.SENSITIVE,
    val logLevel: LogLevel = LogLevel.WARN,
    val playCloudProjectNumber: Long? = null,
    val endpoint: String? = null,
    val callbackExecutor: java.util.concurrent.Executor? = null,
)
enum class MotionOnCheck { SENSITIVE, ALWAYS, NEVER }
data class Modules(
    val scam: Boolean = true, val input: Boolean = true, val motion: Boolean = true,
    val networkProbes: Boolean = true, val attestation: Boolean = true,
    val touchBehaviour: Boolean = false, val accessibilitySummary: Boolean = false,
    val remoteAccessQuery: Boolean = false, val hostLocation: Boolean = false,
)
enum class Module { SCAM, INPUT, MOTION, NETWORK_PROBES, ATTESTATION, TOUCH_BEHAVIOUR, ACCESSIBILITY_SUMMARY, REMOTE_ACCESS_QUERY, HOST_LOCATION }
data class InlineOptions(val hosts: List<String>)
data class BlockScreenText(val title: String, val message: String)
enum class Collection { FULL, STRICT }
enum class LogLevel { NONE, ERROR, WARN, INFO, DEBUG }

enum class Action { ALLOW, BLOCK }
enum class Verdict { ALLOW, CHALLENGE, BLOCK }
enum class Mode { MONITOR, ENFORCE }
enum class ScamRisk { NONE, ELEVATED, HIGH }
enum class DecisionState { PENDING, ALLOW, BLOCK }

data class Decision(val state: DecisionState, val enforced: Boolean, val decided: Action?, val mode: Mode,
                    val verdict: Verdict?, val failOpen: Boolean, val error: SdkError?)
data class CheckResult(val action: Action, val decided: Action?, val verdict: Verdict?, val mode: Mode,
                       val score: Int?, val scamRisk: ScamRisk, val agent: String, val reasons: List<String>,
                       val token: String?, val tokenExpiresAtMs: Long?, val sessionId: String?,
                       val failOpen: Boolean, val error: SdkError?)
data class SdkError(val code: ErrorCode, val message: String, val retryable: Boolean)
enum class ErrorCode { NOT_STARTED, INVALID_ARGUMENT, CONSENT_REQUIRED, DISABLED, BAD_KEY, OFFLINE, TIMEOUT,
                       NETWORK, RATE_LIMITED, CHECK_LIMIT, UNAVAILABLE, PROTOCOL, UNSUPPORTED_PLATFORM, INTERNAL }
```

Wrappers only: `com.geoiphub.traffic.GeoIPHubInternal.setWrapper(name: String, version: String)`, called before
`start` (see `../wrapper-bridge.md`). Not part of the public API.

`motionOnCheck` sets when `check()` waits for a motion window before it sends `check`. `SENSITIVE` (default):
only for `payment`, `transfer`, `payee_add`, `withdrawal` and `password_reset`; every other action is sent at
once with the cached facts and its attestation. `ALWAYS`: every check. `NEVER`: no check. The window is 1.0 s,
runs in parallel with attestation, and the check goes out when both finish or after 1.5 s at most.
`Modules(motion = false)` turns motion off whatever this option says. Wire values: `"sensitive"`, `"always"`,
`"never"`.

`timeoutMs = 0` means "use `options.checkTimeoutMs`". The `suspend` variants use only `kotlin.coroutines`
from the standard library (no kotlinx-coroutines dependency) and are cancellable: cancelling the coroutine
completes the check as `allow` with `TIMEOUT` internally and frees the slot.

Wire names map in lower case (`Action.ALLOW` ↔ `"allow"`, `ErrorCode.BAD_KEY` ↔ `"bad_key"`).

## Example

```kotlin
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        GeoIPHub.start(this, "ak_xxxxxxxxxxxxxxxxxxxxxxxx", GeoIPHubOptions(
            inline = InlineOptions(hosts = listOf("api.example.com")),
            playCloudProjectNumber = 123456789012L,
        ))
    }
}

suspend fun login(user: String, password: String) {
    val nonce = api.loginNonce()
    val r = GeoIPHub.check("login", nonce)
    if (r.action == Action.BLOCK) return showBlocked()
    api.login(user, password, verdictToken = r.token)
}

val client = OkHttpClient.Builder().addInterceptor(GeoIPHub.interceptor()).build()
```

Java:

```java
GeoIPHub.start(this, "ak_xxxxxxxxxxxxxxxxxxxxxxxx");
GeoIPHub.check("payment", serverNonce, 0, result -> {
    if (result.getAction() == Action.BLOCK) { showBlocked(); return; }
    submitPayment(result.getToken());
});
```
