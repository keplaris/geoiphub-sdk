package com.geoiphub.traffic.internal.session

import com.geoiphub.traffic.Action
import com.geoiphub.traffic.CheckResult
import com.geoiphub.traffic.Collection
import com.geoiphub.traffic.Decision
import com.geoiphub.traffic.DecisionState
import com.geoiphub.traffic.ErrorCode
import com.geoiphub.traffic.GeoIPHubListener
import com.geoiphub.traffic.GeoIPHubOptions
import com.geoiphub.traffic.Mode
import com.geoiphub.traffic.Module
import com.geoiphub.traffic.MotionOnCheck
import com.geoiphub.traffic.ScamRisk
import com.geoiphub.traffic.SdkError
import com.geoiphub.traffic.Verdict
import com.geoiphub.traffic.internal.Crypto
import com.geoiphub.traffic.internal.Json
import com.geoiphub.traffic.internal.Log
import com.geoiphub.traffic.internal.config.RemoteConfig
import com.geoiphub.traffic.internal.list
import com.geoiphub.traffic.internal.long
import com.geoiphub.traffic.internal.map
import com.geoiphub.traffic.internal.store.Store
import com.geoiphub.traffic.internal.str
import com.geoiphub.traffic.internal.transport.Link
import com.geoiphub.traffic.internal.transport.LinkFactory
import com.geoiphub.traffic.internal.transport.LinkListener
import java.util.ArrayDeque
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor
import java.util.concurrent.Future
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

