package com.geoiphub.traffic.reactnative

import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReactContextBaseJavaModule
import com.facebook.react.bridge.ReactMethod
import com.facebook.react.bridge.ReadableMap
import com.facebook.react.module.annotations.ReactModule

@ReactModule(name = GeoIPHubModuleImpl.NAME)
class GeoIPHubModule(reactContext: ReactApplicationContext) : ReactContextBaseJavaModule(reactContext) {

    private val impl = GeoIPHubModuleImpl(reactContext)

    override fun getName(): String = GeoIPHubModuleImpl.NAME

    @ReactMethod
    fun start(appKey: String, options: ReadableMap?, wrapperName: String, wrapperVersion: String) =
        impl.start(appKey, options, wrapperName, wrapperVersion)

    @ReactMethod
    fun stop() = impl.stop()

    @ReactMethod
    fun getDecision(promise: Promise) = impl.getDecision(promise)

    @ReactMethod
    fun getSessionId(promise: Promise) = impl.getSessionId(promise)

    @ReactMethod
    fun check(action: String, nonce: String?, timeoutMs: Double, promise: Promise) =
        impl.check(action, nonce, timeoutMs, promise)

    @ReactMethod
    fun identify(accountId: String?) = impl.identify(accountId)

    @ReactMethod
    fun accountHash(appKey: String, accountId: String, promise: Promise) = impl.accountHash(appKey, accountId, promise)

    @ReactMethod
    fun setConsent(granted: Boolean) = impl.setConsent(granted)

    @ReactMethod
    fun setModuleEnabled(module: String, enabled: Boolean) = impl.setModuleEnabled(module, enabled)

    @ReactMethod
    fun setLocation(location: ReadableMap?) = impl.setLocation(location)

    @ReactMethod
    fun headers(url: String, method: String, promise: Promise) = impl.headers(url, method, promise)

    @ReactMethod
    fun linkToken(promise: Promise) = impl.linkToken(promise)

    @ReactMethod
    fun showBlockScreen() = impl.showBlockScreen()

    @ReactMethod
    fun addListener(eventName: String) = Unit

    @ReactMethod
    fun removeListeners(count: Double) = Unit

    override fun invalidate() {
        impl.invalidate()
        super.invalidate()
    }
}
