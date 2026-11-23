package com.geoiphub.traffic.internal.collect.network

import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.telephony.TelephonyManager
import com.geoiphub.traffic.internal.Crypto
import com.geoiphub.traffic.internal.Json
import com.geoiphub.traffic.internal.guard
import com.geoiphub.traffic.internal.store.Store
import java.util.Locale

internal class NetworkFacts(
    private val context: Context,
    private val appKey: String,
    private val store: Store,
) {
    private val cm: ConnectivityManager? = guard(null) { context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager }
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var simChecked = false
    private var simChanged: Boolean? = null

    @Volatile
    var lastTransport: List<String>? = null
        private set

    @Volatile
    private var lastVpn: Boolean? = null

    @Volatile
    private var lastProxy: Boolean? = null

    fun online(): Boolean = guard(true) {
        val c = cm ?: return@guard true
        val n = c.activeNetwork ?: return@guard false
        val caps = c.getNetworkCapabilities(n) ?: return@guard true
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun networkKey(): String? = guard(null) {
        val c = cm ?: return@guard "default"
        val n = c.activeNetwork ?: return@guard null
        val caps = c.getNetworkCapabilities(n)
        n.toString() + ":" + transports(caps).joinToString(",")
    }

    fun net(): Map<String, Any?> {
        val m = Json.obj()
        val c = cm
        if (c == null) {
            m["proxy"] = proxy(null)
            return m
        }
        val n = guard(null) { c.activeNetwork }
        val caps = n?.let { guard(null) { c.getNetworkCapabilities(it) } }
        val lp = n?.let { guard(null) { c.getLinkProperties(it) } }
        val tr = if (n == null) listOf("none") else transports(caps)
        m["transport"] = tr
        if (caps != null) {
            val vpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            m["vpn"] = Json.obj("on" to vpn, "src" to "api")
            m["validated"] = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            m["metered"] = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        } else if (n == null) {
            m["vpn"] = Json.obj("on" to false, "src" to "api")
        }
        if (Build.VERSION.SDK_INT >= 28) {
            m["private_dns"] = if (lp == null) null else when {
                !lp.isPrivateDnsActive -> "off"
                lp.privateDnsServerName != null -> "strict"
                else -> "opportunistic"
            }
        }
        m["proxy"] = proxy(lp)
        return m
    }

    private fun transports(caps: NetworkCapabilities?): List<String> {
        if (caps == null) return listOf("other")
        val out = ArrayList<String>(2)
        fun t(id: Int, name: String) {
            if (out.size < 4 && caps.hasTransport(id)) out.add(name)
        }
        t(NetworkCapabilities.TRANSPORT_WIFI, "wifi")
        t(NetworkCapabilities.TRANSPORT_CELLULAR, "cellular")
        t(NetworkCapabilities.TRANSPORT_ETHERNET, "ethernet")
        t(NetworkCapabilities.TRANSPORT_VPN, "vpn")
        t(NetworkCapabilities.TRANSPORT_BLUETOOTH, "bluetooth")
        if (Build.VERSION.SDK_INT >= 31) t(NetworkCapabilities.TRANSPORT_USB, "usb")
        if (Build.VERSION.SDK_INT >= 35) t(NetworkCapabilities.TRANSPORT_SATELLITE, "satellite")
        if (out.isEmpty()) out.add("other")
        return out
    }

    private fun proxy(lp: LinkProperties?): Map<String, Any?> {
        val info = guard(null) { lp?.httpProxy ?: cm?.defaultProxy }
        var host: String? = null
        var port = 0
        var kind: String? = null
        if (info != null) {
            val pac = guard(null) { info.pacFileUrl }
            if (pac != null && pac != Uri.EMPTY && !pac.toString().isNullOrEmpty()) {
                kind = "pac"
                host = pac.host
                port = if (pac.port > 0) pac.port else if (pac.scheme == "https") 443 else 80
            } else if (!info.host.isNullOrEmpty()) {
                kind = "http"
                host = info.host
                port = info.port
            }
        }
        if (host == null) {
            val h = System.getProperty("http.proxyHost") ?: System.getProperty("https.proxyHost")
            if (!h.isNullOrEmpty()) {
                kind = "http"
                host = h
                port = (System.getProperty("http.proxyPort") ?: System.getProperty("https.proxyPort"))?.toIntOrNull() ?: 0
            }
        }
        if (host == null) {
            val h = System.getProperty("socksProxyHost")
            if (!h.isNullOrEmpty()) {
                kind = "socks"
                host = h
                port = System.getProperty("socksProxyPort")?.toIntOrNull() ?: 1080
            }
        }
        if (host == null) return Json.obj("set" to false)
        return describeProxy(appKey, kind ?: "other", host, port)
    }

    fun sim(): Map<String, Any?>? = telephony { tm ->
        val m = Json.obj()
        m["state"] = when (guard(TelephonyManager.SIM_STATE_UNKNOWN) { tm.simState }) {
            TelephonyManager.SIM_STATE_READY -> "ready"
            TelephonyManager.SIM_STATE_ABSENT -> "absent"
            TelephonyManager.SIM_STATE_PIN_REQUIRED, TelephonyManager.SIM_STATE_PUK_REQUIRED,
            TelephonyManager.SIM_STATE_NETWORK_LOCKED, 7 -> "locked"
            else -> "unknown"
        }
        iso(guard(null) { tm.simCountryIso })?.let { m["iso"] = it }
        mccmnc(guard(null) { tm.simOperator })?.let { m["mccmnc"] = it }
        guard(Unit) {
            @Suppress("DEPRECATION")
            val slots = if (Build.VERSION.SDK_INT >= 30) tm.activeModemCount else tm.phoneCount
            m["slots"] = slots.coerceIn(0, 8)
        }
        m
    }

    fun netOp(): Map<String, Any?>? = telephony { tm ->
        val m = Json.obj()
        iso(guard(null) { tm.networkCountryIso })?.let { m["iso"] = it }
        mccmnc(guard(null) { tm.networkOperator })?.let { m["mccmnc"] = it }
        guard(Unit) { m["roaming"] = tm.isNetworkRoaming }
        if (m.isEmpty()) null else m
    }

    @Synchronized
    fun simChanged(sim: Map<String, Any?>?): Boolean? {
        if (simChecked) return simChanged
        simChecked = true
        val op = sim?.get("mccmnc") as? String
        val iso = sim?.get("iso") as? String
        if (op == null && iso == null) return null.also { simChanged = null }
        val h = Crypto.b64url(Crypto.sha256("gh-sim\n${op ?: ""}\n${iso ?: ""}"))
        val last = store.get(SIM_FILE)
        store.put(SIM_FILE, h)
        simChanged = if (last == null) false else last != h
        return simChanged
    }

    private fun <T> telephony(f: (TelephonyManager) -> T?): T? = guard(null) {
        if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) return@guard null
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager ?: return@guard null
        f(tm)
    }

    fun watch(onChange: (key: String?, events: List<Pair<String, Map<String, Any?>?>>) -> Unit) {
        val c = cm ?: return
        if (callback != null) return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = changed()
            override fun onLost(network: Network) = changed()
            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) = changed()
            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) = changed()

            private fun changed() {
                val events = diff()
                onChange(networkKey(), events)
            }
        }
        guard(Unit) {
            if (Build.VERSION.SDK_INT >= 24) {
                c.registerDefaultNetworkCallback(cb)
            } else {
                c.registerNetworkCallback(NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), cb)
            }
            callback = cb
            diff()
        }
    }

    fun unwatch() {
        val cb = callback ?: return
        callback = null
        guard(Unit) { cm?.unregisterNetworkCallback(cb) }
    }

    @Synchronized
    private fun diff(): List<Pair<String, Map<String, Any?>?>> {
        val n = net()
        val out = ArrayList<Pair<String, Map<String, Any?>?>>()
        @Suppress("UNCHECKED_CAST")
        val tr = n["transport"] as? List<String>
        @Suppress("UNCHECKED_CAST")
        val vpn = (n["vpn"] as? Map<String, Any?>)?.get("on") as? Boolean
        @Suppress("UNCHECKED_CAST")
        val proxy = (n["proxy"] as? Map<String, Any?>)?.get("set") as? Boolean
        if (lastTransport != null && tr != null && tr != lastTransport) out.add("net_change" to Json.obj("transport" to tr))
        if (lastVpn != null && vpn != null && vpn != lastVpn) out.add((if (vpn) "vpn_on" else "vpn_off") to null)
        if (lastProxy != null && proxy != null && proxy != lastProxy) out.add((if (proxy) "proxy_on" else "proxy_off") to null)
        lastTransport = tr ?: lastTransport
        lastVpn = vpn ?: lastVpn
        lastProxy = proxy ?: lastProxy
        return out
    }

    companion object {
        const val SIM_FILE = "sim"

        fun iso(s: String?): String? = s?.lowercase(Locale.ROOT)?.takeIf { Regex("^[a-z]{2}$").matches(it) }

        fun mccmnc(s: String?): String? = s?.takeIf { Regex("^[0-9]{5,6}$").matches(it) }

        fun describeProxy(appKey: String, kind: String, host: String, port: Int): Map<String, Any?> {
            val h = host.lowercase(Locale.ROOT).trim().removePrefix("[").removeSuffix("]")
            val m = Json.obj("set" to true, "kind" to kind, "cls" to classify(h))
            m["h"] = Crypto.keyedHash(appKey, "$h:$port")
            return m
        }

        fun classify(host: String): String {
            val h = host.lowercase(Locale.ROOT)
            if (h == "localhost" || h.endsWith(".localhost")) return "loopback"
            val v4 = parseV4(h)
            if (v4 != null) {
                val a = v4[0]
                val b = v4[1]
                return when {
                    a == 127 -> "loopback"
                    a == 10 || a == 0 -> "private"
                    a == 172 && b in 16..31 -> "private"
                    a == 192 && b == 168 -> "private"
                    a == 169 && b == 254 -> "private"
                    a == 100 && b in 64..127 -> "private"
                    else -> "public"
                }
            }
            if (h.contains(':') && Regex("^[0-9a-f:.]+$").matches(h)) {
                return when {
                    h == "::1" -> "loopback"
                    h.startsWith("fc") || h.startsWith("fd") || h.startsWith("fe8") || h.startsWith("fe9") ||
                        h.startsWith("fea") || h.startsWith("feb") || h == "::" -> "private"
                    h.startsWith("::ffff:") -> classify(h.removePrefix("::ffff:"))
                    else -> "public"
                }
            }
            return "name"
        }

        private fun parseV4(h: String): IntArray? {
            val p = h.split('.')
            if (p.size != 4) return null
            val out = IntArray(4)
            for (i in 0 until 4) {
                val v = p[i].toIntOrNull() ?: return null
                if (v !in 0..255 || p[i].isEmpty() || p[i].length > 3) return null
                out[i] = v
            }
            return out
        }
    }
}
