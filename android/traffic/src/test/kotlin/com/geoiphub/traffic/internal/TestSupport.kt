package com.geoiphub.traffic.internal

import com.geoiphub.traffic.internal.config.RemoteConfig
import com.geoiphub.traffic.internal.session.AppInfo
import com.geoiphub.traffic.internal.session.FactsRequest
import com.geoiphub.traffic.internal.session.NetProbeResult
import com.geoiphub.traffic.internal.session.Platform
import com.geoiphub.traffic.internal.session.ProofKey
import com.geoiphub.traffic.internal.transport.Link
import com.geoiphub.traffic.internal.transport.LinkFactory
import com.geoiphub.traffic.internal.transport.LinkListener
import java.io.File
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.util.PriorityQueue
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.Callable
import java.util.concurrent.Delayed
import java.util.concurrent.Executor
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

internal object Protocol {
    val dir: File = File(System.getProperty("geoiphub.protocolDir") ?: "../../protocol")
    val out: File = File(System.getProperty("geoiphub.contractOut") ?: "build/contract")

    fun samples(group: String, kind: String): List<File> =
        File(dir, "samples/$group/$kind").listFiles { f -> f.name.endsWith(".json") }?.sortedBy { it.name } ?: emptyList()

    fun write(group: String, name: String, json: String) {
        val d = File(out, group)
        d.mkdirs()
        File(d, "$name.json").writeText(json)
    }
}

internal class ManualScheduler : AbstractExecutorService(), ScheduledExecutorService {
    var now = 0L
    private var seq = 0L

    inner class Task(val at: Long, val r: Runnable) : ScheduledFuture<Any?> {
        val id = seq++
        var cancelled = false
        var done = false
        override fun compareTo(other: Delayed?): Int {
            val o = other as Task
            return if (at != o.at) at.compareTo(o.at) else id.compareTo(o.id)
        }
        override fun getDelay(unit: TimeUnit): Long = unit.convert(at - now, TimeUnit.MILLISECONDS)
        override fun cancel(mayInterruptIfRunning: Boolean): Boolean {
            cancelled = true
            return true
        }
        override fun isCancelled(): Boolean = cancelled
        override fun isDone(): Boolean = done || cancelled
        override fun get(): Any? = null
        override fun get(timeout: Long, unit: TimeUnit): Any? = null
    }

    private val q = PriorityQueue<Task>()

    override fun execute(command: Runnable) {
        q.add(Task(now, command))
    }

    fun runDue() {
        while (true) {
            val t = q.peek() ?: return
            if (t.at > now) return
            q.poll()
            if (!t.cancelled) {
                t.done = true
                t.r.run()
            }
        }
    }

    fun advance(ms: Long) {
        val end = now + ms
        while (true) {
            runDue()
            val t = q.peek()
            if (t == null || t.at > end) break
            now = t.at
        }
        now = end
        runDue()
    }

    override fun schedule(command: Runnable, delay: Long, unit: TimeUnit): ScheduledFuture<*> =
        Task(now + unit.toMillis(delay), command).also { q.add(it) }

    override fun <V : Any?> schedule(callable: Callable<V>, delay: Long, unit: TimeUnit): ScheduledFuture<V> = throw UnsupportedOperationException()
    override fun scheduleAtFixedRate(command: Runnable, initialDelay: Long, period: Long, unit: TimeUnit): ScheduledFuture<*> = throw UnsupportedOperationException()
    override fun scheduleWithFixedDelay(command: Runnable, initialDelay: Long, delay: Long, unit: TimeUnit): ScheduledFuture<*> = throw UnsupportedOperationException()
    override fun shutdown() {}
    override fun shutdownNow(): MutableList<Runnable> = mutableListOf()
    override fun isShutdown(): Boolean = false
    override fun isTerminated(): Boolean = false
    override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = true
}

