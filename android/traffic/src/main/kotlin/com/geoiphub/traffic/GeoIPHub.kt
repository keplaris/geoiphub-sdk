package com.geoiphub.traffic

import android.app.Activity
import android.content.Context
import android.content.pm.ApplicationInfo
import android.location.Location
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.Window
import com.geoiphub.traffic.internal.AndroidPlatform
import com.geoiphub.traffic.internal.Crypto
import com.geoiphub.traffic.internal.Log
import com.geoiphub.traffic.internal.block.BlockActivity
import com.geoiphub.traffic.internal.guard
import com.geoiphub.traffic.internal.inline.Inline
import com.geoiphub.traffic.internal.session.Engine
import com.geoiphub.traffic.internal.session.LocationFix
import com.geoiphub.traffic.internal.store.FileStore
import com.geoiphub.traffic.internal.transport.OkLinkFactory
import com.geoiphub.traffic.internal.transport.PinCheck
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.coroutines.Continuation
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

public object GeoIPHub {
    public const val VERSION: String = "0.9.0"
    public const val PROTOCOL_VERSION: String = "1.0"

    private const val DEFAULT_ENDPOINT = "wss://s.geoiphub.com"
    private val KEY = Regex("^ak_(test_)?[A-Za-z0-9_-]{24}$")
    private val ACTION = Regex("^[a-z0-9][a-z0-9_]{0,31}$")
    private val NONCE = Regex("^[A-Za-z0-9._~:+/=-]{1,64}$")

    private val lock = Any()
    private val listeners = CopyOnWriteArrayList<GeoIPHubListener>()
    private val mainExecutor = Executor { r -> Handler(Looper.getMainLooper()).post(r) }

    @Volatile
    private var engine: Engine? = null

    @Volatile
    private var platform: AndroidPlatform? = null

    @Volatile
    private var currentKey: String? = null

    @Volatile
    private var currentOptions: GeoIPHubOptions = GeoIPHubOptions()

    @Volatile
    private var dormant: SdkError? = null

    @Volatile
    private var appContext: Context? = null

    @Volatile
    internal var wrapper: Pair<String, String>? = null

    private val callbacks: Executor get() = currentOptions.callbackExecutor ?: mainExecutor

