package com.geoiphub.traffic.internal.e2e

import com.geoiphub.traffic.CheckResult
import com.geoiphub.traffic.Decision
import com.geoiphub.traffic.DecisionState
import com.geoiphub.traffic.GeoIPHubListener
import com.geoiphub.traffic.GeoIPHubOptions
import com.geoiphub.traffic.internal.FakePlatform
import com.geoiphub.traffic.internal.Json
import com.geoiphub.traffic.internal.config.RemoteConfig
import com.geoiphub.traffic.internal.session.AppInfo
import com.geoiphub.traffic.internal.session.Engine
import com.geoiphub.traffic.internal.session.FactsRequest
import com.geoiphub.traffic.internal.session.NetProbeResult
import com.geoiphub.traffic.internal.session.Platform
import com.geoiphub.traffic.internal.session.ProofKey
import com.geoiphub.traffic.internal.store.MemoryStore
import com.geoiphub.traffic.internal.transport.Link
import com.geoiphub.traffic.internal.transport.LinkFactory
import com.geoiphub.traffic.internal.transport.LinkListener
import com.geoiphub.traffic.internal.transport.OkLinkFactory
import com.geoiphub.traffic.internal.transport.PinCheck
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

internal class LiveEdgeE2ETest {
    private val endpoint: String? = System.getenv("GEOIPHUB_E2E_ENDPOINT")
    private val key: String? = System.getenv("GEOIPHUB_E2E_KEY")
    private val appId: String = System.getenv("GEOIPHUB_E2E_APP_ID") ?: "com.geoiphub.e2e"
    private val out: File? = System.getenv("GEOIPHUB_E2E_OUT")?.let { File(it) }

    @Before
    fun gate() {
        assumeTrue("GEOIPHUB_E2E_ENDPOINT and GEOIPHUB_E2E_KEY not set", endpoint != null && key != null)
    }

    private class LivePlatform(private val appId: String) : Platform {
        private val t0 = System.nanoTime()
        override val background: Executor = Executor { Thread(it, "e2e-bg").start() }
        override fun nowMs(): Long = System.currentTimeMillis()
        override fun elapsedMs(): Long = (System.nanoTime() - t0) / 1_000_000
        override fun isOnline(): Boolean = true
        override fun appInfo(): AppInfo = AppInfo(appId, "1.0.0", "1", null, "com.android.vending", false)
        override fun integrityVersion(): String? = null
        override fun buildFacts(req: FactsRequest): MutableMap<String, Any?> = FakePlatform.sampleFacts(req)
        override fun runIntegrity(set: String, params: Map<String, Any?>): Map<String, Any?>? = null
        override fun sampleMotion(windowMs: Long, done: (Map<String, Any?>?) -> Unit) = done(null)
        override fun prepareAttestation() {}
        override fun attest(binding: ByteArray, budgetMs: Long, done: (Map<String, Any?>) -> Unit) = done(Json.obj("pi_err" to "not_configured"))
        override fun netProbes(sid: String, serverNonce: ByteArray, cfg: RemoteConfig, done: (NetProbeResult) -> Unit) = done(NetProbeResult(emptyList(), null, true, null))
        override fun proofKey(): ProofKey? = null
        override fun fieldsSnapshot(): Map<String, Any?>? = null
        override fun setCollecting(active: Boolean, mods: Map<String, Boolean>) {}
        override fun showBlockScreen(title: String?, message: String?, reference: String?) {}
        override fun hideBlockScreen() {}
    }

    private class Recorder(private val inner: LinkFactory, private val forceHttp: Boolean) : LinkFactory {
        val received = CopyOnWriteArrayList<Pair<Boolean, Map<String, Any?>>>()
        val sent = CopyOnWriteArrayList<Pair<Boolean, String>>()
        val polls = CopyOnWriteArrayList<String>()
        val afterPoll = CopyOnWriteArrayList<String>()

