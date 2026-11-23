package com.geoiphub.traffic.internal.netprobe

import com.geoiphub.traffic.internal.Crypto
import com.geoiphub.traffic.internal.Json
import com.geoiphub.traffic.internal.config.RemoteConfig
import com.geoiphub.traffic.internal.session.NetProbeResult
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

internal class NetProbes(
    clientProvider: Lazy<OkHttpClient>,
    private val elapsed: () -> Long,
) {
    private val pool: ExecutorService = ThreadPoolExecutor(4, 4, 10, TimeUnit.SECONDS, LinkedBlockingQueue()) { r ->
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            r.run()
        }, "geoiphub-probe").also { it.isDaemon = true }
    }.also { it.allowCoreThreadTimeOut(true) }

    private val client: OkHttpClient by clientProvider

    private val probeClient: OkHttpClient by lazy {
        client.newBuilder()
            .connectTimeout(PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(PROBE_TIMEOUT_MS * 2, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    fun run(sid: String, serverNonce: ByteArray, cfg: RemoteConfig, done: (NetProbeResult) -> Unit) {
        pool.execute {
            val udp = ArrayList<Map<String, Any?>>()
            val dnsF = cfg.dnsZone?.let { zone -> pool.submit(Callable { dns(dnsName(serverNonce, zone)) }) }
            val v4F = cfg.dualV4?.let { h -> pool.submit(Callable { dual(h, sid) }) }
            val v6F = cfg.dualV6?.let { h -> pool.submit(Callable { dual(h, sid) }) }
            if (serverNonce.size >= 12) {
                val txn = serverNonce.copyOfRange(0, 12)
                val servers = cfg.stun.sortedByDescending { it.own }.take(2)
                for (s in servers) {
                    val r = Stun.bind(s.host, s.port, txn, STUN_TIMEOUT_MS) { InetAddress.getByName(it) }
                    val m = Json.obj("t" to "udp", "via" to if (s.own) "own" else "public")
                    m.putAll(r)
                    m["srv"] = s.host
                    udp.add(m)
                    if (r["ok"] == true) break
                }
            }
            val dns = dnsF?.let { f -> tryGet { f.get(DNS_TIMEOUT_MS + 200, TimeUnit.MILLISECONDS) } ?: Json.obj("ok" to false) }
            val v4 = v4F?.let { f -> tryGet { f.get(PROBE_TIMEOUT_MS * 2 + 200, TimeUnit.MILLISECONDS) } ?: false }
            val v6 = v6F?.let { f -> tryGet { f.get(PROBE_TIMEOUT_MS * 2 + 200, TimeUnit.MILLISECONDS) } ?: false }
            done(NetProbeResult(udp, dns, v4, v6))
        }
    }

    private fun <T> tryGet(f: () -> T?): T? = try {
        f()
    } catch (t: Throwable) {
        null
    }

    private fun dns(name: String): Map<String, Any?> {
        val start = elapsed()
        return try {
            val a = InetAddress.getAllByName(name)
            Json.obj("ok" to a.isNotEmpty(), "ms" to (elapsed() - start).coerceIn(0, 30000))
        } catch (t: Throwable) {
            Json.obj("ok" to false, "ms" to (elapsed() - start).coerceIn(0, 30000))
        }
    }

    private fun dual(host: String, sid: String): Boolean {
        val req = Request.Builder().url("https://$host/v1/p?sid=$sid").get().build()
        return try {
            probeClient.newCall(req).execute().use { it.code == 204 }
        } catch (t: Throwable) {
            false
        }
    }

    companion object {
        const val STUN_TIMEOUT_MS = 1500
        const val DNS_TIMEOUT_MS = 2000L
        const val PROBE_TIMEOUT_MS = 2000L

        fun dnsName(serverNonce: ByteArray, zone: String): String =
            "n" + Crypto.hex(serverNonce.copyOfRange(0, minOf(10, serverNonce.size))) + "." + zone

        fun family(a: InetAddress): Int = if (a is Inet6Address) 6 else if (a is Inet4Address) 4 else 0
    }
}
