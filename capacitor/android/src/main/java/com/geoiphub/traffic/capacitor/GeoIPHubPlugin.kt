package com.geoiphub.traffic.capacitor

import com.getcapacitor.JSObject
import com.getcapacitor.Plugin
import com.getcapacitor.PluginCall
import com.getcapacitor.PluginMethod
import com.getcapacitor.annotation.CapacitorPlugin
import com.geoiphub.traffic.CheckResult
import com.geoiphub.traffic.Decision
import com.geoiphub.traffic.GeoIPHub
import com.geoiphub.traffic.GeoIPHubInternal
import com.geoiphub.traffic.GeoIPHubListener
import com.geoiphub.traffic.SdkError
import com.geoiphub.traffic.Subscription
import org.json.JSONObject

@CapacitorPlugin(name = "GeoIPHub")
class GeoIPHubPlugin : Plugin() {

    private var subscription: Subscription? = null

    override fun load() {
        safely {
            subscription = GeoIPHub.addListener(object : GeoIPHubListener {
                override fun onSessionStarted(sessionId: String) {
                    emit("sessionStarted", JSObject().put("sessionId", sessionId))
                }

                override fun onDecision(decision: Decision) {
                    emit("decision", BridgeConvert.decision(decision))
                }

                override fun onBlocked(decision: Decision) {
                    emit("blocked", BridgeConvert.decision(decision))
                }

                override fun onCheckCompleted(result: CheckResult) {
                    emit("checkCompleted", BridgeConvert.checkResult(result))
                }

                override fun onError(error: SdkError) {
                    val payload = BridgeConvert.error(error)
                    if (payload is JSObject) emit("error", payload)
                }
            })
        }
    }

    override fun handleOnDestroy() {
        safely { subscription?.remove() }
        subscription = null
    }

    private fun emit(event: String, payload: JSObject) {
        safely { notifyListeners(event, payload) }
    }

    private inline fun safely(block: () -> Unit) {
        try {
            block()
        } catch (_: Throwable) {
        }
    }

    @PluginMethod
    fun start(call: PluginCall) {
        safely {
            val appKey = call.getString("appKey") ?: ""
            val options = BridgeConvert.options(call.getObject("options"))
            GeoIPHubInternal.setWrapper(WRAPPER_NAME, WRAPPER_VERSION)
            GeoIPHub.start(context.applicationContext, appKey, options)
        }
        call.resolve()
    }

    @PluginMethod
    fun stop(call: PluginCall) {
        safely { GeoIPHub.stop() }
        call.resolve()
    }

    @PluginMethod
    fun getDecision(call: PluginCall) {
        val result = try {
            BridgeConvert.decision(GeoIPHub.decision)
        } catch (t: Throwable) {
            BridgeConvert.failOpenDecision(t)
        }
        call.resolve(result)
    }

    @PluginMethod
    fun getSessionId(call: PluginCall) {
        val id = try {
            GeoIPHub.sessionId
        } catch (_: Throwable) {
            null
        }
        call.resolve(JSObject().put("sessionId", id ?: JSONObject.NULL))
    }

    @PluginMethod
    fun check(call: PluginCall) {
        try {
            val action = call.getString("action") ?: ""
            val nonce = call.getString("nonce")
            val timeoutMs = call.getInt("timeoutMs")?.toLong() ?: 0L
            GeoIPHub.check(action, nonce, timeoutMs) { result ->
                val payload = try {
                    BridgeConvert.checkResult(result)
                } catch (t: Throwable) {
                    BridgeConvert.failOpenCheck(t)
                }
                call.resolve(payload)
            }
        } catch (t: Throwable) {
            call.resolve(BridgeConvert.failOpenCheck(t))
        }
    }

    @PluginMethod
    fun identify(call: PluginCall) {
        safely { GeoIPHub.identify(call.getString("accountId")) }
        call.resolve()
    }

    @PluginMethod
    fun accountHash(call: PluginCall) {
        val hash = try {
            GeoIPHub.accountHash(call.getString("appKey") ?: "", call.getString("accountId") ?: "")
        } catch (_: Throwable) {
            ""
        }
        call.resolve(JSObject().put("hash", hash))
    }

    @PluginMethod
    fun setConsent(call: PluginCall) {
        safely { GeoIPHub.setConsent(call.getBoolean("granted") ?: false) }
        call.resolve()
    }

    @PluginMethod
    fun setModuleEnabled(call: PluginCall) {
        safely {
            val name = call.getString("module")
            val module = BridgeConvert.module(name)
            if (module == null) {
                emit("error", BridgeConvert.invalidModule(name))
            } else {
                GeoIPHub.setModuleEnabled(module, call.getBoolean("enabled") ?: false)
            }
        }
        call.resolve()
    }

    @PluginMethod
    fun setLocation(call: PluginCall) {
        safely { GeoIPHub.setLocation(BridgeConvert.location(call.getObject("location"))) }
        call.resolve()
    }

    @PluginMethod
    fun headers(call: PluginCall) {
        val headers = JSObject()
        safely {
            for ((name, value) in GeoIPHub.headers(call.getString("url") ?: "", call.getString("method") ?: "GET")) {
                headers.put(name, value)
            }
        }
        call.resolve(JSObject().put("headers", headers))
    }

    @PluginMethod
    fun linkToken(call: PluginCall) {
        try {
            GeoIPHub.linkToken { token -> call.resolve(JSObject().put("token", token ?: JSONObject.NULL)) }
        } catch (_: Throwable) {
            call.resolve(JSObject().put("token", JSONObject.NULL))
        }
    }

    @PluginMethod
    fun showBlockScreen(call: PluginCall) {
        safely { GeoIPHub.showBlockScreen(activity) }
        call.resolve()
    }

    companion object {
        const val WRAPPER_NAME = "capacitor"
        const val WRAPPER_VERSION = "0.9.0"
    }
}