internal class SoftwareProofKey : ProofKey {
    private val kp = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    val public: ECPublicKey = kp.public as ECPublicKey
    private val x = Crypto.b64url(Crypto.unsigned32(public.w.affineX))
    private val y = Crypto.b64url(Crypto.unsigned32(public.w.affineY))
    override val jkt: String = Crypto.jwkThumbprint(x, y)
    override val publicJwk: Map<String, Any?> = Json.obj("kty" to "EC", "crv" to "P-256", "x" to x, "y" to y)
    override fun sign(input: ByteArray): ByteArray? {
        val s = Signature.getInstance("SHA256withECDSA")
        s.initSign(kp.private)
        s.update(input)
        return Crypto.derToJose(s.sign())
    }
}

internal class FakePlatform(private val sched: ManualScheduler) : Platform {
    var online = true
    var wallStart = 1795000000000L
    var integrity: String? = "0.9.0"
    var proof: ProofKey? = null
    var collecting = false
    val blockScreens = ArrayList<String?>()
    var attestCalls = 0
    var prepareCalls = 0
    var attestMs = 100L
    var motionCalls = ArrayList<Long>()
    var lastBinding: ByteArray? = null
    var facts: (FactsRequest) -> MutableMap<String, Any?> = { req -> sampleFacts(req) }

    override val background: Executor = Executor { it.run() }
    override fun nowMs(): Long = wallStart + sched.now
    override fun elapsedMs(): Long = sched.now
    override fun isOnline(): Boolean = online
    override fun appInfo(): AppInfo = AppInfo("com.example.shop", "4.12.0", "41200", "3f1a9c0e2b7d4a6f8e1c3b5d7f9a0c2e4b6d8f0a1c3e5b7d9f1a3c5e7b9d0f2a", "com.android.vending", false)
    override fun integrityVersion(): String? = integrity
    override fun buildFacts(req: FactsRequest): MutableMap<String, Any?> = facts(req)
    override fun runIntegrity(set: String, params: Map<String, Any?>): Map<String, Any?>? =
        if (integrity == null) null else Json.obj("v" to "0.9.0", "set" to set, "ms" to 12, "emu" to Json.obj("n" to 0), "root" to Json.obj("n" to 1, "m" to listOf("r12")), "hook" to Json.obj("n" to 0), "clone" to Json.obj("n" to 0), "debugger" to false, "instr" to false)
    override fun sampleMotion(windowMs: Long, done: (Map<String, Any?>?) -> Unit) {
        motionCalls.add(windowMs)
        sched.schedule({ done(Json.obj("n" to 100, "ms" to windowMs, "acc" to 3, "gyr" to 2, "const" to false)) }, windowMs, TimeUnit.MILLISECONDS)
    }
    override fun prepareAttestation() {
        prepareCalls++
    }
    override fun attest(binding: ByteArray, budgetMs: Long, done: (Map<String, Any?>) -> Unit) {
        attestCalls++
        lastBinding = binding
        sched.schedule({ done(Json.obj("pi_err" to "not_configured", "ka" to listOf("MIIB2zCCAYGgAwIBAgIBATAKBggqhkjOPQQDAjA5MQ==", "MIICMjCCAbmgAwIBAgIKA4gmZ2BliZaGDjAKBggq=="))) }, attestMs, TimeUnit.MILLISECONDS)
    }
    override fun netProbes(sid: String, serverNonce: ByteArray, cfg: RemoteConfig, done: (NetProbeResult) -> Unit) {
        done(NetProbeResult(listOf(Json.obj("t" to "udp", "via" to "own", "ok" to true, "addr" to "203.0.113.7", "port" to 40211, "fam" to 4, "ms" to 38, "srv" to "stun.geoiphub.com")), Json.obj("ok" to true, "ms" to 41), true, null))
    }
    override fun proofKey(): ProofKey? = proof
    override fun fieldsSnapshot(): Map<String, Any?>? = Json.obj("marked" to 1, "paste" to 0, "dwell_b" to "2to10s", "app_switch" to 0)
    override fun setCollecting(active: Boolean, mods: Map<String, Boolean>) {
        collecting = active
    }
    override fun showBlockScreen(title: String?, message: String?, reference: String?) {
        blockScreens.add(reference)
    }
    override fun hideBlockScreen() {}

