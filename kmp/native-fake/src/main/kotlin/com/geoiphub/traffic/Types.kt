package com.geoiphub.traffic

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

data class Modules(
    val scam: Boolean = true, val input: Boolean = true, val motion: Boolean = true,
    val networkProbes: Boolean = true, val attestation: Boolean = true,
    val touchBehaviour: Boolean = false, val accessibilitySummary: Boolean = false,
    val remoteAccessQuery: Boolean = false, val hostLocation: Boolean = false,
)

enum class MotionOnCheck { SENSITIVE, ALWAYS, NEVER }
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
