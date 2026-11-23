package com.geoiphub.traffic.internal

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.geoiphub.traffic.internal.attest.Attestor
import com.geoiphub.traffic.internal.block.BlockActivity
import com.geoiphub.traffic.internal.collect.device.DeviceFacts
import com.geoiphub.traffic.internal.collect.input.InputTracker
import com.geoiphub.traffic.internal.collect.motion.MotionSampler
import com.geoiphub.traffic.internal.collect.network.NetworkFacts
import com.geoiphub.traffic.internal.collect.scam.ScamMonitor
import com.geoiphub.traffic.internal.config.RemoteConfig
import com.geoiphub.traffic.internal.inline.KeystoreProofKey
import com.geoiphub.traffic.internal.integrity.IntegrityBridge
import com.geoiphub.traffic.internal.netprobe.NetProbes
import com.geoiphub.traffic.internal.session.AppInfo
import com.geoiphub.traffic.internal.session.Engine
import com.geoiphub.traffic.internal.session.FactsRequest
import com.geoiphub.traffic.internal.session.NetProbeResult
import com.geoiphub.traffic.internal.session.Platform
import com.geoiphub.traffic.internal.session.ProofKey
import com.geoiphub.traffic.internal.store.Store
import okhttp3.OkHttpClient
import java.lang.ref.WeakReference
import java.util.concurrent.Executor
import java.util.concurrent.ScheduledExecutorService

