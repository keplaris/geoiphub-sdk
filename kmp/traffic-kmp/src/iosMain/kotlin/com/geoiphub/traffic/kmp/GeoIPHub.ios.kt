package com.geoiphub.traffic.kmp

public actual object GeoIPHub {
    internal val core: GeoIPHubCore = GeoIPHubCore { IosBridge.createOrNull() }

    public actual val version: String get() = WRAPPER_VERSION
    public actual val protocolVersion: String get() = PROTOCOL_VERSION

    public actual fun start(appKey: String, options: GeoIPHubOptions): Unit = core.start(appKey, options)
    public actual fun stop(): Unit = core.stop()
    public actual val decision: Decision get() = core.decision
    public actual val sessionId: String? get() = core.sessionId
    public actual suspend fun check(action: String, nonce: String?, timeoutMs: Long): CheckResult =
        core.check(action, nonce, timeoutMs)
    public actual fun identify(accountId: String?): Unit = core.identify(accountId)
    public actual fun accountHash(appKey: String, accountId: String): String = core.accountHash(appKey, accountId)
    public actual fun setConsent(granted: Boolean): Unit = core.setConsent(granted)
    public actual fun setModuleEnabled(module: Module, enabled: Boolean): Unit = core.setModuleEnabled(module, enabled)
    public actual fun headers(url: String, method: String): Map<String, String> = core.headers(url, method)
    public actual suspend fun linkToken(): String? = core.linkToken()
    public actual fun showBlockScreen(): Unit = core.showBlockScreen()
    public actual fun addListener(listener: GeoIPHubListener): Subscription = core.addListener(listener)
}
