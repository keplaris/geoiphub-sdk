package com.geoiphub.traffic.kmp

public enum class Collection(public val wire: String) { FULL("full"), STRICT("strict") }

public enum class LogLevel(public val wire: String) {
    NONE("none"), ERROR("error"), WARN("warn"), INFO("info"), DEBUG("debug")
}

public enum class MotionOnCheck(public val wire: String) {
    SENSITIVE("sensitive"), ALWAYS("always"), NEVER("never")
}

public enum class Module(public val wire: String) {
    SCAM("scam"),
    INPUT("input"),
    MOTION("motion"),
    NETWORK_PROBES("networkProbes"),
    ATTESTATION("attestation"),
    TOUCH_BEHAVIOUR("touchBehaviour"),
    ACCESSIBILITY_SUMMARY("accessibilitySummary"),
    REMOTE_ACCESS_QUERY("remoteAccessQuery"),
    HOST_LOCATION("hostLocation"),
}

public enum class Action(public val wire: String) { ALLOW("allow"), BLOCK("block") }

public enum class Verdict(public val wire: String) { ALLOW("allow"), CHALLENGE("challenge"), BLOCK("block") }

public enum class Mode(public val wire: String) { MONITOR("monitor"), ENFORCE("enforce") }

public enum class ScamRisk(public val wire: String) { NONE("none"), ELEVATED("elevated"), HIGH("high") }

public enum class DecisionState(public val wire: String) { PENDING("pending"), ALLOW("allow"), BLOCK("block") }

public enum class ErrorCode(public val wire: String) {
    NOT_STARTED("not_started"),
    INVALID_ARGUMENT("invalid_argument"),
    CONSENT_REQUIRED("consent_required"),
    DISABLED("disabled"),
    BAD_KEY("bad_key"),
    OFFLINE("offline"),
    TIMEOUT("timeout"),
    NETWORK("network"),
    RATE_LIMITED("rate_limited"),
    CHECK_LIMIT("check_limit"),
    UNAVAILABLE("unavailable"),
    PROTOCOL("protocol"),
    UNSUPPORTED_PLATFORM("unsupported_platform"),
    INTERNAL("internal"),
}

public data class Modules(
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

public data class InlineOptions(val hosts: List<String>)

public data class BlockScreenText(val title: String, val message: String)

public data class HostLocation(
    val latitude: Double,
    val longitude: Double,
    val accuracy: Double? = null,
    val timestampMs: Long? = null,
    val mock: Boolean = false,
)

public data class GeoIPHubOptions(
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
)

public data class SdkError(val code: ErrorCode, val message: String, val retryable: Boolean)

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
