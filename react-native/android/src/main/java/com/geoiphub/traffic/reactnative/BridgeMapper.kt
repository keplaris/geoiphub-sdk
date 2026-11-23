package com.geoiphub.traffic.reactnative

import android.location.Location
import android.os.Build
import com.geoiphub.traffic.Action
import com.geoiphub.traffic.BlockScreenText
import com.geoiphub.traffic.CheckResult
import com.geoiphub.traffic.Collection
import com.geoiphub.traffic.Decision
import com.geoiphub.traffic.ErrorCode
import com.geoiphub.traffic.GeoIPHubOptions
import com.geoiphub.traffic.InlineOptions
import com.geoiphub.traffic.LogLevel
import com.geoiphub.traffic.Module
import com.geoiphub.traffic.Modules
import com.geoiphub.traffic.MotionOnCheck
import com.geoiphub.traffic.SdkError

internal object BridgeMapper {

    private fun wire(e: Enum<*>): String = e.name.lowercase()

    private fun moduleEnumName(camel: String): String =
        camel.replace(Regex("([a-z0-9])([A-Z])"), "$1_$2").uppercase()

    fun module(name: String): Module? =
        runCatching { Module.valueOf(moduleEnumName(name)) }.getOrNull()

    private fun bool(map: Map<String, Any?>, key: String, fallback: Boolean): Boolean =
        map[key] as? Boolean ?: fallback

    @Suppress("UNCHECKED_CAST")
    private fun obj(map: Map<String, Any?>, key: String): Map<String, Any?>? = map[key] as? Map<String, Any?>

    fun options(raw: Map<String, Any?>, playProjectFallback: Long?): GeoIPHubOptions {
        val defaults = GeoIPHubOptions()
        val m = obj(raw, "modules") ?: emptyMap()
        val dm = Modules()
        val modules = Modules(
            scam = bool(m, "scam", dm.scam),
            input = bool(m, "input", dm.input),
            motion = bool(m, "motion", dm.motion),
            networkProbes = bool(m, "networkProbes", dm.networkProbes),
            attestation = bool(m, "attestation", dm.attestation),
            touchBehaviour = bool(m, "touchBehaviour", dm.touchBehaviour),
            accessibilitySummary = bool(m, "accessibilitySummary", dm.accessibilitySummary),
            remoteAccessQuery = bool(m, "remoteAccessQuery", dm.remoteAccessQuery),
            hostLocation = bool(m, "hostLocation", dm.hostLocation),
        )
        val bst = obj(raw, "blockScreenText")?.let { t ->
            val title = t["title"] as? String
            val message = t["message"] as? String
            if (title != null && message != null) BlockScreenText(title, message) else null
        }
        val hosts = (obj(raw, "inline")?.get("hosts") as? List<*>)?.filterIsInstance<String>()
        val collection = when (raw["collection"]) {
            "strict" -> Collection.STRICT
            "full" -> Collection.FULL
            else -> defaults.collection
        }
        val logLevel = (raw["logLevel"] as? String)
            ?.let { s -> LogLevel.values().firstOrNull { wire(it) == s } }
            ?: defaults.logLevel
        val motionOnCheck = (raw["motionOnCheck"] as? String)
            ?.let { s -> MotionOnCheck.values().firstOrNull { wire(it) == s } }
            ?: defaults.motionOnCheck
        val play = (raw["playCloudProjectNumber"] as? Number)?.toLong()?.takeIf { it > 0 } ?: playProjectFallback
        return GeoIPHubOptions(
            collection = collection,
            consentRequired = bool(raw, "consentRequired", defaults.consentRequired),
            childDirected = bool(raw, "childDirected", defaults.childDirected),
            monitorOnly = bool(raw, "monitorOnly", defaults.monitorOnly),
            blockScreen = bool(raw, "blockScreen", defaults.blockScreen),
            blockScreenText = bst,
            modules = modules,
            inline = hosts?.let { InlineOptions(it) },
            checkTimeoutMs = (raw["checkTimeoutMs"] as? Number)?.toLong() ?: defaults.checkTimeoutMs,
            motionOnCheck = motionOnCheck,
            logLevel = logLevel,
            playCloudProjectNumber = play,
            endpoint = raw["endpoint"] as? String,
        )
    }

    fun location(raw: Map<String, Any?>?): Location? {
        if (raw == null) return null
        val lat = (raw["latitude"] as? Number)?.toDouble() ?: return null
        val lon = (raw["longitude"] as? Number)?.toDouble() ?: return null
        val loc = Location("geoiphub-host")
        loc.latitude = lat
        loc.longitude = lon
        (raw["accuracy"] as? Number)?.let { loc.accuracy = it.toFloat() }
        loc.time = (raw["timestampMs"] as? Number)?.toLong() ?: System.currentTimeMillis()
        if (raw["mock"] == true && Build.VERSION.SDK_INT >= 31) loc.setMock(true)
        return loc
    }

    fun error(e: SdkError?): Map<String, Any?>? = e?.let {
        mapOf("code" to wire(it.code), "message" to it.message, "retryable" to it.retryable)
    }

    fun decision(d: Decision): Map<String, Any?> = mapOf(
        "state" to wire(d.state),
        "enforced" to d.enforced,
        "decided" to d.decided?.let(::wire),
        "mode" to wire(d.mode),
        "verdict" to d.verdict?.let(::wire),
        "failOpen" to d.failOpen,
        "error" to error(d.error),
    )

    fun checkResult(r: CheckResult): Map<String, Any?> = mapOf(
        "action" to wire(r.action),
        "decided" to r.decided?.let(::wire),
        "verdict" to r.verdict?.let(::wire),
        "mode" to wire(r.mode),
        "score" to r.score,
        "scamRisk" to wire(r.scamRisk),
        "agent" to r.agent,
        "reasons" to r.reasons,
        "token" to r.token,
        "tokenExpiresAtMs" to r.tokenExpiresAtMs?.toDouble(),
        "sessionId" to r.sessionId,
        "failOpen" to r.failOpen,
        "error" to error(r.error),
    )

    fun internalError(t: Throwable): Map<String, Any?> =
        mapOf("code" to wire(ErrorCode.INTERNAL), "message" to (t.message ?: t.javaClass.simpleName), "retryable" to false)

    fun failOpenCheck(t: Throwable): Map<String, Any?> = mapOf(
        "action" to wire(Action.ALLOW),
        "decided" to null,
        "verdict" to null,
        "mode" to "monitor",
        "score" to null,
        "scamRisk" to "none",
        "agent" to "none",
        "reasons" to emptyList<String>(),
        "token" to null,
        "tokenExpiresAtMs" to null,
        "sessionId" to null,
        "failOpen" to true,
        "error" to internalError(t),
    )

    fun failOpenDecision(t: Throwable): Map<String, Any?> = mapOf(
        "state" to "allow",
        "enforced" to false,
        "decided" to null,
        "mode" to "monitor",
        "verdict" to null,
        "failOpen" to true,
        "error" to internalError(t),
    )
}
