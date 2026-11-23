package com.geoiphub.traffic.flutter

import android.location.Location
import android.os.Build
import com.geoiphub.traffic.BlockScreenText
import com.geoiphub.traffic.CheckResult
import com.geoiphub.traffic.Decision
import com.geoiphub.traffic.GeoIPHubOptions
import com.geoiphub.traffic.InlineOptions
import com.geoiphub.traffic.LogLevel
import com.geoiphub.traffic.Module
import com.geoiphub.traffic.Modules
import com.geoiphub.traffic.MotionOnCheck
import com.geoiphub.traffic.SdkError
import java.util.Locale
import com.geoiphub.traffic.Collection as GHCollection

internal object Bridge {
    fun options(m: Map<*, *>?): GeoIPHubOptions {
        val d = GeoIPHubOptions()
        if (m == null) return d
        return GeoIPHubOptions(
            collection = enumOf<GHCollection>(m["collection"]) ?: d.collection,
            consentRequired = bool(m["consentRequired"], d.consentRequired),
            childDirected = bool(m["childDirected"], d.childDirected),
            monitorOnly = bool(m["monitorOnly"], d.monitorOnly),
            blockScreen = bool(m["blockScreen"], d.blockScreen),
            blockScreenText = blockScreenText(m["blockScreenText"]),
            modules = modules(m["modules"], d.modules),
            inline = inline(m["inline"]),
            checkTimeoutMs = (m["checkTimeoutMs"] as? Number)?.toLong() ?: d.checkTimeoutMs,
            motionOnCheck = enumOf<MotionOnCheck>(m["motionOnCheck"]) ?: d.motionOnCheck,
            logLevel = enumOf<LogLevel>(m["logLevel"]) ?: d.logLevel,
            playCloudProjectNumber = (m["playCloudProjectNumber"] as? Number)?.toLong(),
            endpoint = m["endpoint"] as? String,
        )
    }

    fun module(raw: String?): Module? {
        if (raw == null) return null
        val name = raw.replace(Regex("([a-z])([A-Z])"), "\$1_\$2").uppercase(Locale.ROOT)
        return Module.values().firstOrNull { it.name == name }
    }

    fun location(m: Map<*, *>?): Location? {
        if (m == null) return null
        val latitude = (m["latitude"] as? Number)?.toDouble() ?: return null
        val longitude = (m["longitude"] as? Number)?.toDouble() ?: return null
        val location = Location("geoiphub")
        location.latitude = latitude
        location.longitude = longitude
        (m["accuracy"] as? Number)?.let { location.accuracy = it.toFloat() }
        location.time = (m["timestampMs"] as? Number)?.toLong() ?: System.currentTimeMillis()
        if (m["mock"] == true && Build.VERSION.SDK_INT >= 31) location.isMock = true
        return location
    }

    fun decision(d: Decision): Map<String, Any?> = hashMapOf(
        "state" to wire(d.state),
        "enforced" to d.enforced,
        "decided" to wire(d.decided),
        "mode" to wire(d.mode),
        "verdict" to wire(d.verdict),
        "failOpen" to d.failOpen,
        "error" to d.error?.let { sdkError(it) },
    )

    fun checkResult(r: CheckResult): Map<String, Any?> = hashMapOf(
        "action" to wire(r.action),
        "decided" to wire(r.decided),
        "verdict" to wire(r.verdict),
        "mode" to wire(r.mode),
        "score" to r.score,
        "scamRisk" to wire(r.scamRisk),
        "agent" to r.agent,
        "reasons" to ArrayList(r.reasons),
        "token" to r.token,
        "tokenExpiresAtMs" to r.tokenExpiresAtMs,
        "sessionId" to r.sessionId,
        "failOpen" to r.failOpen,
        "error" to r.error?.let { sdkError(it) },
    )

    fun sdkError(e: SdkError): Map<String, Any?> = hashMapOf(
        "code" to wire(e.code),
        "message" to e.message,
        "retryable" to e.retryable,
    )

    private fun modules(raw: Any?, d: Modules): Modules {
        val m = raw as? Map<*, *> ?: return d
        return Modules(
            scam = bool(m["scam"], d.scam),
            input = bool(m["input"], d.input),
            motion = bool(m["motion"], d.motion),
            networkProbes = bool(m["networkProbes"], d.networkProbes),
            attestation = bool(m["attestation"], d.attestation),
            touchBehaviour = bool(m["touchBehaviour"], d.touchBehaviour),
            accessibilitySummary = bool(m["accessibilitySummary"], d.accessibilitySummary),
            remoteAccessQuery = bool(m["remoteAccessQuery"], d.remoteAccessQuery),
            hostLocation = bool(m["hostLocation"], d.hostLocation),
        )
    }

    private fun blockScreenText(raw: Any?): BlockScreenText? {
        val m = raw as? Map<*, *> ?: return null
        val title = m["title"] as? String ?: return null
        val message = m["message"] as? String ?: return null
        return BlockScreenText(title, message)
    }

    private fun inline(raw: Any?): InlineOptions? {
        val m = raw as? Map<*, *> ?: return null
        val hosts = (m["hosts"] as? List<*>)?.filterIsInstance<String>() ?: return null
        return InlineOptions(hosts)
    }

    private fun bool(raw: Any?, fallback: Boolean): Boolean = raw as? Boolean ?: fallback

    private fun wire(e: Enum<*>?): String? = e?.name?.lowercase(Locale.ROOT)

    private inline fun <reified T : Enum<T>> enumOf(raw: Any?): T? {
        val s = raw as? String ?: return null
        return enumValues<T>().firstOrNull { it.name.lowercase(Locale.ROOT) == s }
    }
}
