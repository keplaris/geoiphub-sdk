package com.geoiphub.traffic.kmp

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

internal const val WRAPPER_NAME: String = "kmp"
internal const val WRAPPER_VERSION: String = "0.9.0"
internal const val PROTOCOL_VERSION: String = "1.0"
internal const val BACKSTOP_MS: Long = 11_000

internal class GeoIPHubCore(private val bridgeProvider: () -> NativeBridge?) {

    private val bridge: NativeBridge? by lazy { runCatching { bridgeProvider() }.getOrNull() }

    fun start(appKey: String, options: GeoIPHubOptions) {
        val b = bridge ?: return
        runCatching { b.setWrapper(WRAPPER_NAME, WRAPPER_VERSION) }
        runCatching { b.start(appKey, options) }
    }

    fun stop() {
        val b = bridge ?: return
        runCatching { b.stop() }
    }

    val decision: Decision
        get() {
            val b = bridge ?: return FailOpen.decision(FailOpen.unsupported())
            return runCatching { b.decision() }.getOrElse { FailOpen.decision(FailOpen.internal(it)) }
        }

    val sessionId: String?
        get() = bridge?.let { b -> runCatching { b.sessionId() }.getOrNull() }

    suspend fun check(action: String, nonce: String?, timeoutMs: Long): CheckResult {
        val b = bridge ?: return FailOpen.checkResult(FailOpen.unsupported())
        val waitMs = if (timeoutMs > 0) maxOf(timeoutMs + 1_000, BACKSTOP_MS) else BACKSTOP_MS
        return try {
            withTimeoutOrNull(waitMs) {
                suspendCancellableCoroutine { cont ->
                    try {
                        b.check(action, nonce, timeoutMs) { result ->
                            if (cont.isActive) runCatching { cont.resume(result) }
                        }
                    } catch (t: Throwable) {
                        if (cont.isActive) cont.resume(FailOpen.checkResult(FailOpen.internal(t)))
                    }
                }
            } ?: FailOpen.checkResult(SdkError(ErrorCode.TIMEOUT, "No verdict from the native SDK in time.", true))
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            FailOpen.checkResult(FailOpen.internal(t))
        }
    }

    fun identify(accountId: String?) {
        val b = bridge ?: return
        runCatching { b.identify(accountId) }
    }

    fun accountHash(appKey: String, accountId: String): String {
        val b = bridge ?: return AccountHash.compute(appKey, accountId)
        return runCatching { b.accountHash(appKey, accountId) }.getOrElse { AccountHash.compute(appKey, accountId) }
    }

    fun setConsent(granted: Boolean) {
        val b = bridge ?: return
        runCatching { b.setConsent(granted) }
    }

    fun setModuleEnabled(module: Module, enabled: Boolean) {
        val b = bridge ?: return
        runCatching { b.setModuleEnabled(module, enabled) }
    }

    fun headers(url: String, method: String): Map<String, String> {
        val b = bridge ?: return emptyMap()
        return runCatching { b.headers(url, method) }.getOrElse { emptyMap() }
    }

    suspend fun linkToken(): String? {
        val b = bridge ?: return null
        return try {
            withTimeoutOrNull(BACKSTOP_MS) {
                suspendCancellableCoroutine<String?> { cont ->
                    try {
                        b.linkToken { token -> if (cont.isActive) runCatching { cont.resume(token) } }
                    } catch (t: Throwable) {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            }
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            null
        }
    }

    fun showBlockScreen() {
        val b = bridge ?: return
        runCatching { b.showBlockScreen() }
    }

    fun addListener(listener: GeoIPHubListener): Subscription {
        val b = bridge ?: return Subscription {}
        val sub = runCatching { b.addListener(listener) }.getOrNull() ?: return Subscription {}
        return Subscription { runCatching { sub.remove() } }
    }
}

internal object FailOpen {
    fun unsupported(): SdkError =
        SdkError(ErrorCode.UNSUPPORTED_PLATFORM, "The native GeoIPHub SDK is not available on this platform.", false)

    fun internal(t: Throwable): SdkError =
        SdkError(ErrorCode.INTERNAL, "Wrapper failure: ${t::class.simpleName ?: "error"}.", false)

    fun decision(error: SdkError): Decision = Decision(
        state = DecisionState.ALLOW,
        enforced = false,
        decided = null,
        mode = Mode.MONITOR,
        verdict = null,
        failOpen = true,
        error = error,
    )

    fun checkResult(error: SdkError): CheckResult = CheckResult(
        action = Action.ALLOW,
        decided = null,
        verdict = null,
        mode = Mode.MONITOR,
        score = null,
        scamRisk = ScamRisk.NONE,
        agent = "none",
        reasons = emptyList(),
        token = null,
        tokenExpiresAtMs = null,
        sessionId = null,
        failOpen = true,
        error = error,
    )
}