internal class AndroidPlatform(
    context: Context,
    private val appKey: String,
    private val store: Store,
    client: Lazy<OkHttpClient>,
    override val background: Executor,
    private val scheduler: ScheduledExecutorService,
    projectNumber: Long?,
    private val wantProofKey: Boolean,
) : Platform, Application.ActivityLifecycleCallbacks {

    private val app: Context = context.applicationContext ?: context
    private val main = Handler(Looper.getMainLooper())
    private val device = DeviceFacts(app, appKey, store, ::nowMs)
    private val network = NetworkFacts(app, appKey, store)
    private val input = InputTracker { k, d -> engine?.onEvent(k, d) }
    private val scam = ScamMonitor(app, store, background) { k, d -> engine?.onEvent(k, d) }
    private val motion = MotionSampler(app)
    private val probes = NetProbes(client, ::elapsedMs)
    private val attestor = Attestor(app, projectNumber, background, scheduler)
    private val integrity = IntegrityBridge(Engine.SDK_VERSION)
    private val info: AppInfo by lazy { device.appInfo() }

    @Volatile
    private var proof: ProofKey? = null

    @Volatile
    var engine: Engine? = null

    private var started = 0
    private var resumed: WeakReference<Activity>? = null
    private var pendingBackground: Runnable? = null
    private var registered = false

    @Volatile
    private var collecting = false

    fun attach() {
        val register = Runnable {
            guard(Unit) {
                val a = app as? Application
                if (a != null && !registered) {
                    a.registerActivityLifecycleCallbacks(this)
                    registered = true
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) register.run() else main.post(register)
        background.execute {
            guard(Unit) { info }
            guard(Unit) { device.ensureInstallId() }
            if (wantProofKey) proof = guard(null) { KeystoreProofKey.loadOrCreate() }
            val fg = guard(false) {
                val st = ActivityManager.RunningAppProcessInfo()
                ActivityManager.getMyMemoryState(st)
                st.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
            }
            if (fg) main.post { if (started == 0) engine?.onForeground() }
            network.watch { key, events ->
                engine?.onNetworkChanged(key)
                events.forEach { (k, d) -> engine?.onEvent(k, d) }
            }
            engine?.onNetworkChanged(network.networkKey())
        }
    }

    fun detach() {
        main.post {
            guard(Unit) {
                if (registered) (app as? Application)?.unregisterActivityLifecycleCallbacks(this)
                registered = false
            }
            BlockActivity.hide()
        }
        guard(Unit) { network.unwatch() }
        scam.setActive(false)
        input.active = false
    }

    override fun nowMs(): Long = System.currentTimeMillis()

    override fun elapsedMs(): Long = SystemClock.elapsedRealtime()

    override fun isOnline(): Boolean = network.online()

    override fun appInfo(): AppInfo = info

    override fun integrityVersion(): String? = integrity.version

    override fun buildFacts(req: FactsRequest): MutableMap<String, Any?> {
        val m = Json.obj()
        m["hw"] = device.hw(req.child)
        if (!req.child) m["ids"] = device.ids()
        m["locale"] = device.locale()
        m["clock"] = device.clock()
        m["net"] = network.net()
        val sim = network.sim()?.takeIf { it.isNotEmpty() }
        sim?.let { m["sim"] = it }
        network.netOp()?.let { m["net_op"] = it }
        if (!req.child) network.simChanged(sim)?.let { m["sim_changed"] = it }
        m["dev"] = device.dev()
        m["env"] = device.env(emptyList())
        val scamOn = req.mods["scam"] == true
        val a11y = req.mods["a11y"] == true
        val ra = req.mods["ra_q"] == true
        if (scamOn || a11y || ra) {
            scam.a11yEnabled = a11y
            val s = scam.facts(a11y, ra)
            m["scam"] = if (scamOn) s else s.filterKeys { it == "a11y" || it == "ra_app" }
        }
        if (req.mods["input"] == true) m["input"] = input.snapshot()
        m["attest_local"] = device.attestLocal()
        return m
    }

    override fun runIntegrity(set: String, params: Map<String, Any?>): Map<String, Any?>? = integrity.run(app, set, params)

    override fun sampleMotion(windowMs: Long, done: (Map<String, Any?>?) -> Unit) {
        guard(Unit) { motion.sample(windowMs, done) }
    }

    override fun prepareAttestation() = attestor.prepare()

    override fun attest(binding: ByteArray, budgetMs: Long, done: (Map<String, Any?>) -> Unit) =
        attestor.attest(binding, budgetMs, done)

    override fun netProbes(sid: String, serverNonce: ByteArray, cfg: RemoteConfig, done: (NetProbeResult) -> Unit) =
        probes.run(sid, serverNonce, cfg, done)

    override fun proofKey(): ProofKey? = proof

    override fun fieldsSnapshot(): Map<String, Any?>? = input.fields()

    override fun setCollecting(active: Boolean, mods: Map<String, Boolean>) {
        collecting = active
        scam.a11yEnabled = mods["a11y"] == true
        scam.setActive(active && mods["scam"] == true)
        input.behaviour = active && mods["touch"] == true
        input.active = active && mods["input"] == true
        if (input.active) main.post { resumed?.get()?.window?.let { input.wrap(it) } }
    }

    override fun showBlockScreen(title: String?, message: String?, reference: String?) {
        main.post {
            guard(Unit) {
                val from: Context = resumed?.get() ?: app
                BlockActivity.show(from, title, message, reference)
            }
        }
    }

    override fun hideBlockScreen() {
        main.post { guard(Unit) { BlockActivity.hide() } }
    }

    fun protectWindow(w: android.view.Window) {
        com.geoiphub.traffic.internal.block.Protect.window(w)
        input.wrap(w)
    }

    fun markSensitive(v: android.view.View) = input.markSensitive(v)

    fun currentActivity(): Activity? = resumed?.get()

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}

    override fun onActivityStarted(activity: Activity) {
        pendingBackground?.let { main.removeCallbacks(it) }
        pendingBackground = null
        if (started++ == 0) engine?.onForeground()
        guard(Unit) { scam.onActivityStarted(activity) }
    }

    override fun onActivityResumed(activity: Activity) {
        resumed = WeakReference(activity)
        if (input.active) guard(Unit) { activity.window?.let { input.wrap(it) } }
    }

    override fun onActivityPaused(activity: Activity) {}

    override fun onActivityStopped(activity: Activity) {
        guard(Unit) { scam.onActivityStopped(activity) }
        if (started > 0) started--
        if (started == 0) {
            val r = Runnable {
                pendingBackground = null
                if (started == 0) {
                    input.onBackground()
                    engine?.onBackground()
                }
            }
            pendingBackground = r
            main.postDelayed(r, if (activity.isChangingConfigurations) CONFIG_CHANGE_GRACE_MS else BACKGROUND_DEBOUNCE_MS)
        }
    }

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}

    override fun onActivityDestroyed(activity: Activity) {
        if (resumed?.get() === activity) resumed = null
    }

    companion object {
        const val BACKGROUND_DEBOUNCE_MS = 700L
        const val CONFIG_CHANGE_GRACE_MS = 2000L
    }
}
