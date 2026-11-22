package com.geoiphub.traffic

import android.app.Activity
import android.content.Context
import android.location.Location
import android.view.View
import android.view.Window
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

object GeoIPHubInternal {
    @Volatile var wrapperName: String? = null
    @Volatile var wrapperVersion: String? = null

    @JvmStatic fun setWrapper(name: String, version: String) {
        wrapperName = name
        wrapperVersion = version
    }
}

object GeoIPHub {
    const val VERSION: String = "0.9.0"
    const val PROTOCOL_VERSION: String = "1.0"

    private val listeners = CopyOnWriteArrayList<GeoIPHubListener>()
    @Volatile private var started = false

    private fun notStarted() = SdkError(ErrorCode.NOT_STARTED, "Called before start.", false)

    private fun failOpen(error: SdkError) = CheckResult(Action.ALLOW, null, null, Mode.MONITOR, null, ScamRisk.NONE,
        "none", emptyList(), null, null, null, true, error)

    @JvmStatic @JvmOverloads
    fun start(context: Context, appKey: String, options: GeoIPHubOptions = GeoIPHubOptions()) {
        started = Regex("^ak_(test_)?[A-Za-z0-9_-]{24}$").matches(appKey)
    }

    @JvmStatic fun stop() { started = false }

    @JvmStatic val decision: Decision
        get() = if (started) Decision(DecisionState.PENDING, false, null, Mode.MONITOR, null, false, null)
        else Decision(DecisionState.ALLOW, false, null, Mode.MONITOR, null, true, notStarted())

    @JvmStatic val sessionId: String? get() = null

    @JvmStatic @JvmOverloads
    fun check(action: String, nonce: String? = null, timeoutMs: Long = 0, callback: CheckCallback) {
        val r = failOpen(if (started) SdkError(ErrorCode.OFFLINE, "Offline.", true) else notStarted())
        listeners.forEach { it.onCheckCompleted(r) }
        callback.onResult(r)
    }

    suspend fun check(action: String, nonce: String? = null, timeoutMs: Long = 0): CheckResult =
        suspendCoroutine { c -> check(action, nonce, timeoutMs, CheckCallback { c.resume(it) }) }

    @JvmStatic fun identify(accountId: String?) {}

    @JvmStatic fun accountHash(appKey: String, accountId: String): String {
        val d = MessageDigest.getInstance("SHA-256").digest("gh-acct-v1\n$appKey\n$accountId".toByteArray(Charsets.UTF_8))
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(d)
    }

    @JvmStatic fun setConsent(granted: Boolean) {}
    @JvmStatic fun setModuleEnabled(module: Module, enabled: Boolean) {}
    @JvmStatic fun setLocation(location: Location?) {}

    @JvmStatic fun headers(url: String, method: String): Map<String, String> = emptyMap()
    @JvmStatic fun interceptor(): okhttp3.Interceptor = okhttp3.Interceptor { it.proceed(it.request()) }

    @JvmStatic fun linkToken(callback: LinkCallback) { callback.onResult(null) }
    suspend fun linkToken(): String? = null

    @JvmStatic fun protect(activity: Activity) {}
    @JvmStatic fun protect(window: Window) {}
    @JvmStatic fun markSensitive(view: View) {}
    @JvmStatic @JvmOverloads fun showBlockScreen(activity: Activity? = null) {}

    @JvmStatic fun addListener(listener: GeoIPHubListener): Subscription {
        listeners.add(listener)
        listener.onDecision(decision)
        return Subscription { listeners.remove(listener) }
    }
}
