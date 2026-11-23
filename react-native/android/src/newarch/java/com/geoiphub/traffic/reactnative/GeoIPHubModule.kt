package com.geoiphub.traffic.reactnative

import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReadableMap
import com.facebook.react.module.annotations.ReactModule

@ReactModule(name = GeoIPHubModuleImpl.NAME)
class GeoIPHubModule(reactContext: ReactApplicationContext) : NativeGeoIPHubSpec(reactContext) {

    private val impl = GeoIPHubModuleImpl(reactContext)

    override fun getName(): String = GeoIPHubModuleImpl.NAME

    override fun start(appKey: String, options: ReadableMap, wrapperName: String, wrapperVersion: String) =
        impl.start(appKey, options, wrapperName, wrapperVersion)

    override fun stop() = impl.stop()

    override fun getDecision(promise: Promise) = impl.getDecision(promise)

    override fun getSessionId(promise: Promise) = impl.getSessionId(promise)

    override fun check(action: String, nonce: String?, timeoutMs: Double, promise: Promise) =
        impl.check(action, nonce, timeoutMs, promise)

    override fun identify(accountId: String?) = impl.identify(accountId)

    override fun accountHash(appKey: String, accountId: String, promise: Promise) =
        impl.accountHash(appKey, accountId, promise)

    override fun setConsent(granted: Boolean) = impl.setConsent(granted)

    override fun setModuleEnabled(module: String, enabled: Boolean) = impl.setModuleEnabled(module, enabled)

    override fun setLocation(location: ReadableMap?) = impl.setLocation(location)

    override fun headers(url: String, method: String, promise: Promise) = impl.headers(url, method, promise)

    override fun linkToken(promise: Promise) = impl.linkToken(promise)

    override fun showBlockScreen() = impl.showBlockScreen()

    override fun addListener(eventName: String) = Unit

    override fun removeListeners(count: Double) = Unit

    override fun invalidate() {
        impl.invalidate()
        super.invalidate()
    }
}