    companion object {
        fun sampleFacts(req: FactsRequest): MutableMap<String, Any?> {
            val m = Json.obj()
            m["hw"] = if (req.child) Json.obj("os" to "android", "os_ver" to "14", "api" to 34) else Json.obj(
                "model" to "Pixel 9", "mfr" to "Google", "brand" to "google", "os" to "android", "os_ver" to "16", "api" to 36,
                "patch" to "2026-10", "abi" to listOf("arm64-v8a"), "cores" to 8, "screen" to Json.obj("w" to 1080, "h" to 2424, "dpi" to 420),
                "sensors" to Json.obj("acc" to 1, "gyr" to 1, "mag" to 1, "bar" to 1),
            )
            if (!req.child) m["ids"] = Json.obj("iid" to "0b9e7f2c-3d4a-4b5c-9e8f-1a2b3c4d5e6f", "iid_new" to false, "iid_age_d" to 41, "aid_h" to Crypto.keyedHash("ak_Q2hhbmdlTWVJblRlc3RzMDEx", "abcdef0123456789"))
            m["locale"] = Json.obj("tz" to "Europe/Berlin", "tzo" to 60, "langs" to listOf("de-DE", "en-US"), "region" to "de", "h24" to true)
            m["clock"] = Json.obj("ct" to 1795000000163L, "auto" to true)
            m["net"] = Json.obj("transport" to listOf("cellular"), "vpn" to Json.obj("on" to false, "src" to "api"), "validated" to true, "metered" to true, "private_dns" to "opportunistic", "proxy" to Json.obj("set" to false))
            m["sim"] = Json.obj("state" to "ready", "iso" to "de", "mccmnc" to "26201", "slots" to 1)
            m["net_op"] = Json.obj("iso" to "de", "mccmnc" to "26201", "roaming" to false)
            if (!req.child) m["sim_changed"] = false
            m["dev"] = Json.obj("devopts" to "unknown", "adb" to "unknown", "adb_wifi" to "unknown")
            m["env"] = Json.obj("profile" to "main")
            if (req.mods["scam"] == true) m["scam"] = Json.obj("call" to false, "rec" to false, "mirror" to false, "ext_display" to 0, "shots" to 0)
            if (req.mods["input"] == true) m["input"] = Json.obj("total" to 3, "gen" to 0, "inj" to 0, "virt_dev" to 0, "tool_unknown" to 0, "const_press" to 0, "obscured" to 0, "obscured_partial" to 0)
            m["attest_local"] = Json.obj("aapm" to false, "lock_set" to true)
            return m
        }
    }
}

internal class FakeLink(override val http: Boolean, val listener: LinkListener) : Link {
    val sent = ArrayList<String>()
    val polls = ArrayList<String>()
    var closed = false
    override var pin: String? = "ok"
    override fun send(text: String): Boolean {
        if (closed) return false
        sent.add(text)
        return true
    }
    override fun poll(text: String): Boolean {
        if (closed) return false
        polls.add(text)
        return true
    }

    @Suppress("UNCHECKED_CAST")
    fun pollMessages(): List<Map<String, Any?>> = polls.map { Json.parse(it) as Map<String, Any?> }
    override fun close() {
        closed = true
    }

    @Suppress("UNCHECKED_CAST")
    fun messages(): List<Map<String, Any?>> = sent.map { Json.parse(it) as Map<String, Any?> }
    fun types(): List<String?> = messages().map { it["t"] as String? }
}

internal class FakeLinks : LinkFactory {
    val links = ArrayList<FakeLink>()
    override fun webSocket(listener: LinkListener): Link = FakeLink(false, listener).also { links.add(it) }
    override fun http(listener: LinkListener, sid: String?): Link = FakeLink(true, listener).also { links.add(it) }
    val last get() = links.last()
}