        private fun wrapListener(l: LinkListener): LinkListener = object : LinkListener {
            override fun onOpen(link: Link) = l.onOpen(link)
            override fun onMessage(link: Link, msg: Map<String, Any?>) {
                received.add(link.http to msg)
                if (polls.isNotEmpty()) afterPoll.add((msg["t"] as? String) ?: "?")
                l.onMessage(link, msg)
            }
            override fun onFailure(link: Link, opened: Boolean, status: Int) = l.onFailure(link, opened, status)
            override fun onClosed(link: Link) = l.onClosed(link)
            override fun onBatch(link: Link, poll: Boolean) = l.onBatch(link, poll)
        }

        private fun wrapLink(link: Link): Link = object : Link {
            override val http: Boolean get() = link.http
            override val pin: String? get() = link.pin
            override fun send(text: String): Boolean {
                sent.add(link.http to text)
                return link.send(text)
            }
            override fun poll(text: String): Boolean {
                polls.add(text)
                return link.poll(text)
            }
            override fun close() = link.close()
        }

        private fun bridge(l: LinkListener): Pair<LinkListener, (Link) -> Link> {
            val map = java.util.Collections.synchronizedMap(java.util.IdentityHashMap<Link, Link>())
            val outer = wrapListener(object : LinkListener {
                override fun onOpen(link: Link) = l.onOpen(map[link] ?: link)
                override fun onMessage(link: Link, msg: Map<String, Any?>) = l.onMessage(map[link] ?: link, msg)
                override fun onFailure(link: Link, opened: Boolean, status: Int) = l.onFailure(map[link] ?: link, opened, status)
                override fun onClosed(link: Link) = l.onClosed(map[link] ?: link)
                override fun onBatch(link: Link, poll: Boolean) = l.onBatch(map[link] ?: link, poll)
            })
            return outer to { raw: Link -> wrapLink(raw).also { map[raw] = it } }
        }

        override fun webSocket(listener: LinkListener): Link {
            if (forceHttp) {
                val dead = object : Link {
                    override val http = false
                    override val pin: String? = null
                    override fun send(text: String) = false
                    override fun close() {}
                }
                Thread { listener.onFailure(dead, false, 0) }.start()
                return dead
            }
            val (l, wrap) = bridge(listener)
            return synchronized(this) { wrap(inner.webSocket(l)) }
        }

        override fun http(listener: LinkListener, sid: String?): Link {
            val (l, wrap) = bridge(listener)
            return synchronized(this) { wrap(inner.http(l, sid)) }
        }

        fun types(): List<String> = received.map { (it.second["t"] as? String) ?: "?" }
        fun sentTypes(): List<String> = sent.flatMap { (_, s) ->
            val m = Json.parseObject(s) ?: return@flatMap listOf("?")
            val msgs = m["msgs"]
            if (msgs is List<*>) msgs.map { ((it as? Map<*, *>)?.get("t") as? String) ?: "?" } else listOf((m["t"] as? String) ?: "?")
        }
    }

    private class Run(val engine: Engine, val rec: Recorder, val exec: ScheduledThreadPoolExecutor, val decided: CountDownLatch, val decision: AtomicReference<Decision>)

    private fun start(forceHttp: Boolean): Run {
        val exec = ScheduledThreadPoolExecutor(1).apply { removeOnCancelPolicy = true }
        val client = lazy { OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build() }
        val pins = PinCheck(PinCheck.BUILT_IN) { emptyList() }
        val rec = Recorder(OkLinkFactory(client, endpoint!!, key!!, pins, { System.currentTimeMillis() }, exec), forceHttp)
        val decided = CountDownLatch(1)
        val decision = AtomicReference<Decision>()
        val listeners = CopyOnWriteArrayList<GeoIPHubListener>()
        listeners.add(object : GeoIPHubListener {
            override fun onDecision(decision0: Decision) {
                if (decision0.state != DecisionState.PENDING) {
                    decision.compareAndSet(null, decision0)
                    decided.countDown()
                }
            }
        })
        val engine = Engine(key!!, GeoIPHubOptions(endpoint = endpoint), LivePlatform(appId), rec, MemoryStore(), exec, Executor { it.run() }, null, listeners)
        engine.start()
        engine.onForeground()
        return Run(engine, rec, exec, decided, decision)
    }

