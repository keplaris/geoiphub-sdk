package com.geoiphub.traffic.kmp

import android.content.Context
import com.geoiphub.traffic.CheckCallback
import com.geoiphub.traffic.GeoIPHubInternal
import com.geoiphub.traffic.LinkCallback
import com.geoiphub.traffic.GeoIPHub as Native

internal object AndroidContext {
    @Volatile var context: Context? = null

    fun set(context: Context) {
        this.context = context.applicationContext ?: context
    }
}

internal object AndroidBridge : NativeBridge {
    override fun setWrapper(name: String, version: String) = GeoIPHubInternal.setWrapper(name, version)

    override fun start(appKey: String, options: GeoIPHubOptions) {
        val context = AndroidContext.context ?: return
        Native.start(context, appKey, Convert.toNative(options))
    }

    override fun stop() = Native.stop()

    override fun decision(): Decision = Convert.toCommon(Native.decision)

    override fun sessionId(): String? = Native.sessionId

    override fun check(action: String, nonce: String?, timeoutMs: Long, callback: (CheckResult) -> Unit) {
        Native.check(action, nonce, timeoutMs, CheckCallback { callback(Convert.toCommon(it)) })
    }

    override fun identify(accountId: String?) = Native.identify(accountId)

    override fun accountHash(appKey: String, accountId: String): String = Native.accountHash(appKey, accountId)

    override fun setConsent(granted: Boolean) = Native.setConsent(granted)

    override fun setModuleEnabled(module: Module, enabled: Boolean) =
        Native.setModuleEnabled(Convert.toNative(module), enabled)

    override fun headers(url: String, method: String): Map<String, String> = Native.headers(url, method)

    override fun linkToken(callback: (String?) -> Unit) {
        Native.linkToken(LinkCallback { callback(it) })
    }

    override fun showBlockScreen() = Native.showBlockScreen()

    override fun addListener(listener: GeoIPHubListener): Subscription {
        val sub = Native.addListener(Convert.toNative(listener))
        return Subscription { sub.remove() }
    }
}
