package com.geoiphub.traffic

import java.util.concurrent.Executor

public fun interface CheckCallback {
    public fun onResult(result: CheckResult)
}

public fun interface LinkCallback {
    public fun onResult(token: String?)
}

public interface GeoIPHubListener {
    public fun onSessionStarted(sessionId: String) {}
    public fun onDecision(decision: Decision) {}
    public fun onBlocked(decision: Decision) {}
    public fun onCheckCompleted(result: CheckResult) {}
    public fun onError(error: SdkError) {}
}

public fun interface Subscription {
    public fun remove()
}

public data class GeoIPHubOptions @JvmOverloads constructor(
    val collection: Collection = Collection.FULL,
    val consentRequired: Boolean = false,
    val childDirected: Boolean = false,
    val monitorOnly: Boolean = false,
    val blockScreen: Boolean = false,
    val blockScreenText: BlockScreenText? = null,
    val modules: Modules = Modules(),
    val inline: InlineOptions? = null,
    val checkTimeoutMs: Long = 2500,
    val logLevel: LogLevel = LogLevel.WARN,
    val playCloudProjectNumber: Long? = null,
    val endpoint: String? = null,
    val callbackExecutor: Executor? = null,
    val motionOnCheck: MotionOnCheck = MotionOnCheck.SENSITIVE,
)

public enum class MotionOnCheck { SENSITIVE, ALWAYS, NEVER }

public data class Modules @JvmOverloads constructor(
    val scam: Boolean = true,
    val input: Boolean = true,
    val motion: Boolean = true,
    val networkProbes: Boolean = true,
    val attestation: Boolean = true,
    val touchBehaviour: Boolean = false,
    val accessibilitySummary: Boolean = false,
    val remoteAccessQuery: Boolean = false,
    val hostLocation: Boolean = false,
)

public enum class Module {
    SCAM, INPUT, MOTION, NETWORK_PROBES, ATTESTATION, TOUCH_BEHAVIOUR, ACCESSIBILITY_SUMMARY, REMOTE_ACCESS_QUERY, HOST_LOCATION
}

public data class InlineOptions(val hosts: List<String>)

public data class BlockScreenText(val title: String, val message: String)

public enum class Collection { FULL, STRICT }

public enum class LogLevel { NONE, ERROR, WARN, INFO, DEBUG }

public enum class Action { ALLOW, BLOCK }

public enum class Verdict { ALLOW, CHALLENGE, BLOCK }

public enum class Mode { MONITOR, ENFORCE }

public enum class ScamRisk { NONE, ELEVATED, HIGH }

public enum class DecisionState { PENDING, ALLOW, BLOCK }

public data class Decision(
    val state: DecisionState,
    val enforced: Boolean,
    val decided: Action?,
    val mode: Mode,
    val verdict: Verdict?,
    val failOpen: Boolean,
    val error: SdkError?,
)

public data class CheckResult(
    val action: Action,
    val decided: Action?,
    val verdict: Verdict?,
    val mode: Mode,
    val score: Int?,
    val scamRisk: ScamRisk,
    val agent: String,
    val reasons: List<String>,
    val token: String?,
    val tokenExpiresAtMs: Long?,
    val sessionId: String?,
    val failOpen: Boolean,
    val error: SdkError?,
)

public data class SdkError(val code: ErrorCode, val message: String, val retryable: Boolean)

public enum class ErrorCode {
    NOT_STARTED, INVALID_ARGUMENT, CONSENT_REQUIRED, DISABLED, BAD_KEY, OFFLINE, TIMEOUT,
    NETWORK, RATE_LIMITED, CHECK_LIMIT, UNAVAILABLE, PROTOCOL, UNSUPPORTED_PLATFORM, INTERNAL
}