    private var lastNonce: String? = null

    private fun check(run: Run, action: String): CheckResult {
        val done = CountDownLatch(1)
        val res = AtomicReference<CheckResult>()
        val nonce = "e2e-nonce-" + System.nanoTime()
        lastNonce = nonce
        run.engine.check(action, nonce, 8000) {
            res.set(it)
            done.countDown()
        }
        assertTrue("check($action) did not finish", done.await(15, TimeUnit.SECONDS))
        return res.get()
    }

    private fun report(name: String, run: Run, decision: Decision, result: CheckResult) {
        val sid = run.rec.received.firstOrNull { it.second["t"] == "welcome" }?.second?.get("sid") as? String
        val lines = listOf(
            "[$name] received=${run.rec.types()}",
            "[$name] sent=${run.rec.sentTypes()} polls=${run.rec.polls} receivedAfterFirstPoll=${run.rec.afterPoll}",
            "[$name] sid=$sid decision=${decision.state} decided=${decision.decided} mode=${decision.mode} failOpen=${decision.failOpen}",
            "[$name] check action=${result.action} verdict=${result.verdict} score=${result.score} failOpen=${result.failOpen} error=${result.error} token=${if (result.token != null) "present len=" + result.token!!.length else "none"} reasons=${result.reasons}",
        )
        lines.forEach { println(it) }
        out?.let { dir ->
            dir.mkdirs()
            File(dir, "$name.log").writeText(lines.joinToString("\n") + "\n")
            result.token?.let { File(dir, "$name.token").writeText(it) }
            lastNonce?.let { File(dir, "$name.nonce").writeText(it) }
            sid?.let { File(dir, "$name.sid").writeText(it) }
        }
    }

    @Test
    fun webSocketHelloWelcomeFpDecisionThenCheck() {
        val run = start(forceHttp = false)
        try {
            assertTrue("no decision", run.decided.await(15, TimeUnit.SECONDS))
            val d = run.decision.get()
            assertFalse("decision failed open: ${d.error}", d.failOpen)
            val types = run.rec.types()
            assertTrue(types.toString(), "welcome" in types)
            assertTrue(types.toString(), "decision" in types)
            assertTrue(run.rec.sentTypes().toString(), run.rec.sentTypes().containsAll(listOf("hello", "fp")))
            assertTrue(run.rec.received.all { !it.first })
            val r = check(run, "login")
            assertFalse("check failed open: ${r.error}", r.failOpen)
            assertNotNull(r.verdict)
            assertNotNull("no token", r.token)
            assertEquals(3, r.token!!.split('.').size)
            assertTrue("verdict" in run.rec.types())
            report("android-ws", run, d, r)
        } finally {
            run.engine.stop()
            Thread.sleep(300)
            run.exec.shutdownNow()
        }
    }

    @Test
    fun httpFallbackPollDeliversDecisionAndVerdict() {
        val run = start(forceHttp = true)
        try {
            assertTrue("no decision", run.decided.await(20, TimeUnit.SECONDS))
            val d = run.decision.get()
            assertFalse("decision failed open: ${d.error}", d.failOpen)
            assertTrue(run.rec.received.isNotEmpty() && run.rec.received.all { it.first })
            val types = run.rec.types()
            assertTrue(types.toString(), "welcome" in types && "decision" in types)
            val r = check(run, "login")
            assertFalse("check failed open: ${r.error}", r.failOpen)
            assertNotNull(r.verdict)
            assertNotNull("no token", r.token)
            assertTrue("verdict" in run.rec.types())
            assertTrue("no poll sent over HTTP", run.rec.polls.isNotEmpty())
            assertTrue("poll response lacked verdict/decision: ${run.rec.afterPoll}", "verdict" in run.rec.afterPoll && "decision" in run.rec.afterPoll)
            report("android-http", run, d, r)
        } finally {
            run.engine.stop()
            Thread.sleep(300)
            run.exec.shutdownNow()
        }
    }
}
