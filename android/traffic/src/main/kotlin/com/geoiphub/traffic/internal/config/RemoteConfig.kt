package com.geoiphub.traffic.internal.config

import com.geoiphub.traffic.internal.Json
import com.geoiphub.traffic.internal.bool
import com.geoiphub.traffic.internal.list
import com.geoiphub.traffic.internal.long
import com.geoiphub.traffic.internal.map
import com.geoiphub.traffic.internal.str

internal data class StunServer(val host: String, val port: Int, val own: Boolean)

internal data class RemoteConfig(
    val ver: Long,
    val ttlS: Long,
    val enforce: Boolean,
    val kill: Boolean,
    val off: Set<String>,
    val probeSet: String?,
    val probeParams: Map<String, Any?>,
    val stun: List<StunServer>,
    val dnsZone: String?,
    val dualV4: String?,
    val dualV6: String?,
    val pins: List<String>,
    val checks: Int,
    val ev: Int,
    val checkTimeoutMs: Long?,
    val bgSessionS: Long,
    val receivedAtMs: Long,
    val pinnedOrigin: Boolean,
) {
    fun expired(nowMs: Long): Boolean = nowMs - receivedAtMs > ttlS * 1000

    fun toJson(): String = Json.write(
        Json.obj(
            "ver" to ver, "ttl_s" to ttlS, "enf" to if (enforce) "enforce" else "monitor", "kill" to kill,
            "off" to off.toList(),
            "probes" to probeSet?.let { Json.obj("set" to it, "p" to probeParams) },
            "stun" to stun.map { Json.obj("h" to it.host, "p" to it.port, "own" to it.own) },
            "dns" to dnsZone?.let { Json.obj("zone" to it) },
            "dual" to if (dualV4 != null && dualV6 != null) Json.obj("v4" to dualV4, "v6" to dualV6) else null,
            "pins" to pins,
            "limits" to Json.obj("checks" to checks, "ev" to ev, "check_timeout_ms" to checkTimeoutMs, "bg_session_s" to bgSessionS),
            "rx" to receivedAtMs, "po" to pinnedOrigin,
        )
    )

    companion object {
        val MODULE_NAMES = setOf("scam", "input", "touch", "motion", "net_probe", "attest", "a11y", "ra_q", "loc", "integrity", "ev", "udp", "inline", "link")
        private val HOST = Regex("^(?=.{1,253}$)[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)*$")
        private val PIN = Regex("^[A-Za-z0-9+/]{43}=$")
        private val SET = Regex("^[a-z0-9]{1,16}$")

        fun default(): RemoteConfig = RemoteConfig(
            ver = 0, ttlS = 0, enforce = false, kill = false, off = emptySet(), probeSet = null,
            probeParams = emptyMap(), stun = listOf(StunServer("stun.geoiphub.com", 3478, true)),
            dnsZone = null, dualV4 = null, dualV6 = null, pins = emptyList(), checks = 20, ev = 50,
            checkTimeoutMs = null, bgSessionS = 1800, receivedAtMs = 0, pinnedOrigin = false,
        )

        fun parse(m: Map<String, Any?>, nowMs: Long, pinnedOrigin: Boolean): RemoteConfig? {
            val ver = m.long("ver") ?: return null
            if (ver < 1) return null
            val ttl = (m.long("ttl_s") ?: return null).coerceIn(60, 2592000)
            val d = default()
            val probes = m.map("probes")
            val set = probes?.str("set")?.takeIf { SET.matches(it) }
            val params = LinkedHashMap<String, Any?>()
            probes?.map("p")?.forEach { (k, v) ->
                if (params.size < 32 && Regex("^[a-z0-9_]{1,24}$").matches(k) && (v is String && v.length <= 256 || v is Number || v is Boolean)) params[k] = v
            }
            val stun = m.list("stun")?.mapNotNull { x ->
                @Suppress("UNCHECKED_CAST")
                val s = x as? Map<String, Any?> ?: return@mapNotNull null
                val h = s.str("h")?.takeIf { HOST.matches(it) } ?: return@mapNotNull null
                val p = s.long("p")?.toInt()?.takeIf { it in 1..65535 } ?: return@mapNotNull null
                StunServer(h, p, s.bool("own") ?: false)
            }?.take(4)
            val limits = m.map("limits")
            val dual = m.map("dual")
            return RemoteConfig(
                ver = ver,
                ttlS = ttl,
                enforce = m.str("enf") == "enforce",
                kill = m.bool("kill") == true,
                off = m.list("off")?.mapNotNull { it as? String }?.filter { it in MODULE_NAMES }?.toSet() ?: emptySet(),
                probeSet = set,
                probeParams = params,
                stun = stun ?: d.stun,
                dnsZone = m.map("dns")?.str("zone")?.takeIf { HOST.matches(it) },
                dualV4 = dual?.str("v4")?.takeIf { HOST.matches(it) },
                dualV6 = dual?.str("v6")?.takeIf { HOST.matches(it) },
                pins = if (pinnedOrigin) m.list("pins")?.mapNotNull { it as? String }?.filter { PIN.matches(it) }?.take(6) ?: emptyList() else emptyList(),
                checks = limits?.long("checks")?.toInt()?.coerceIn(0, 100) ?: d.checks,
                ev = limits?.long("ev")?.toInt()?.coerceIn(0, 200) ?: d.ev,
                checkTimeoutMs = limits?.long("check_timeout_ms")?.coerceIn(500, 10000),
                bgSessionS = limits?.long("bg_session_s")?.coerceIn(60, 86400) ?: d.bgSessionS,
                receivedAtMs = nowMs,
                pinnedOrigin = pinnedOrigin,
            )
        }

        fun fromCache(text: String): RemoteConfig? {
            val m = Json.parseObject(text) ?: return null
            val rx = m.long("rx") ?: return null
            val po = m.bool("po") ?: false
            return parse(m, rx, po)
        }
    }
}
