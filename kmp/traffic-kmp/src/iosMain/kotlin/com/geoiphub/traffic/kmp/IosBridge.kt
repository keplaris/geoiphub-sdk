package com.geoiphub.traffic.kmp

import com.geoiphub.traffic.kmp.facade.GHTraffic
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString
import platform.Foundation.NSClassFromString
import platform.Foundation.NSNull
import platform.Foundation.NSNumber
import platform.darwin.NSObject

@OptIn(ExperimentalForeignApi::class)
internal class IosBridge private constructor() : NativeBridge {

    companion object {
        private const val RUNTIME_NAME = "_TtC15GeoIPHubTraffic9GHTraffic"
        private const val PLAIN_NAME = "GHTraffic"

        fun createOrNull(): NativeBridge? =
            if (NSClassFromString(RUNTIME_NAME) != null || NSClassFromString(PLAIN_NAME) != null) IosBridge() else null

        fun setLocation(location: HostLocation?) {
            if (createOrNull() == null) return
            @Suppress("UNCHECKED_CAST")
            GHTraffic.setLocation(Wire.location(location) as Map<Any?, *>?)
        }
    }

    override fun setWrapper(name: String, version: String) = GHTraffic.setWrapperWithName(name, version)

    override fun start(appKey: String, options: GeoIPHubOptions) {
        @Suppress("UNCHECKED_CAST")
        GHTraffic.startWithAppKey(appKey, Wire.options(options) as Map<Any?, *>)
    }

    override fun stop() = GHTraffic.stop()

    override fun decision(): Decision = Wire.decision(IosValues.normalize(GHTraffic.decision()))

    override fun sessionId(): String? = GHTraffic.sessionId()

    override fun check(action: String, nonce: String?, timeoutMs: Long, callback: (CheckResult) -> Unit) {
        GHTraffic.checkWithAction(action, nonce, timeoutMs) { result ->
            callback(Wire.checkResult(IosValues.normalize(result)))
        }
    }

    override fun identify(accountId: String?) = GHTraffic.identifyWithAccountId(accountId)

    override fun accountHash(appKey: String, accountId: String): String = AccountHash.compute(appKey, accountId)

    override fun setConsent(granted: Boolean) = GHTraffic.setConsent(granted)

    override fun setModuleEnabled(module: Module, enabled: Boolean) = GHTraffic.setModuleEnabled(module.wire, enabled)

    override fun headers(url: String, method: String): Map<String, String> {
        val raw = IosValues.normalize(GHTraffic.headersWithUrl(url, method)) as? Map<*, *> ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        for ((k, v) in raw) if (k is String && v is String) out[k] = v
        return out
    }

    override fun linkToken(callback: (String?) -> Unit) {
        GHTraffic.linkTokenWithCompletion { token -> callback(token) }
    }

    override fun showBlockScreen() = GHTraffic.showBlockScreen()

    override fun addListener(listener: GeoIPHubListener): Subscription {
        val token: NSObject = GHTraffic.addListener { name, payload ->
            if (name != null) Wire.dispatch(name, IosValues.normalize(payload), listener)
        }
        return Subscription { GHTraffic.removeListener(token) }
    }
}

@OptIn(ExperimentalForeignApi::class)
internal object IosValues {
    fun normalize(value: Any?): Any? = when (value) {
        null -> null
        is NSNull -> null
        is String -> value
        is Boolean -> value
        is Number -> value
        is NSNumber -> {
            val type = value.objCType?.toKString()
            when {
                type == "c" || type == "B" -> value.boolValue
                type == "f" || type == "d" -> value.doubleValue
                else -> value.longLongValue
            }
        }
        is Map<*, *> -> {
            val out = LinkedHashMap<String, Any?>()
            for ((k, v) in value) if (k is String) out[k] = normalize(v)
            out
        }
        is List<*> -> value.map { normalize(it) }
        else -> value.toString()
    }
}
