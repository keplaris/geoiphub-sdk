package com.geoiphub.traffic.kmp

internal class FakeBridge : NativeBridge {
    val calls = mutableListOf<String>()
    var startedOptions: GeoIPHubOptions? = null
    var nextDecision: Decision = Decision(DecisionState.PENDING, false, null, Mode.MONITOR, null, false, null)
    var nextCheck: CheckResult? = null
    var checkArgs: Triple<String, String?, Long>? = null
    var holdCheck: Boolean = false
    var fail: Boolean = false
    var headers: Map<String, String> = emptyMap()
    var link: String? = "ghl_1"
    val listeners = mutableListOf<GeoIPHubListener>()

    private fun record(call: String) {
        calls += call
        if (fail) throw IllegalStateException(call)
    }

    override fun setWrapper(name: String, version: String) = record("setWrapper:$name:$version")
    override fun start(appKey: String, options: GeoIPHubOptions) {
        record("start:$appKey")
        startedOptions = options
    }
    override fun stop() = record("stop")
    override fun decision(): Decision { record("decision"); return nextDecision }
    override fun sessionId(): String? { record("sessionId"); return "sid-1" }
    override fun check(action: String, nonce: String?, timeoutMs: Long, callback: (CheckResult) -> Unit) {
        record("check:$action")
        checkArgs = Triple(action, nonce, timeoutMs)
        if (!holdCheck) callback(nextCheck ?: FailOpen.checkResult(SdkError(ErrorCode.OFFLINE, "Offline.", true)))
    }
    override fun identify(accountId: String?) = record("identify:$accountId")
    override fun accountHash(appKey: String, accountId: String): String { record("accountHash"); return "native-hash" }
    override fun setConsent(granted: Boolean) = record("setConsent:$granted")
    override fun setModuleEnabled(module: Module, enabled: Boolean) = record("setModuleEnabled:${module.wire}:$enabled")
    override fun headers(url: String, method: String): Map<String, String> { record("headers:$method $url"); return headers }
    override fun linkToken(callback: (String?) -> Unit) { record("linkToken"); callback(link) }
    override fun showBlockScreen() = record("showBlockScreen")
    override fun addListener(listener: GeoIPHubListener): Subscription {
        record("addListener")
        listeners += listener
        return Subscription { listeners.remove(listener) }
    }
}
