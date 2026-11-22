package com.geoiphub.traffic.kmp

internal interface NativeBridge {
    fun setWrapper(name: String, version: String)
    fun start(appKey: String, options: GeoIPHubOptions)
    fun stop()
    fun decision(): Decision
    fun sessionId(): String?
    fun check(action: String, nonce: String?, timeoutMs: Long, callback: (CheckResult) -> Unit)
    fun identify(accountId: String?)
    fun accountHash(appKey: String, accountId: String): String
    fun setConsent(granted: Boolean)
    fun setModuleEnabled(module: Module, enabled: Boolean)
    fun headers(url: String, method: String): Map<String, String>
    fun linkToken(callback: (String?) -> Unit)
    fun showBlockScreen()
    fun addListener(listener: GeoIPHubListener): Subscription
}
