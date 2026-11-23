package com.geoiphub.traffic.kmp

public expect object GeoIPHub {
    public val version: String
    public val protocolVersion: String
    public fun start(appKey: String, options: GeoIPHubOptions = GeoIPHubOptions())
    public fun stop()
    public val decision: Decision
    public val sessionId: String?
    public suspend fun check(action: String, nonce: String? = null, timeoutMs: Long = 0): CheckResult
    public fun identify(accountId: String?)
    public fun accountHash(appKey: String, accountId: String): String
    public fun setConsent(granted: Boolean)
    public fun setModuleEnabled(module: Module, enabled: Boolean)
    public fun headers(url: String, method: String): Map<String, String>
    public suspend fun linkToken(): String?
    public fun showBlockScreen()
    public fun addListener(listener: GeoIPHubListener): Subscription
}