    @JvmStatic
    @JvmOverloads
    public fun start(context: Context, appKey: String, options: GeoIPHubOptions = GeoIPHubOptions()) {
        try {
            synchronized(lock) {
                Log.level = options.logLevel
                if (engine != null && currentKey == appKey) return
                if (engine != null || dormant != null) stopLocked()
                currentOptions = options
                appContext = context.applicationContext ?: context
                if (!KEY.matches(appKey)) {
                    dormant = Engine.err(ErrorCode.INVALID_ARGUMENT, "App key has the wrong shape.")
                    currentKey = appKey
                    Log.e("invalid app key shape")
                    emitDormant()
                    return
                }
                dormant = null
                currentKey = appKey
                val ctx = appContext!!
                val state = ScheduledThreadPoolExecutor(1) { r -> Thread(r, "geoiphub-state").also { it.isDaemon = true } }
                state.removeOnCancelPolicy = true
                val bg = ThreadPoolExecutor(2, 2, 15, TimeUnit.SECONDS, LinkedBlockingQueue()) { r ->
                    Thread({
                        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                        r.run()
                    }, "geoiphub-collect").also { it.isDaemon = true }
                }
                bg.allowCoreThreadTimeOut(true)
                val debuggable = (ctx.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
                val endpoint = endpointFor(options.endpoint, appKey, debuggable)
                val client = lazy {
                    OkHttpClient.Builder()
                        .connectTimeout(10, TimeUnit.SECONDS)
                        .readTimeout(30, TimeUnit.SECONDS)
                        .writeTimeout(10, TimeUnit.SECONDS)
                        .build()
                }
                var holder: Engine? = null
                val pins = PinCheck(PinCheck.BUILT_IN) { holder?.extraPins() ?: emptyList() }
                val links = OkLinkFactory(client, endpoint, appKey, pins, { System.currentTimeMillis() }, state)
                val store = FileStore(File(noBackupDir(ctx), "geoiphub"))
                val p = AndroidPlatform(
                    ctx, appKey, store, client, bg, state, options.playCloudProjectNumber,
                    wantProofKey = options.inline != null && !options.childDirected,
                )
                val e = Engine(appKey, options, p, links, store, state, callbacks, wrapper, listeners)
                holder = e
                p.engine = e
                engine = e
                platform = p
                e.start()
                p.attach()
            }
        } catch (t: Throwable) {
            Log.e("start failed", t)
        }
    }

    private fun noBackupDir(ctx: Context): File = guard(ctx.filesDir) { ctx.noBackupFilesDir }

    private fun endpointFor(override: String?, key: String, debuggable: Boolean): String {
        if (override == null) return DEFAULT_ENDPOINT
        if (!debuggable && !key.startsWith("ak_test_")) {
            Log.w("endpoint override ignored on a release build with a live key")
            return DEFAULT_ENDPOINT
        }
        val u = override.trim().trimEnd('/')
        return when {
            u.startsWith("wss://") -> u
            u.startsWith("https://") -> "wss://" + u.removePrefix("https://")
            debuggable && u.startsWith("ws://") -> u
            debuggable && u.startsWith("http://") -> "ws://" + u.removePrefix("http://")
            else -> DEFAULT_ENDPOINT
        }
    }

    @JvmStatic
    public fun stop() {
        try {
            synchronized(lock) { stopLocked() }
        } catch (t: Throwable) {
            Log.e("stop failed", t)
        }
    }

    private fun stopLocked() {
        engine?.stop()
        platform?.detach()
        platform?.engine = null
        engine = null
        platform = null
        dormant = null
        currentKey = null
    }

    @JvmStatic
    public val decision: Decision
        get() = engine?.decision ?: Decision(
            DecisionState.ALLOW, false, null, Mode.MONITOR, null, true,
            dormant ?: Engine.err(ErrorCode.NOT_STARTED),
        )

    @JvmStatic
    public val sessionId: String?
        get() = engine?.sessionId

    @JvmStatic
    @JvmOverloads
    public fun check(action: String, nonce: String? = null, timeoutMs: Long = 0, callback: CheckCallback) {
        try {
            val cb: (CheckResult) -> Unit = { r -> guard(Unit) { callback.onResult(r) } }
            val bad = validate(action, nonce)
            val e = engine
            when {
                dormant != null -> failNow(dormant!!, cb)
                bad != null -> failNow(bad, cb)
                e == null -> failNow(Engine.err(ErrorCode.NOT_STARTED), cb)
                else -> e.check(action, nonce, timeoutMs, cb)
            }
        } catch (t: Throwable) {
            failNow(Engine.err(ErrorCode.INTERNAL), { r -> guard(Unit) { callback.onResult(r) } })
        }
    }

    public suspend fun check(action: String, nonce: String? = null, timeoutMs: Long = 0): CheckResult {
        val ctx = coroutineContext
        return suspendCoroutine { cont ->
            val resumed = java.util.concurrent.atomic.AtomicBoolean(false)
            val resumeOnce: (CheckResult) -> Unit = { r -> if (resumed.compareAndSet(false, true)) cont.resume(r) }
            onCancel(ctx) {
                resumeOnce(failResult(Engine.err(ErrorCode.TIMEOUT, "Cancelled.")))
            }
            checkInternal(action, nonce, timeoutMs) { r -> resumeOnce(r) }
        }
    }

    private fun checkInternal(action: String, nonce: String?, timeoutMs: Long, cb: (CheckResult) -> Unit) {
        try {
            val bad = validate(action, nonce)
            val e = engine
            when {
                dormant != null -> cb(failResult(dormant!!))
                bad != null -> cb(failResult(bad))
                e == null -> cb(failResult(Engine.err(ErrorCode.NOT_STARTED)))
                else -> e.check(action, nonce, timeoutMs, cb)
            }
        } catch (t: Throwable) {
            cb(failResult(Engine.err(ErrorCode.INTERNAL)))
        }
    }

    private fun onCancel(ctx: kotlin.coroutines.CoroutineContext, f: () -> Unit) {
        val handler: (Throwable?) -> Unit = { cause -> if (cause != null) f() }
        ctx.fold(Unit) { _, el ->
            guard(Unit) {
                el.javaClass.getMethod("invokeOnCompletion", Function1::class.java).invoke(el, handler)
            }
        }
    }

    private fun validate(action: String, nonce: String?): SdkError? {
        if (!ACTION.matches(action)) return Engine.err(ErrorCode.INVALID_ARGUMENT, "Action must match ^[a-z0-9][a-z0-9_]{0,31}$.")
        if (nonce != null && !NONCE.matches(nonce)) return Engine.err(ErrorCode.INVALID_ARGUMENT, "Nonce must be 1 to 64 URL-safe characters.")
        return null
    }

    private fun failResult(e: SdkError): CheckResult = CheckResult(
        Action.ALLOW, null, null, decision.mode, null, ScamRisk.NONE, "none", emptyList(), null, null,
        sessionId, true, e,
    )

    private fun failNow(e: SdkError, cb: (CheckResult) -> Unit) {
        val r = failResult(e)
        guard(Unit) {
            callbacks.execute {
                cb(r)
                listeners.forEach { l -> guard(Unit) { l.onCheckCompleted(r) } }
                listeners.forEach { l -> guard(Unit) { l.onError(e) } }
            }
        }
    }

    @JvmStatic
    public fun identify(accountId: String?) {
        guard(Unit) { engine?.identify(accountId) }
    }

    @JvmStatic
    public fun accountHash(appKey: String, accountId: String): String = Crypto.accountHash(appKey, accountId)

    @JvmStatic
    public fun setConsent(granted: Boolean) {
        guard(Unit) { engine?.setConsent(granted) }
    }

    @JvmStatic
    public fun setModuleEnabled(module: Module, enabled: Boolean) {
        guard(Unit) { engine?.setModuleEnabled(module, enabled) }
    }

    @JvmStatic
    public fun setLocation(location: Location?) {
        guard(Unit) {
            val fix = location?.let {
                val age = if (Build.VERSION.SDK_INT >= 17 && it.elapsedRealtimeNanos > 0) {
                    ((SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos) / 1_000_000_000L).coerceAtLeast(0)
                } else {
                    null
                }
                val mock = guard(null) {
                    if (Build.VERSION.SDK_INT >= 31) it.isMock else @Suppress("DEPRECATION") it.isFromMockProvider
                }
                LocationFix(it.latitude, it.longitude, if (it.hasAccuracy()) it.accuracy else null, age, mock)
            }
            engine?.setLocation(fix)
        }
    }

    @JvmStatic
    public fun headers(url: String, method: String): Map<String, String> = guard(emptyMap()) {
        val e = engine ?: return@guard emptyMap()
        val p = platform ?: return@guard emptyMap()
        val t = e.inlineHeaders() ?: return@guard emptyMap()
        Inline.headers(url, method, currentOptions.inline?.hosts, t.first, p.proofKey(), System.currentTimeMillis() / 1000)
    }

    @JvmStatic
    public fun interceptor(): Interceptor = Inline.GeoIPHubInterceptor { u, m -> headers(u, m) }

    @JvmStatic
    public fun linkToken(callback: LinkCallback) {
        try {
            val e = engine
            if (e == null) {
                guard(Unit) { callbacks.execute { guard(Unit) { callback.onResult(null) } } }
                return
            }
            e.linkToken { t -> guard(Unit) { callback.onResult(t) } }
        } catch (t: Throwable) {
            guard(Unit) { callbacks.execute { guard(Unit) { callback.onResult(null) } } }
        }
    }

    public suspend fun linkToken(): String? = suspendCoroutine { cont: Continuation<String?> ->
        val done = java.util.concurrent.atomic.AtomicBoolean(false)
        val e = engine
        if (e == null) {
            cont.resume(null)
        } else {
            try {
                e.linkToken { t -> if (done.compareAndSet(false, true)) cont.resume(t) }
            } catch (t: Throwable) {
                if (done.compareAndSet(false, true)) cont.resume(null)
            }
        }
    }

    @JvmStatic
    public fun protect(activity: Activity) {
        guard(Unit) { activity.window?.let { protect(it) } }
    }

    @JvmStatic
    public fun protect(window: Window) {
        guard(Unit) {
            val p = platform ?: return@guard
            if (Looper.myLooper() == Looper.getMainLooper()) p.protectWindow(window)
            else Handler(Looper.getMainLooper()).post { guard(Unit) { p.protectWindow(window) } }
        }
    }

    @JvmStatic
    public fun markSensitive(view: View) {
        guard(Unit) { platform?.markSensitive(view) }
    }

    @JvmStatic
    @JvmOverloads
    public fun showBlockScreen(activity: Activity? = null) {
        guard(Unit) {
            val o = currentOptions
            val from: Context = activity ?: platform?.currentActivity() ?: appContext ?: return@guard
            val ref = engine?.sessionId
            Handler(Looper.getMainLooper()).post {
                guard(Unit) { BlockActivity.show(from, o.blockScreenText?.title, o.blockScreenText?.message, ref) }
            }
        }
    }

    @JvmStatic
    public fun addListener(listener: GeoIPHubListener): Subscription {
        listeners.add(listener)
        val d = decision
        guard(Unit) { callbacks.execute { guard(Unit) { listener.onDecision(d) } } }
        return Subscription { listeners.remove(listener) }
    }

    private fun emitDormant() {
        val d = decision
        guard(Unit) {
            callbacks.execute {
                listeners.forEach { l -> guard(Unit) { l.onDecision(d) } }
                dormant?.let { e -> listeners.forEach { l -> guard(Unit) { l.onError(e) } } }
            }
        }
    }
}