internal class Engine(
    private val appKey: String,
    private val options: GeoIPHubOptions,
    private val platform: Platform,
    private val links: LinkFactory,
    private val store: Store,
    private val exec: ScheduledExecutorService,
    private val callbacks: Executor,
    private val wrapper: Pair<String, String>?,
    private val listeners: CopyOnWriteArrayList<GeoIPHubListener>,
) : LinkListener {

    private class Session {
        var sid: String? = null
        var nonce: String? = null
        var bgAt: Long? = null
        var fpSeq = 0
        var checksUsed = 0
        var evSent = 0
        var evDropped = 0
        var decided = false
        var decisionAt = 0L
        var facts: MutableMap<String, Any?>? = null
        var factsPending = false
        var integrity: Map<String, Any?>? = null
        var integrityRan = false
        var netProbe: MutableMap<String, Any?> = LinkedHashMap()
        var probedNetwork: String? = null
        var lastSignature: String? = null
        var helloAt = 0L
    }

    private class Out(val text: String, val bytes: Int, val isEvent: Boolean, val isFp: Boolean)

    private inner class PendingCheck(
        val id: String,
        val action: String,
        val nonce: String?,
        val timeoutMs: Long,
        val startedAt: Long,
        val callback: (CheckResult) -> Unit,
    ) {
        val done = AtomicBoolean(false)
        var sent = false
        var retried = false
        var motion: Map<String, Any?>? = null
        var motionDone = false
        var att: Map<String, Any?>? = null
        var attDone = false
        var attStarted = false
        var factsDone = false
        var windowElapsed = false
        var message: String? = null
        val tasks = ArrayList<Future<*>>()
    }

    private class PendingToken(val id: String, val kind: String, val deadline: Long, val callback: (String?) -> Unit) {
        val done = AtomicBoolean(false)
        var sent = false
        var task: Future<*>? = null
    }

    private val errorTimes = HashMap<ErrorCode, Long>()

    @Volatile
    var decision: Decision = Decision(DecisionState.PENDING, false, null, Mode.MONITOR, null, false, null)
        private set

    @Volatile
    var sessionId: String? = null
        private set

    @Volatile
    private var inlineToken: String? = null

    @Volatile
    private var inlineExpS: Long = 0

    @Volatile
    private var accountHash: String? = null

    @Volatile
    var running = false
        private set

    @Volatile
    private var consent: Boolean? = null

    @Volatile
    private var killed = false

    @Volatile
    private var badKey = false

    @Volatile
    private var disabledByServer = false
    @Volatile
    private var cfg: RemoteConfig = RemoteConfig.default()

    fun extraPins(): List<String> = cfg.pins
    private val switches = HashMap<Module, Boolean>()
    private var location: LocationFix? = null
    private var foreground = false
    private var session: Session? = null
    private var link: Link? = null
    private var linkOpen = false
    private var welcomed = false
    private var useHttp = false
    private var wsOpenedOnce = false
    private var attempts = 0
    private var retryTask: Future<*>? = null
    private var closeTask: Future<*>? = null
    private var decisionTimeoutTask: Future<*>? = null
    private var inlineTask: Future<*>? = null
    private var pollTask: Future<*>? = null
    private var pollInFlight = false
    private var pollAnswers = 0
    private var answers = 0
    private var wantOpen = false
    private var holdUntil = 0L
    private var holdError: SdkError? = null
    private var stopProtocolUntilForeground = false
    private val queue = ArrayDeque<Out>()
    private var queuedBytes = 0
    private val checks = LinkedHashMap<String, PendingCheck>()
    private val tokens = LinkedHashMap<String, PendingToken>()
    private var reqSeq = 0
    private var networkKey: String? = null
    private var lastSid: String? = null

    init {
        Module.values().forEach { switches[it] = defaultModule(it) }
    }

    private fun defaultModule(m: Module): Boolean = when (m) {
        Module.SCAM -> options.modules.scam
        Module.INPUT -> options.modules.input
        Module.MOTION -> options.modules.motion
        Module.NETWORK_PROBES -> options.modules.networkProbes
        Module.ATTESTATION -> options.modules.attestation
        Module.TOUCH_BEHAVIOUR -> options.modules.touchBehaviour
        Module.ACCESSIBILITY_SUMMARY -> options.modules.accessibilitySummary
        Module.REMOTE_ACCESS_QUERY -> options.modules.remoteAccessQuery
        Module.HOST_LOCATION -> options.modules.hostLocation
    }

    private val strict get() = options.collection == Collection.STRICT
    private val child get() = options.childDirected

    fun post(f: () -> Unit) {
        try {
            exec.execute {
                try {
                    f()
                } catch (t: Throwable) {
                    Log.e("internal error", t)
                    emitError(ErrorCode.INTERNAL, "Internal error.")
                }
            }
        } catch (t: Throwable) {
        }
    }

    private fun later(ms: Long, f: () -> Unit): Future<*>? =
        try {
            exec.schedule({
                try {
                    f()
                } catch (t: Throwable) {
                    Log.e("internal error", t)
                }
            }, ms.coerceAtLeast(0), TimeUnit.MILLISECONDS)
        } catch (t: Throwable) {
            null
        }

    private fun deliver(f: () -> Unit) {
        try {
            callbacks.execute {
                try {
                    f()
                } catch (t: Throwable) {
                    Log.w("listener threw " + t.javaClass.simpleName)
                }
            }
        } catch (t: Throwable) {
        }
    }

    fun start() = post {
        running = true
        loadConfig()
        if (cfg.kill && !cfg.expired(platform.nowMs())) {
            killed = true
            setDecision(failOpenDecision(err(ErrorCode.DISABLED)))
        } else {
            setDecision(Decision(DecisionState.PENDING, false, null, configuredMode(), null, false, null))
        }
        updateCollecting()
        warmAttestation()
        if (foreground) onForegroundInternal()
    }

    private fun warmAttestation() {
        if (canRun() && mods()["attest"] == true) platform.prepareAttestation()
    }

    fun stop() = post {
        running = false
        wantOpen = false
        failAll(err(ErrorCode.NOT_STARTED))
        closeLink(sendBg = false)
        cancel(retryTask, closeTask, decisionTimeoutTask, inlineTask, pollTask)
        session = null
        sessionId = null
        inlineToken = null
        queue.clear()
        queuedBytes = 0
        platform.setCollecting(false, mods())
        platform.hideBlockScreen()
    }

    private fun loadConfig() {
        val cached = store.get(CFG_FILE)?.let { RemoteConfig.fromCache(it) }
        if (cached != null) cfg = cached
    }

    private fun configuredMode(): Mode = if (options.monitorOnly || !cfg.enforce) Mode.MONITOR else Mode.ENFORCE

    private fun canRun(): Boolean =
        running && !killed && !badKey && !disabledByServer && consentOk()

    private fun consentOk(): Boolean = if (options.consentRequired) consent == true else consent != false

    fun mods(): Map<String, Boolean> {
        val off = cfg.off
        fun on(m: Module, name: String) = switches[m] == true && name !in off
        return linkedMapOf(
            "scam" to on(Module.SCAM, "scam"),
            "input" to on(Module.INPUT, "input"),
            "touch" to (!child && on(Module.TOUCH_BEHAVIOUR, "touch")),
            "motion" to on(Module.MOTION, "motion"),
            "net_probe" to on(Module.NETWORK_PROBES, "net_probe"),
            "attest" to on(Module.ATTESTATION, "attest"),
            "a11y" to on(Module.ACCESSIBILITY_SUMMARY, "a11y"),
            "ra_q" to on(Module.REMOTE_ACCESS_QUERY, "ra_q"),
            "loc" to (!child && on(Module.HOST_LOCATION, "loc")),
            "integrity" to (platform.integrityVersion() != null && "integrity" !in off),
        )
    }

    private fun updateCollecting() {
        platform.setCollecting(canRun() && (foreground || checks.isNotEmpty()), mods())
    }

    fun setConsent(granted: Boolean) = post {
        consent = granted
        if (!granted) {
            wantOpen = false
            failAll(err(ErrorCode.CONSENT_REQUIRED))
            closeLink(sendBg = false)
            session = null
            sessionId = null
            inlineToken = null
            queue.clear()
            queuedBytes = 0
            setDecision(failOpenDecision(err(ErrorCode.CONSENT_REQUIRED)))
            updateCollecting()
        } else {
            updateCollecting()
            warmAttestation()
            if (decision.failOpen && decision.error?.code == ErrorCode.CONSENT_REQUIRED) {
                setDecision(Decision(DecisionState.PENDING, false, null, configuredMode(), null, false, null))
            }
            if (foreground) onForegroundInternal()
        }
    }

    fun setModuleEnabled(m: Module, enabled: Boolean) = post {
        switches[m] = enabled
        updateCollecting()
    }

    fun setLocation(fix: LocationFix?) = post { location = fix }

    fun identify(accountId: String?) = post {
        if (child) return@post
        val h = accountId?.let { Crypto.accountHash(appKey, it) }
        accountHash = h
        if (canRun() && session != null) enqueue(Json.write(Json.obj("t" to "account", "h" to h)), event = false)
    }

    fun onForeground() = post {
        foreground = true
        onForegroundInternal()
    }

    private fun onForegroundInternal() {
        attempts = 0
        stopProtocolUntilForeground = false
        updateCollecting()
        if (!canRun()) return
        val s = session
        val now = platform.elapsedMs()
        if (s != null && s.bgAt != null) {
            if (now - s.bgAt!! < cfg.bgSessionS * 1000) {
                s.bgAt = null
                event("fg", null)
            } else {
                newSession()
            }
        } else if (s == null) {
            newSession()
        }
        if (!strict) {
            wantOpen = true
            connect()
        }
        ensureInline()
    }

    private fun ensureInline() {
        if (!inlineWanted()) return
        if (tokens.values.any { it.kind == "inline" }) return
        val left = inlineExpS * 1000 - platform.nowMs()
        if (inlineToken == null || left < INLINE_MIN_LEFT_MS) scheduleInline(0) else if (inlineTask == null) scheduleInline((left - left / 5).coerceAtLeast(0))
    }

    fun onBackground() = post {
        foreground = false
        val s = session ?: return@post
        s.bgAt = platform.elapsedMs()
        event("bg", null)
        cancel(inlineTask, retryTask)
        if (checks.isEmpty() && tokens.isEmpty()) {
            wantOpen = false
            closeLink(sendBg = true)
        }
        updateCollecting()
    }

    fun onNetworkChanged(key: String?) = post {
        val changed = key != networkKey
        networkKey = key
        if (!canRun()) return@post
        if (changed && session != null && !strict) refreshFacts(force = false)
        if (key != null && link == null && (wantOpen || checks.isNotEmpty() || tokens.isNotEmpty()) && retryTask == null) {
            attempts = 0
            connect()
        }
        if (changed && welcomed) runProbes()
    }

    fun onFactsChanged() = post {
        if (canRun() && session != null && !strict && welcomed) refreshFacts(force = false)
    }

    fun onEvent(kind: String, detail: Map<String, Any?>?) = post { event(kind, detail) }

    private fun event(kind: String, detail: Map<String, Any?>?) {
        if (!canRun()) return
        if ("ev" in cfg.off) return
        val s = session ?: return
        if (kind in SCAM_EVENTS && mods()["scam"] != true) return
        if (s.evSent >= cfg.ev) {
            s.evDropped++
            return
        }
        s.evSent++
        val m = Json.obj("t" to "ev", "k" to kind, "at" to platform.nowMs())
        if (detail != null && detail.isNotEmpty()) m["d"] = detail
        enqueue(Json.write(m), event = true)
    }

    private fun newSession() {
        cancel(closeTask, decisionTimeoutTask, pollTask)
        pollInFlight = false
        session = Session()
        sessionId = null
        welcomed = false
        useHttp = false
        wsOpenedOnce = false
        queue.clear()
        queuedBytes = 0
        inlineToken = null
        closeLink(sendBg = false)
        if (!decision.failOpen || decision.error?.code != ErrorCode.DISABLED) {
            setDecision(Decision(DecisionState.PENDING, false, null, configuredMode(), null, false, null))
        }
        if (!strict) startFacts(first = true, integrity = true)
    }

    private fun startFacts(first: Boolean, integrity: Boolean) {
        val s = session ?: return
        if (s.factsPending) return
        s.factsPending = true
        val req = FactsRequest(mods(), child, first)
        val runIntegrity = mods()["integrity"] == true && (!s.integrityRan || integrity)
        val set = cfg.probeSet ?: DEFAULT_SET
        val params = cfg.probeParams
        platform.background.execute {
            val facts = try {
                platform.buildFacts(req)
            } catch (t: Throwable) {
                LinkedHashMap()
            }
            val integ = if (runIntegrity) {
                try {
                    platform.runIntegrity(set, params)
                } catch (t: Throwable) {
                    null
                }
            } else {
                null
            }
            post {
                if (session !== s) return@post
                s.factsPending = false
                s.facts = facts
                if (runIntegrity) {
                    integrityEvents(s.integrity, integ)
                    s.integrity = integ
                    s.integrityRan = true
                }
                if (welcomed) sendFp(force = s.fpSeq == 0)
                checks.values.forEach {
                    if (!it.factsDone) {
                        it.factsDone = true
                        maybeSendCheck(it)
                    }
                }
            }
        }
    }

    private fun integrityEvents(old: Map<String, Any?>?, new: Map<String, Any?>?) {
        if (old == null || new == null) return
        if (old["debugger"] != true && new["debugger"] == true) event("debugger_on", null)
        val oh = (old.map("hook")?.long("n") ?: 0)
        val nh = (new.map("hook")?.long("n") ?: 0)
        if (nh > oh) event("hook_seen", Json.obj("n" to nh.coerceAtMost(1000)))
    }

    private fun refreshFacts(force: Boolean) {
        startFacts(first = false, integrity = false)
        if (force) session?.lastSignature = null
    }

    private fun buildFp(s: Session): Map<String, Any?>? {
        val facts = s.facts ?: return null
        val mods = mods()
        val app = LinkedHashMap<String, Any?>()
        app["seq"] = s.fpSeq + 1
        if (s.evDropped > 0) app["ev_dropped"] = s.evDropped.coerceAtMost(100000)
        app["mods"] = mods
        app.putAll(facts)
        app["integrity_local"] = if (mods["integrity"] == true) s.integrity else null
        if (mods["net_probe"] == true) {
            val np = LinkedHashMap<String, Any?>()
            link?.pin?.let { np["pin"] = it }
            np.putAll(s.netProbe)
            if (np.isNotEmpty()) app["net_probe"] = np
        }
        val loc = location
        if (mods["loc"] == true && loc != null) app["loc"] = locationJson(loc)
        if (Json.utf8Size(app) > FP_APP_MAX) {
            app["trunc"] = true
            for (k in TRUNC_ORDER) {
                if (Json.utf8Size(app) <= FP_APP_MAX) break
                if (k.contains('.')) {
                    val (a, b) = k.split('.')
                    @Suppress("UNCHECKED_CAST")
                    (app[a] as? MutableMap<String, Any?>)?.remove(b)
                } else {
                    app.remove(k)
                }
            }
        }
        return Json.obj("t" to "fp", "d" to Json.obj("app" to app))
    }

    private fun locationJson(l: LocationFix): Map<String, Any?> {
        val m = Json.obj(
            "lat" to Math.round(l.lat.coerceIn(-90.0, 90.0) * 10) / 10.0,
            "lon" to Math.round(l.lon.coerceIn(-180.0, 180.0) * 10) / 10.0,
        )
        l.accuracyM?.let {
            m["acc"] = when {
                it < 100 -> "lt100m"
                it < 1000 -> "lt1km"
                it < 10000 -> "lt10km"
                else -> "gt10km"
            }
        }
        l.ageS?.let { m["age_s"] = it.coerceIn(0, 86400) }
        if (l.mock != null) m["mock"] = l.mock
        return m
    }

    private fun signature(fp: Map<String, Any?>): String {
        @Suppress("UNCHECKED_CAST")
        val app = HashMap((fp["d"] as Map<String, Any?>)["app"] as Map<String, Any?>)
        app.remove("seq")
        app.remove("clock")
        app.remove("input")
        return Json.write(app)
    }

    private fun sendFp(force: Boolean) {
        val s = session ?: return
        if (s.fpSeq >= 1000) return
        val fp = buildFp(s) ?: return
        val sig = signature(fp)
        @Suppress("UNCHECKED_CAST")
        val input = ((fp["d"] as Map<String, Any?>)["app"] as Map<String, Any?>)["input"] as? Map<String, Any?>
        val hasInput = input != null && (input.long("total") ?: 0) > 0
        if (!force && sig == s.lastSignature && !hasInput) return
        s.lastSignature = sig
        s.fpSeq++
        enqueue(Json.write(fp), event = false, fp = true)
    }

    private fun inlineWanted(): Boolean =
        options.inline != null && !child && "inline" !in cfg.off && canRun() && platform.proofKey() != null

    private fun scheduleInline(delayMs: Long) {
        cancel(inlineTask)
        inlineTask = later(delayMs) {
            inlineTask = null
            if (!inlineWanted() || !foreground) return@later
            if (tokens.values.any { it.kind == "inline" }) return@later
            val key = platform.proofKey() ?: return@later
            val id = "i${++reqSeq}"
            val wait = effectiveTimeout() * 2
            val p = PendingToken(id, "inline", platform.elapsedMs() + wait) { }
            tokens[id] = p
            p.task = later(wait) { finishToken(p, null) }
            wantOpen = wantOpen || !strict
            enqueue(Json.write(Json.obj("t" to "inline", "id" to id, "jkt" to key.jkt)), event = false)
            p.sent = true
            connect()
        }
    }

    fun linkToken(callback: (String?) -> Unit) = post {
        if (!canRun() || "link" in cfg.off || !platform.isOnline() || holdError != null && platform.elapsedMs() < holdUntil) {
            deliver { callback(null) }
            return@post
        }
        if (session == null) newSession()
        val id = "l${++reqSeq}"
        val wait = effectiveTimeout()
        val p = PendingToken(id, "link", platform.elapsedMs() + wait, callback)
        tokens[id] = p
        p.task = later(wait) { finishToken(p, null) }
        enqueue(Json.write(Json.obj("t" to "link", "id" to id)), event = false)
        p.sent = true
        connect()
    }

    private fun finishToken(p: PendingToken, token: String?) {
        if (!p.done.compareAndSet(false, true)) return
        answers++
        tokens.remove(p.id)
        p.task?.cancel(false)
        if (p.kind == "link") deliver { p.callback(token) }
        idleCheck()
    }

    fun effectiveTimeout(): Long = (cfg.checkTimeoutMs ?: options.checkTimeoutMs).coerceIn(500, 10000)

    fun check(action: String, nonce: String?, timeoutMs: Long, callback: (CheckResult) -> Unit) = post {
        val timeout = if (timeoutMs > 0) timeoutMs.coerceIn(500, 10000) else effectiveTimeout()
        val pre = precheck()
        if (pre != null) {
            completeCheck(failResult(pre), callback)
            return@post
        }
        if (session == null) newSession()
        val s = session!!
        if (s.checksUsed + checks.size >= cfg.checks) {
            completeCheck(failResult(err(ErrorCode.CHECK_LIMIT)), callback)
            return@post
        }
        val p = PendingCheck("c${++reqSeq}", action, nonce, timeout, platform.elapsedMs(), callback)
        checks[p.id] = p
        updateCollecting()
        later(timeout) { finishCheck(p, failResult(err(ErrorCode.TIMEOUT, "No verdict within $timeout ms."))) }?.let { p.tasks.add(it) }
        val window = collectWindow(timeout)
        later(window) {
            p.windowElapsed = true
            maybeSendCheck(p)
        }?.let { p.tasks.add(it) }
        if (motionWanted(action)) {
            platform.sampleMotion(MOTION_MS.coerceAtMost(window - MOTION_SLACK_MS).coerceAtLeast(MIN_WINDOW_MS / 2)) { m ->
                post {
                    p.motion = m
                    p.motionDone = true
                    maybeSendCheck(p)
                }
            }
        } else {
            p.motionDone = true
        }
        p.factsDone = s.facts != null
        if (!s.factsPending) startFacts(first = s.facts == null, integrity = true)
        if (welcomed) startAttest(p)
        maybeSendCheck(p)
        connect()
    }

    private fun motionWanted(action: String): Boolean = mods()["motion"] == true && when (options.motionOnCheck) {
        MotionOnCheck.ALWAYS -> true
        MotionOnCheck.NEVER -> false
        MotionOnCheck.SENSITIVE -> action in SENSITIVE_ACTIONS
    }

    private fun collectWindow(timeout: Long): Long = (timeout - SEND_MARGIN_MS).coerceIn(MIN_WINDOW_MS, WAIT_CAP_MS)

    private fun precheck(): SdkError? {
        if (!running) return err(ErrorCode.NOT_STARTED)
        if (badKey) return err(ErrorCode.BAD_KEY)
        if (!consentOk()) return err(ErrorCode.CONSENT_REQUIRED)
        if (killed || disabledByServer) return err(ErrorCode.DISABLED)
        val h = holdError
        if (h != null && platform.elapsedMs() < holdUntil) return h
        if (!platform.isOnline()) return err(ErrorCode.OFFLINE)
        return null
    }

    private fun startAttest(p: PendingCheck) {
        if (p.attStarted || p.done.get()) return
        val s = session ?: return
        val sid = s.sid ?: return
        val nonce = s.nonce ?: return
        p.attStarted = true
        if (mods()["attest"] != true) {
            p.attDone = true
            maybeSendCheck(p)
            return
        }
        val budget = (p.startedAt + collectWindow(p.timeoutMs) - platform.elapsedMs()).coerceAtLeast(MIN_ATTEST_MS)
        val binding = Crypto.checkBinding(sid, p.id, p.action, p.nonce, nonce)
        platform.attest(binding, budget) { att ->
            post {
                p.att = att
                p.attDone = true
                maybeSendCheck(p)
            }
        }
    }

    private fun maybeSendCheck(p: PendingCheck) {
        if (p.sent || p.done.get() || !welcomed) return
        val ready = p.motionDone && p.attDone && p.factsDone
        if (!ready && !p.windowElapsed) return
        val s = session ?: return
        sendFp(force = false)
        val m = Json.obj("t" to "check", "id" to p.id, "action" to p.action)
        if (p.nonce != null) m["nonce"] = p.nonce
        accountHash?.let { m["acct"] = it }
        if (inlineWanted()) platform.proofKey()?.let { m["jkt"] = it.jkt }
        p.motion?.let { m["motion"] = it }
        if (mods()["touch"] == true) platform.fieldsSnapshot()?.let { if (it.isNotEmpty()) m["fields"] = it }
        val att = p.att ?: if (mods()["attest"] == true && p.attStarted) Json.obj("pi_err" to "timeout", "ka_err" to "timeout") else null
        if (att != null && att.isNotEmpty()) m["att"] = att
        val text = Json.write(m)
        p.message = text
        p.sent = true
        s.checksUsed++
        enqueue(text, event = false)
    }

    private fun finishCheck(p: PendingCheck, r: CheckResult) {
        if (!p.done.compareAndSet(false, true)) return
        answers++
        checks.remove(p.id)
        p.tasks.forEach { it.cancel(false) }
        completeCheck(r, p.callback)
        updateCollecting()
        idleCheck()
    }

    private fun completeCheck(r: CheckResult, callback: (CheckResult) -> Unit) {
        deliver { callback(r) }
        deliver { listeners.forEach { it.onCheckCompleted(r) } }
        r.error?.let { emitError(it) }
    }

    private fun failResult(e: SdkError): CheckResult = CheckResult(
        action = Action.ALLOW, decided = null, verdict = null, mode = decision.mode, score = null,
        scamRisk = ScamRisk.NONE, agent = "none", reasons = emptyList(), token = null, tokenExpiresAtMs = null,
        sessionId = sessionId, failOpen = true, error = e,
    )

    private fun failAll(e: SdkError) {
        checks.values.toList().forEach { finishCheck(it, failResult(e)) }
        tokens.values.toList().forEach { finishToken(it, null) }
    }

    private fun idleCheck() {
        if (checks.isNotEmpty() || tokens.isNotEmpty()) return
        val s = session ?: return
        if (strict || !foreground) {
            cancel(closeTask)
            closeTask = later(IDLE_GRACE_MS) {
                if (checks.isEmpty() && tokens.isEmpty() && (strict || !foreground)) {
                    wantOpen = false
                    closeLink(sendBg = true)
                }
            }
        } else if (s.decided) {
            scheduleIdleClose(s)
        }
    }

    private fun scheduleIdleClose(s: Session) {
        cancel(closeTask)
        val delay = (s.decisionAt + DECISION_LINGER_MS - platform.elapsedMs()).coerceAtLeast(IDLE_GRACE_MS)
        closeTask = later(delay) {
            if (checks.isEmpty() && tokens.isEmpty()) {
                wantOpen = false
                closeLink(sendBg = true)
            }
        }
    }

    private fun enqueue(text: String, event: Boolean, fp: Boolean = false) {
        val bytes = text.length
        if (bytes > MSG_MAX) {
            Log.w("message too large, dropped")
            return
        }
        if (fp) {
            val it = queue.iterator()
            while (it.hasNext()) {
                val o = it.next()
                if (o.isFp) {
                    queuedBytes -= o.bytes
                    it.remove()
                }
            }
        }
        while (queuedBytes + bytes > QUEUE_MAX_BYTES && queue.isNotEmpty()) {
            val o = queue.pollFirst() ?: break
            queuedBytes -= o.bytes
            if (o.isEvent) session?.let { it.evDropped++ }
        }
        if (event && queue.count { it.isEvent } >= QUEUE_MAX_EVENTS) {
            val it = queue.iterator()
            while (it.hasNext()) {
                val o = it.next()
                if (o.isEvent) {
                    it.remove()
                    queuedBytes -= o.bytes
                    session?.let { s -> s.evDropped++ }
                    break
                }
            }
        }
        queue.addLast(Out(text, bytes, event, fp))
        queuedBytes += bytes
        flush()
    }

    private fun flush() {
        val l = link ?: return
        if (!linkOpen || !welcomed) return
        while (queue.isNotEmpty()) {
            val o = queue.peekFirst() ?: break
            if (!l.send(o.text)) break
            queue.pollFirst()
            queuedBytes -= o.bytes
        }
    }

    private fun connect() {
        if (!canRun() || stopProtocolUntilForeground) return
        if (link != null || retryTask != null) return
        val h = holdError
        if (h != null && platform.elapsedMs() < holdUntil) return
        if (!platform.isOnline()) {
            if (session?.decided != true && !decision.failOpen) setDecision(failOpenDecision(err(ErrorCode.OFFLINE)))
            return
        }
        if (session == null) newSession()
        welcomed = false
        linkOpen = false
        link = try {
            if (useHttp) links.http(this, session?.sid) else links.webSocket(this)
        } catch (t: Throwable) {
            Log.e("transport", t)
            null
        }
        if (link == null) scheduleRetry()
    }

    private fun closeLink(sendBg: Boolean) {
        val l = link ?: return
        if (sendBg) flush()
        link = null
        linkOpen = false
        welcomed = false
        cancel(pollTask)
        pollInFlight = false
        try {
            l.close()
        } catch (t: Throwable) {
        }
    }

    private fun scheduleRetry() {
        if (!wantOpen && checks.isEmpty() && tokens.isEmpty()) return
        if (attempts >= BACKOFF_MS.size) {
            if (session?.decided != true) setDecision(failOpenDecision(err(ErrorCode.NETWORK)))
            checks.values.toList().forEach { finishCheck(it, failResult(err(ErrorCode.NETWORK))) }
            tokens.values.toList().forEach { finishToken(it, null) }
            return
        }
        val base = BACKOFF_MS[attempts++]
        val jitter = (base * 0.2 * (Math.random() * 2 - 1)).toLong()
        retryTask = later(base + jitter) {
            retryTask = null
            connect()
        }
    }

    override fun onOpen(link: Link) = post {
        if (link !== this.link) return@post
        linkOpen = true
        if (!link.http) wsOpenedOnce = true
        val s = session ?: return@post
        s.helloAt = platform.elapsedMs()
        link.send(Json.write(hello(s.sid)))
        cancel(decisionTimeoutTask)
        if (!s.decided) {
            decisionTimeoutTask = later(DECISION_TIMEOUT_MS) {
                if (session === s && !s.decided && !decision.failOpen) setDecision(failOpenDecision(err(ErrorCode.TIMEOUT)))
            }
        }
    }

    override fun onFailure(link: Link, opened: Boolean, status: Int) = post {
        if (link !== this.link) return@post
        this.link = null
        linkOpen = false
        welcomed = false
        cancel(pollTask)
        pollInFlight = false
        if (!link.http && !opened && !wsOpenedOnce) {
            useHttp = true
            connect()
            return@post
        }
        scheduleRetry()
    }

    override fun onClosed(link: Link) = post {
        if (link !== this.link) return@post
        this.link = null
        linkOpen = false
        welcomed = false
        cancel(pollTask)
        pollInFlight = false
        if (wantOpen || checks.isNotEmpty() || tokens.isNotEmpty()) scheduleRetry()
    }

    override fun onBatch(link: Link, poll: Boolean) = post {
        if (link !== this.link) return@post
        if (poll) {
            pollInFlight = false
            if (answers == pollAnswers) {
                cancel(pollTask)
                pollTask = later(POLL_GAP_MS) {
                    pollTask = null
                    maybePoll()
                }
                return@post
            }
        }
        maybePoll()
    }

    override fun onMessage(link: Link, msg: Map<String, Any?>) = post {
        if (link !== this.link) return@post
        when (msg.str("t")) {
            "welcome" -> onWelcome(msg)
            "cfg" -> onCfg(msg, link)
            "decision" -> onDecision(msg)
            "verdict" -> onVerdict(msg)
            "link" -> tokens[msg.str("id")]?.let { p -> finishToken(p, msg.str("token")) }
            "inline" -> onInline(msg)
            "err" -> onErr(msg)
            "ping" -> Unit
            else -> Log.d { "ignored message" }
        }
    }

    private fun onWelcome(m: Map<String, Any?>) {
        val sid = m.str("sid") ?: return
        val nonce = m.str("nonce") ?: return
        val s = session ?: return
        attempts = 0
        val isNew = s.sid != sid
        if (isNew && s.sid != null) {
            s.fpSeq = 0
            s.checksUsed = 0
            s.evSent = 0
            s.decided = false
            s.lastSignature = null
            s.probedNetwork = null
        }
        s.sid = sid
        s.nonce = nonce
        sessionId = sid
        welcomed = true
        if (isNew && sid != lastSid) {
            lastSid = sid
            deliver { listeners.forEach { it.onSessionStarted(sid) } }
        }
        checks.values.forEach { c ->
            val t = c.message
            if (c.sent && !c.done.get() && t != null && queue.none { it.text === t }) {
                queue.addFirst(Out(t, t.length, false, false))
                queuedBytes += t.length
            }
        }
        if (s.facts != null) sendFp(force = isNew || s.fpSeq == 0) else if (!s.factsPending) startFacts(first = true, integrity = true)
        flush()
        checks.values.forEach { startAttest(it) }
        checks.values.forEach { maybeSendCheck(it) }
        runProbes()
        ensureInline()
    }

    private fun maybePoll() {
        val l = link ?: return
        if (!l.http || !linkOpen || !welcomed || pollInFlight || pollTask != null) return
        val s = session ?: return
        val now = platform.elapsedMs()
        val ids = ArrayList<String>()
        var left = Long.MAX_VALUE
        for (c in checks.values) {
            if (ids.size >= MAX_POLL_IDS) break
            val t = c.startedAt + c.timeoutMs - now
            if (c.sent && !c.done.get() && t > 0) {
                ids.add(c.id)
                if (t < left) left = t
            }
        }
        for (p in tokens.values) {
            if (ids.size >= MAX_POLL_IDS) break
            val t = p.deadline - now
            if (p.sent && !p.done.get() && t > 0) {
                ids.add(p.id)
                if (t < left) left = t
            }
        }
        val decisionLeft = s.helloAt + DECISION_TIMEOUT_MS - now
        if (!s.decided && decisionLeft > 0 && decisionLeft < left) left = decisionLeft
        if (left == Long.MAX_VALUE) return
        val m = Json.obj("t" to "poll")
        if (ids.isNotEmpty()) m["ids"] = ids
        m["w"] = left.coerceAtMost(POLL_WAIT_MS)
        m["ct"] = platform.nowMs()
        if (l.poll(Json.write(m))) {
            pollInFlight = true
            pollAnswers = answers
        }
    }

    private fun runProbes() {
        val s = session ?: return
        if (mods()["net_probe"] != true) return
        val sid = s.sid ?: return
        val nonce = s.nonce?.let { Crypto.b64decode(it) } ?: return
        val key = networkKey ?: "default"
        if (s.probedNetwork == key) return
        s.probedNetwork = key
        val c = cfg
        platform.netProbes(sid, nonce, c) { r ->
            post {
                if (session !== s) return@post
                if ("udp" !in c.off) r.udp.forEach { enqueue(Json.write(it), event = false) }
                r.dns?.let { s.netProbe["dns"] = it }
                if (r.v4 != null || c.dualV4 != null) s.netProbe["v4"] = r.v4
                if (r.v6 != null || c.dualV6 != null) s.netProbe["v6"] = r.v6
                if (welcomed) sendFp(force = false)
            }
        }
    }

    private fun onCfg(m: Map<String, Any?>, l: Link) {
        val c = RemoteConfig.parse(m, platform.nowMs(), l.pin == "ok") ?: return
        cfg = c
        store.put(CFG_FILE, c.toJson())
        if (c.kill) {
            killed = true
            failAll(err(ErrorCode.DISABLED))
            setDecision(failOpenDecision(err(ErrorCode.DISABLED)))
            wantOpen = false
            closeLink(sendBg = false)
        } else if (killed) {
            killed = false
        }
        updateCollecting()
    }

    private fun onDecision(m: Map<String, Any?>) {
        val s = session ?: return
        if (s.decided) {
            if (closeTask == null) {
                if (strict) idleCheck() else if (checks.isEmpty() && tokens.isEmpty()) scheduleIdleClose(s)
            }
            return
        }
        answers++
        val a = parseAction(m.str("a"))
        val da = m.str("da")?.let { parseAction(it) }
        val serverMode = when (m.str("m")) {
            "enforce" -> Mode.ENFORCE
            "monitor" -> Mode.MONITOR
            else -> if (a == Action.BLOCK) Mode.ENFORCE else configuredMode()
        }
        val mode = if (options.monitorOnly) Mode.MONITOR else serverMode
        val v = parseVerdict(m.str("v"))
        val block = a == Action.BLOCK && mode == Mode.ENFORCE
        val d = Decision(
            state = if (block) DecisionState.BLOCK else DecisionState.ALLOW,
            enforced = block,
            decided = da ?: a,
            mode = mode,
            verdict = v,
            failOpen = false,
            error = null,
        )
        s.decided = true
        s.decisionAt = platform.elapsedMs()
        cancel(decisionTimeoutTask, pollTask)
        setDecision(d)
        if (block) {
            deliver { listeners.forEach { it.onBlocked(d) } }
            if (options.blockScreen) {
                platform.showBlockScreen(options.blockScreenText?.title, options.blockScreenText?.message, sessionId)
            }
        }
        if (strict) idleCheck() else if (checks.isEmpty() && tokens.isEmpty()) scheduleIdleClose(s)
    }

    private fun onVerdict(m: Map<String, Any?>) {
        val p = checks[m.str("id")] ?: return
        val a = parseAction(m.str("a"))
        val serverMode = if (m.str("m") == "enforce") Mode.ENFORCE else Mode.MONITOR
        val mode = if (options.monitorOnly) Mode.MONITOR else serverMode
        val score = m.long("s")?.toInt()?.takeIf { it in 0..100 }
        val r = CheckResult(
            action = if (a == Action.BLOCK && mode == Mode.ENFORCE) Action.BLOCK else Action.ALLOW,
            decided = m.str("da")?.let { parseAction(it) } ?: a,
            verdict = parseVerdict(m.str("v")),
            mode = mode,
            score = score,
            scamRisk = when (m.str("sr")) {
                "elevated" -> ScamRisk.ELEVATED
                "high" -> ScamRisk.HIGH
                else -> ScamRisk.NONE
            },
            agent = m.str("ag")?.takeIf { AGENT.matches(it) } ?: "none",
            reasons = m.list("r")?.mapNotNull { it as? String }?.take(5) ?: emptyList(),
            token = m.str("token"),
            tokenExpiresAtMs = m.long("exp")?.let { it * 1000 },
            sessionId = sessionId,
            failOpen = false,
            error = null,
        )
        finishCheck(p, r)
    }

    private fun onInline(m: Map<String, Any?>) {
        val p = tokens[m.str("id")] ?: return
        val token = m.str("token")
        val exp = m.long("exp")
        if (token != null && exp != null) {
            inlineToken = token
            inlineExpS = exp
            val life = exp * 1000 - platform.nowMs()
            if (life > 0) scheduleInline((life * 0.8).toLong())
        }
        finishToken(p, token)
    }

    private fun onErr(m: Map<String, Any?>) {
        val code = m.str("code")
        val id = m.str("id")
        val retryMs = m.long("retry_ms")
        if (id != null) {
            val c = checks[id]
            if (c != null) {
                if (code == "not_ready" && !c.retried && c.message != null) {
                    c.retried = true
                    val text = c.message!!
                    later(NOT_READY_RETRY_MS) { if (!c.done.get()) enqueue(text, event = false) }
                    return
                }
                finishCheck(c, failResult(requestError(code)))
                return
            }
            tokens[id]?.let { finishToken(it, null) }
            return
        }
        val e = sessionError(code)
        failAll(e)
        setDecision(failOpenDecision(e))
        wantOpen = false
        closeLink(sendBg = false)
        when (code) {
            "bad_website" -> badKey = true
            "disabled" -> disabledByServer = true
            "rate_limited", "unavailable" -> {
                val wait = (retryMs ?: DEFAULT_HOLD_MS).coerceIn(1000, 3_600_000)
                holdUntil = platform.elapsedMs() + wait
                holdError = e
                if (foreground && !strict) {
                    later(wait) {
                        holdError = null
                        if (foreground && canRun()) {
                            newSession()
                            wantOpen = true
                            connect()
                        }
                    }
                }
            }
            else -> stopProtocolUntilForeground = true
        }
        updateCollecting()
    }

    private fun requestError(code: String?): SdkError = when (code) {
        "check_limit" -> err(ErrorCode.CHECK_LIMIT)
        "rate_limited" -> err(ErrorCode.RATE_LIMITED)
        "disabled" -> err(ErrorCode.DISABLED)
        "too_large", "bad_message" -> err(ErrorCode.PROTOCOL)
        else -> err(ErrorCode.UNAVAILABLE)
    }

    private fun sessionError(code: String?): SdkError = when (code) {
        "bad_website" -> err(ErrorCode.BAD_KEY)
        "rate_limited" -> err(ErrorCode.RATE_LIMITED)
        "unavailable" -> err(ErrorCode.UNAVAILABLE)
        "disabled" -> err(ErrorCode.DISABLED)
        else -> err(ErrorCode.PROTOCOL)
    }

    private fun hello(sid: String?): Map<String, Any?> {
        val info = platform.appInfo()
        val app = Json.obj("platform" to "android", "id" to info.id, "ver" to info.ver)
        info.build?.let { app["build"] = it }
        app["sdk"] = SDK_VERSION
        wrapper?.let { app["wrap"] = Json.obj("n" to it.first, "v" to it.second) }
        info.cert?.let { app["cert"] = it }
        info.installer?.let { app["installer"] = it }
        app["dbg"] = info.debuggable
        if (mods()["integrity"] == true) platform.integrityVersion()?.let { app["integrity"] = it }
        val now = platform.nowMs()
        val m = Json.obj("t" to "hello", "v" to 1, "pv" to 0, "sk" to appKey)
        if (sid != null) m["sid"] = sid
        m["ct"] = now
        m["tzo"] = java.util.TimeZone.getDefault().getOffset(now) / 60000
        m["mode"] = if (strict) "strict" else "full"
        if (child) m["child"] = true
        m["cfgv"] = if (cfg.ver > 0 && !cfg.expired(now)) cfg.ver else 0
        m["app"] = app
        return m
    }

    private fun setDecision(d: Decision) {
        if (d == decision) return
        decision = d
        deliver { listeners.forEach { it.onDecision(d) } }
        if (d.failOpen) d.error?.let { emitError(it) }
    }

    private fun failOpenDecision(e: SdkError): Decision =
        Decision(DecisionState.ALLOW, false, null, decision.mode, null, true, e)

    fun emitError(code: ErrorCode, message: String) = emitError(err(code, message))

    private fun emitError(e: SdkError) {
        val now = platform.elapsedMs()
        synchronized(errorTimes) {
            val last = errorTimes[e.code]
            if (last != null && now - last < 60_000) return
            errorTimes[e.code] = now
        }
        Log.w("error " + e.code.name.lowercase())
        deliver { listeners.forEach { it.onError(e) } }
    }

    fun inlineHeaders(): Pair<String, Long>? {
        val t = inlineToken ?: return null
        if (!canRun()) return null
        if (inlineExpS * 1000 <= platform.nowMs()) return null
        return t to inlineExpS
    }

    fun showBlockScreen() {
        platform.showBlockScreen(options.blockScreenText?.title, options.blockScreenText?.message, sessionId)
    }

    private fun cancel(vararg f: Future<*>?) {
        f.forEach { it?.cancel(false) }
        if (f.contains(retryTask)) retryTask = null
        if (f.contains(closeTask)) closeTask = null
        if (f.contains(inlineTask)) inlineTask = null
        if (f.contains(pollTask)) pollTask = null
        if (f.contains(decisionTimeoutTask)) decisionTimeoutTask = null
    }

    companion object {
        const val SDK_VERSION = "0.9.0"
        const val CFG_FILE = "cfg.json"
        const val DEFAULT_SET = "a1"
        const val FP_APP_MAX = 16384
        const val MSG_MAX = 65536
        const val QUEUE_MAX_BYTES = 65536
        const val QUEUE_MAX_EVENTS = 50
        const val MOTION_MS = 1000L
        const val WAIT_CAP_MS = 1500L
        const val MIN_WINDOW_MS = 200L
        const val MOTION_SLACK_MS = 150L
        const val MIN_ATTEST_MS = 150L
        const val SEND_MARGIN_MS = 800L
        const val DECISION_LINGER_MS = 30_000L
        const val DECISION_TIMEOUT_MS = 15_000L
        const val IDLE_GRACE_MS = 1_000L
        const val NOT_READY_RETRY_MS = 250L
        const val DEFAULT_HOLD_MS = 30_000L
        const val POLL_WAIT_MS = 2_000L
        const val POLL_GAP_MS = 250L
        const val MAX_POLL_IDS = 8
        const val INLINE_MIN_LEFT_MS = 60_000L
        val BACKOFF_MS = longArrayOf(1000, 2000, 4000, 8000, 16000, 30000)
        val AGENT = Regex("^(none|undeclared|declared:[a-z0-9][a-z0-9.-]{0,62})$")
        val SCAM_EVENTS = setOf(
            "call_start", "call_end", "rec_start", "rec_end", "mirror_start", "mirror_end",
            "ext_display_on", "ext_display_off", "shot", "a11y_on", "a11y_off", "overlay", "auto_input",
        )
        val SENSITIVE_ACTIONS = setOf("payment", "transfer", "payee_add", "withdrawal", "password_reset")
        val TRUNC_ORDER = listOf("input.bhv", "hw.sensors", "hw.screen", "hw.abi", "locale.langs", "env", "dev", "scam.a11y")

        fun err(code: ErrorCode, message: String? = null): SdkError = SdkError(
            code,
            message ?: when (code) {
                ErrorCode.NOT_STARTED -> "Called before start() or after stop()."
                ErrorCode.INVALID_ARGUMENT -> "Invalid argument."
                ErrorCode.CONSENT_REQUIRED -> "Consent required and not given."
                ErrorCode.DISABLED -> "Disabled by configuration."
                ErrorCode.BAD_KEY -> "The server refused the app key or app id."
                ErrorCode.OFFLINE -> "No network."
                ErrorCode.TIMEOUT -> "No answer in time."
                ErrorCode.NETWORK -> "Socket and HTTP both failed."
                ErrorCode.RATE_LIMITED -> "Rate limited by the server."
                ErrorCode.CHECK_LIMIT -> "Too many checks in this session."
                ErrorCode.UNAVAILABLE -> "Server could not answer."
                ErrorCode.PROTOCOL -> "Protocol error."
                ErrorCode.UNSUPPORTED_PLATFORM -> "Unsupported platform."
                ErrorCode.INTERNAL -> "Internal error."
            },
            code in RETRYABLE,
        )

        private val RETRYABLE = setOf(ErrorCode.OFFLINE, ErrorCode.TIMEOUT, ErrorCode.NETWORK, ErrorCode.RATE_LIMITED, ErrorCode.UNAVAILABLE)

        fun parseAction(s: String?): Action = if (s == "block") Action.BLOCK else Action.ALLOW

        fun parseVerdict(s: String?): Verdict? = when (s) {
            "allow" -> Verdict.ALLOW
            "challenge" -> Verdict.CHALLENGE
            "block" -> Verdict.BLOCK
            else -> null
        }
    }
}
