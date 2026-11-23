package com.geoiphub.traffic.capacitor

import android.location.Location
import android.os.Build
import com.getcapacitor.JSArray
import com.getcapacitor.JSObject
import com.geoiphub.traffic.Action
import com.geoiphub.traffic.BlockScreenText
import com.geoiphub.traffic.CheckResult
import com.geoiphub.traffic.Collection
import com.geoiphub.traffic.Decision
import com.geoiphub.traffic.GeoIPHubOptions
import com.geoiphub.traffic.InlineOptions
import com.geoiphub.traffic.LogLevel
import com.geoiphub.traffic.Module
import com.geoiphub.traffic.Modules
import com.geoiphub.traffic.MotionOnCheck
import com.geoiphub.traffic.SdkError
import org.json.JSONObject

internal object BridgeConvert {

    fun options(o: JSONObject?): GeoIPHubOptions {
        val d = GeoIPHubOptions()
        if (o == null) return d
        return GeoIPHubOptions(
            collection = if (o.optString("collection") == "strict") Collection.STRICT else Collection.FULL,
            consentRequired = o.optBoolean("consentRequired", d.consentRequired),
            childDirected = o.optBoolean("childDirected", d.childDirected),
            monitorOnly = o.optBoolean("monitorOnly", d.monitorOnly),
            blockScreen = o.optBoolean("blockScreen", d.blockScreen),
            blockScreenText = o.optJSONObject("blockScreenText")?.let {
                BlockScreenText(it.optString("title"), it.optString("message"))
            },
            modules = modules(o.optJSONObject("modules")),
            inline = o.optJSONObject("inline")?.optJSONArray("hosts")?.let { a ->
                InlineOptions((0 until a.length()).mapNotNull { i -> a.optString(i).takeIf { it.isNotEmpty() } })
            },
            checkTimeoutMs = if (o.isNull("checkTimeoutMs")) d.checkTimeoutMs else o.optLong("checkTimeoutMs", d.checkTimeoutMs),
            motionOnCheck = MotionOnCheck.values().firstOrNull { it.name.lowercase() == o.optString("motionOnCheck") } ?: d.motionOnCheck,
            logLevel = LogLevel.values().firstOrNull { it.name.lowercase() == o.optString("logLevel") } ?: d.logLevel,
            playCloudProjectNumber = if (o.isNull("playCloudProjectNumber")) null else o.optLong("playCloudProjectNumber"),
            endpoint = if (o.isNull("endpoint")) null else o.optString("endpoint").takeIf { it.isNotEmpty() },
        )
    }

    private fun modules(o: JSONObject?): Modules {
        val d = Modules()
        if (o == null) return d
        return Modules(
            scam = o.optBoolean("scam", d.scam),
            input = o.optBoolean("input", d.input),
            motion = o.optBoolean("motion", d.motion),
            networkProbes = o.optBoolean("networkProbes", d.networkProbes),
            attestation = o.optBoolean("attestation", d.attestation),
            touchBehaviour = o.optBoolean("touchBehaviour", d.touchBehaviour),
            accessibilitySummary = o.optBoolean("accessibilitySummary", d.accessibilitySummary),
            remoteAccessQuery = o.optBoolean("remoteAccessQuery", d.remoteAccessQuery),
            hostLocation = o.optBoolean("hostLocation", d.hostLocation),
        )
    }

    fun module(name: String?): Module? {
        if (name.isNullOrEmpty()) return null
        val enumName = name.replace(Regex("([A-Z])"), "_$1").uppercase()
        return Module.values().firstOrNull { it.name == enumName }
    }

    fun location(o: JSONObject?): Location? {
        if (o == null) return null
        if (o.isNull("latitude") || o.isNull("longitude")) return null
        return Location("geoiphub").apply {
            latitude = o.optDouble("latitude")
            longitude = o.optDouble("longitude")
            if (!o.isNull("accuracy")) accuracy = o.optDouble("accuracy").toFloat()
            time = if (o.isNull("timestampMs")) System.currentTimeMillis() else o.optLong("timestampMs")
            if (Build.VERSION.SDK_INT >= 31 && o.optBoolean("mock", false)) setMock(true)
        }
    }

    private fun wire(e: Enum<*>?): Any = e?.name?.lowercase() ?: JSONObject.NULL

    fun error(e: SdkError?): Any {
        if (e == null) return JSONObject.NULL
        return JSObject().apply {
            put("code", e.code.name.lowercase())
            put("message", e.message)
            put("retryable", e.retryable)
        }
    }

    fun decision(d: Decision): JSObject = JSObject().apply {
        put("state", d.state.name.lowercase())
        put("enforced", d.enforced)
        put("decided", wire(d.decided))
        put("mode", d.mode.name.lowercase())
        put("verdict", wire(d.verdict))
        put("failOpen", d.failOpen)
        put("error", error(d.error))
    }

    fun checkResult(r: CheckResult): JSObject = JSObject().apply {
        put("action", r.action.name.lowercase())
        put("decided", wire(r.decided))
        put("verdict", wire(r.verdict))
        put("mode", r.mode.name.lowercase())
        put("score", r.score ?: JSONObject.NULL)
        put("scamRisk", r.scamRisk.name.lowercase())
        put("agent", r.agent)
        put("reasons", JSArray(r.reasons))
        put("token", r.token ?: JSONObject.NULL)
        put("tokenExpiresAtMs", r.tokenExpiresAtMs ?: JSONObject.NULL)
        put("sessionId", r.sessionId ?: JSONObject.NULL)
        put("failOpen", r.failOpen)
        put("error", error(r.error))
    }

    fun internalError(t: Throwable): JSObject = JSObject().apply {
        put("code", "internal")
        put("message", t.message ?: t.javaClass.simpleName)
        put("retryable", false)
    }

    fun failOpenDecision(t: Throwable): JSObject = JSObject().apply {
        put("state", "allow")
        put("enforced", false)
        put("decided", JSONObject.NULL)
        put("mode", "monitor")
        put("verdict", JSONObject.NULL)
        put("failOpen", true)
        put("error", internalError(t))
    }

    fun failOpenCheck(t: Throwable): JSObject = JSObject().apply {
        put("action", Action.ALLOW.name.lowercase())
        put("decided", JSONObject.NULL)
        put("verdict", JSONObject.NULL)
        put("mode", "monitor")
        put("score", JSONObject.NULL)
        put("scamRisk", "none")
        put("agent", "none")
        put("reasons", JSArray())
        put("token", JSONObject.NULL)
        put("tokenExpiresAtMs", JSONObject.NULL)
        put("sessionId", JSONObject.NULL)
        put("failOpen", true)
        put("error", internalError(t))
    }

    fun invalidModule(name: String?): JSObject = JSObject().apply {
        put("code", "invalid_argument")
        put("message", "Unknown module: ${name ?: "null"}")
        put("retryable", false)
    }
}
