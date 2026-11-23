package com.geoiphub.traffic.reactnative

import android.content.pm.PackageManager
import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReadableMap
import com.facebook.react.modules.core.DeviceEventManagerModule
import com.geoiphub.traffic.CheckCallback
import com.geoiphub.traffic.CheckResult
import com.geoiphub.traffic.Decision
import com.geoiphub.traffic.GeoIPHub
import com.geoiphub.traffic.GeoIPHubInternal
import com.geoiphub.traffic.GeoIPHubListener
import com.geoiphub.traffic.LinkCallback
import com.geoiphub.traffic.SdkError
import com.geoiphub.traffic.Subscription

internal class GeoIPHubModuleImpl(private val context: ReactApplicationContext) {

    private var subscription: Subscription? = null

    private val listener = object : GeoIPHubListener {
        override fun onSessionStarted(sessionId: String) = emit("sessionStarted", mapOf("sessionId" to sessionId))
        override fun onDecision(decision: Decision) = emit("decision", BridgeMapper.decision(decision))
        override fun onBlocked(decision: Decision) = emit("blocked", BridgeMapper.decision(decision))
        override fun onCheckCompleted(result: CheckResult) = emit("checkCompleted", BridgeMapper.checkResult(result))
        override fun onError(error: SdkError) = emit("error", BridgeMapper.error(error) ?: emptyMap())
    }

    init {
        guard { subscription = GeoIPHub.addListener(listener) }
    }

    private fun emit(event: String, payload: Map<String, Any?>) {
        guard {
            if (context.hasActiveReactInstance()) {
                context.getJSModule(DeviceEventManagerModule.RCTDeviceEventEmitter::class.java)
                    .emit(EVENT_PREFIX + event, Arguments.makeNativeMap(payload))
            }
        }
    }

    private inline fun guard(block: () -> Unit) {
        try {
            block()
        } catch (_: Throwable) {
        }
    }

    private fun playProjectFromManifest(): Long? = try {
        val app = context.applicationContext
        val info = app.packageManager.getApplicationInfo(app.packageName, PackageManager.GET_META_DATA)
        info.metaData?.get(PLAY_PROJECT_META)?.toString()?.toLongOrNull()?.takeIf { it > 0 }
    } catch (_: Throwable) {
        null
    }

    @Suppress("UNCHECKED_CAST")
    private fun ReadableMap?.plain(): Map<String, Any?>? = this?.toHashMap() as Map<String, Any?>?

    fun start(appKey: String, options: ReadableMap?, wrapperName: String, wrapperVersion: String) = guard {
        val opts = BridgeMapper.options(options.plain() ?: emptyMap(), playProjectFromManifest())
        GeoIPHubInternal.setWrapper(wrapperName, wrapperVersion)
        GeoIPHub.start(context.applicationContext, appKey, opts)
    }

    fun stop() = guard { GeoIPHub.stop() }

    fun getDecision(promise: Promise) {
        try {
            promise.resolve(Arguments.makeNativeMap(BridgeMapper.decision(GeoIPHub.decision)))
        } catch (t: Throwable) {
            promise.resolve(Arguments.makeNativeMap(BridgeMapper.failOpenDecision(t)))
        }
    }

    fun getSessionId(promise: Promise) {
        try {
            promise.resolve(GeoIPHub.sessionId)
        } catch (_: Throwable) {
            promise.resolve(null)
        }
    }

    fun check(action: String, nonce: String?, timeoutMs: Double, promise: Promise) {
        try {
            GeoIPHub.check(action, nonce, timeoutMs.toLong(), CheckCallback { result ->
                try {
                    promise.resolve(Arguments.makeNativeMap(BridgeMapper.checkResult(result)))
                } catch (t: Throwable) {
                    promise.resolve(Arguments.makeNativeMap(BridgeMapper.failOpenCheck(t)))
                }
            })
        } catch (t: Throwable) {
            promise.resolve(Arguments.makeNativeMap(BridgeMapper.failOpenCheck(t)))
        }
    }

    fun identify(accountId: String?) = guard { GeoIPHub.identify(accountId) }

    fun accountHash(appKey: String, accountId: String, promise: Promise) {
        try {
            promise.resolve(GeoIPHub.accountHash(appKey, accountId))
        } catch (_: Throwable) {
            promise.resolve("")
        }
    }

    fun setConsent(granted: Boolean) = guard { GeoIPHub.setConsent(granted) }

    fun setModuleEnabled(module: String, enabled: Boolean) = guard {
        BridgeMapper.module(module)?.let { GeoIPHub.setModuleEnabled(it, enabled) }
    }

    fun setLocation(location: ReadableMap?) = guard { GeoIPHub.setLocation(BridgeMapper.location(location.plain())) }

    fun headers(url: String, method: String, promise: Promise) {
        try {
            promise.resolve(Arguments.makeNativeMap(GeoIPHub.headers(url, method)))
        } catch (_: Throwable) {
            promise.resolve(Arguments.createMap())
        }
    }

    fun linkToken(promise: Promise) {
        try {
            GeoIPHub.linkToken(LinkCallback { token -> promise.resolve(token) })
        } catch (_: Throwable) {
            promise.resolve(null)
        }
    }

    fun showBlockScreen() = guard { GeoIPHub.showBlockScreen(context.currentActivity) }

    fun invalidate() = guard {
        subscription?.remove()
        subscription = null
    }

    companion object {
        const val NAME = "GeoIPHub"
        const val EVENT_PREFIX = "GeoIPHub."
        const val PLAY_PROJECT_META = "com.geoiphub.traffic.PLAY_CLOUD_PROJECT_NUMBER"
    }
}
