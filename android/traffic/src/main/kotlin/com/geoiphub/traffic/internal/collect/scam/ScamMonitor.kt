package com.geoiphub.traffic.internal.collect.scam

import android.accessibilityservice.AccessibilityServiceInfo
import android.annotation.TargetApi
import android.app.Activity
import android.content.Context
import android.content.pm.ApplicationInfo
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import com.geoiphub.traffic.internal.Crypto
import com.geoiphub.traffic.internal.Json
import com.geoiphub.traffic.internal.guard
import com.geoiphub.traffic.internal.store.Store
import java.util.WeakHashMap
import java.util.concurrent.Executor

internal class ScamMonitor(
    private val context: Context,
    private val store: Store,
    private val executor: Executor,
    private val emit: (String, Map<String, Any?>?) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val audio = guard(null) { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }
    private val displays = guard(null) { context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager }

    @Volatile
    private var active = false

    @Volatile
    private var callSince: Long? = null

    @Volatile
    private var recording: Boolean? = null

    @Volatile
    private var shots = 0

    @Volatile
    private var extDisplays = 0

    private var modeListener: Any? = null
    private var recordingCallback: Any? = null
    private var displayListener: DisplayManager.DisplayListener? = null
    private var a11yListener: AccessibilityManager.AccessibilityStateChangeListener? = null
    private val captureCallbacks = WeakHashMap<Activity, Any>()
    private var a11yCache: Map<String, Any?>? = null

    @Volatile
    var a11yEnabled = false

    @Synchronized
    fun setActive(on: Boolean) {
        if (on == active) return
        active = on
        if (on) attach() else detach()
    }

    private fun attach() {
        refreshCall(emitEvent = false)
        if (Build.VERSION.SDK_INT >= 31) modeListener = guard(null) { ModeListener31.add(audio, executor) { refreshCall(true) } }
        if (Build.VERSION.SDK_INT >= 35) {
            recordingCallback = guard(null) {
                Recording35.add(context, executor) { visible ->
                    val was = recording
                    recording = visible
                    if (was != null && was != visible) emit(if (visible) "rec_start" else "rec_end", null)
                }
            }
        }
        extDisplays = countDisplays()
        val dl = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = displaysChanged()
            override fun onDisplayRemoved(displayId: Int) = displaysChanged()
            override fun onDisplayChanged(displayId: Int) {}
        }
        guard(Unit) {
            displays?.registerDisplayListener(dl, main)
            displayListener = dl
        }
        if (a11yEnabled) watchA11y()
    }

    private fun detach() {
        if (Build.VERSION.SDK_INT >= 31) modeListener?.let { l -> guard(Unit) { ModeListener31.remove(audio, l) } }
        modeListener = null
        if (Build.VERSION.SDK_INT >= 35) recordingCallback?.let { c -> guard(Unit) { Recording35.remove(context, c) } }
        recordingCallback = null
        displayListener?.let { l -> guard(Unit) { displays?.unregisterDisplayListener(l) } }
        displayListener = null
        a11yListener?.let { l -> guard(Unit) { a11yManager()?.removeAccessibilityStateChangeListener(l) } }
        a11yListener = null
        synchronized(captureCallbacks) {
            if (Build.VERSION.SDK_INT >= 34) captureCallbacks.forEach { (a, cb) -> guard(Unit) { Capture34.remove(a, cb) } }
            captureCallbacks.clear()
        }
    }

    private fun watchA11y() {
        val am = a11yManager() ?: return
        val l = AccessibilityManager.AccessibilityStateChangeListener { enabled ->
            a11yCache = null
            emit(if (enabled) "a11y_on" else "a11y_off", null)
        }
        guard(Unit) {
            am.addAccessibilityStateChangeListener(l)
            a11yListener = l
        }
    }

    fun onActivityStarted(a: Activity) {
        if (!active || Build.VERSION.SDK_INT < 34) return
        synchronized(captureCallbacks) {
            if (captureCallbacks.containsKey(a)) return
            guard(null) {
                Capture34.add(a, executor) {
                    shots++
                    emit("shot", null)
                }
            }?.let { captureCallbacks[a] = it }
        }
    }

    fun onActivityStopped(a: Activity) {
        if (Build.VERSION.SDK_INT < 34) return
        synchronized(captureCallbacks) {
            captureCallbacks.remove(a)?.let { cb -> guard(Unit) { Capture34.remove(a, cb) } }
        }
    }

    private fun displaysChanged() {
        val n = countDisplays()
        val was = extDisplays
        extDisplays = n
        if (was == 0 && n > 0) emit("ext_display_on", Json.obj("n" to n)) else if (was > 0 && n == 0) emit("ext_display_off", null)
    }

    private fun countDisplays(): Int = guard(0) {
        val d = displays ?: return@guard 0
        d.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).count { it.displayId != Display.DEFAULT_DISPLAY }.coerceAtMost(16)
    }

    private fun inCall(): Boolean? = guard(null) {
        val m = audio?.mode ?: return@guard null
        m == AudioManager.MODE_IN_CALL || m == AudioManager.MODE_IN_COMMUNICATION || m == MODE_CALL_SCREENING ||
            m == MODE_CALL_REDIRECT || m == MODE_COMMUNICATION_REDIRECT
    }

    private fun refreshCall(emitEvent: Boolean) {
        val on = inCall() ?: return
        val was = callSince != null
        if (on && !was) {
            callSince = SystemClock.elapsedRealtime()
            if (emitEvent) emit("call_start", null)
        } else if (!on && was) {
            callSince = null
            if (emitEvent) emit("call_end", null)
        }
    }

    fun facts(a11y: Boolean, remoteAccess: Boolean): Map<String, Any?> {
        if (!active) refreshCall(emitEvent = false) else refreshCall(emitEvent = true)
        val m = Json.obj()
        val call = inCall()
        m["call"] = call
        if (call == true) {
            val since = callSince
            m["call_b"] = since?.let { bucket(SystemClock.elapsedRealtime() - it) }
        }
        if (Build.VERSION.SDK_INT >= 35) m["rec"] = recording
        val ext = if (active) extDisplays else countDisplays()
        m["mirror"] = ext > 0
        m["ext_display"] = ext
        if (Build.VERSION.SDK_INT >= 34) m["shots"] = shots.coerceAtMost(100000)
        if (a11y) accessibility()?.let { m["a11y"] = it }
        if (remoteAccess) m["ra_app"] = RemoteAccess.installed(context)
        return m
    }

    private fun a11yManager(): AccessibilityManager? =
        guard(null) { context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager }

    @Synchronized
    private fun accessibility(): Map<String, Any?>? {
        a11yCache?.let { return it }
        val am = a11yManager() ?: return null
        val list = guard(null) { am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK) } ?: return null
        var nonTool = false
        val ids = ArrayList<String>()
        for (s in list) {
            val si = s.resolveInfo?.serviceInfo
            val system = si?.applicationInfo?.let { (it.flags and ApplicationInfo.FLAG_SYSTEM) != 0 } ?: false
            val tool = if (Build.VERSION.SDK_INT >= 31) guard(false) { s.isAccessibilityTool } else false
            if (!system && !tool) nonTool = true
            s.id?.let { ids.add(Crypto.b64url(Crypto.sha256("gh-a11y\n$it")).take(12)) }
        }
        val last = store.get(A11Y_FILE)?.split(',')?.filter { it.isNotEmpty() }?.toSet()
        val now = ids.toSet()
        store.put(A11Y_FILE, now.sorted().joinToString(","))
        val m = Json.obj("n" to list.size.coerceAtMost(64), "non_tool" to nonTool, "new" to (last != null && (now - last).isNotEmpty()))
        a11yCache = m
        return m
    }

    companion object {
        const val A11Y_FILE = "a11y"
        private const val MODE_CALL_SCREENING = 4
        private const val MODE_CALL_REDIRECT = 5
        private const val MODE_COMMUNICATION_REDIRECT = 6

        fun bucket(ms: Long): String = when {
            ms < 60_000 -> "lt1m"
            ms < 300_000 -> "1to5m"
            ms < 900_000 -> "5to15m"
            else -> "gt15m"
        }
    }
}

@TargetApi(31)
internal object ModeListener31 {
    fun add(audio: AudioManager?, executor: Executor, f: () -> Unit): Any? {
        val a = audio ?: return null
        val l = AudioManager.OnModeChangedListener { f() }
        a.addOnModeChangedListener(executor, l)
        return l
    }

    fun remove(audio: AudioManager?, l: Any) {
        audio?.removeOnModeChangedListener(l as AudioManager.OnModeChangedListener)
    }
}

@TargetApi(35)
internal object Recording35 {
    fun add(context: Context, executor: Executor, f: (Boolean) -> Unit): Any {
        val wm = context.getSystemService(WindowManager::class.java)
        val cb = java.util.function.Consumer<Int> { state -> f(state == WindowManager.SCREEN_RECORDING_STATE_VISIBLE) }
        val initial = wm.addScreenRecordingCallback(executor, cb)
        f(initial == WindowManager.SCREEN_RECORDING_STATE_VISIBLE)
        return cb
    }

    @Suppress("UNCHECKED_CAST")
    fun remove(context: Context, cb: Any) {
        context.getSystemService(WindowManager::class.java).removeScreenRecordingCallback(cb as java.util.function.Consumer<Int>)
    }
}

@TargetApi(34)
internal object Capture34 {
    fun add(a: Activity, executor: Executor, f: () -> Unit): Any {
        val cb = Activity.ScreenCaptureCallback { f() }
        a.registerScreenCaptureCallback(executor, cb)
        return cb
    }

    fun remove(a: Activity, cb: Any) {
        a.unregisterScreenCaptureCallback(cb as Activity.ScreenCaptureCallback)
    }
}

internal object RemoteAccess {
    private val PACKAGES = listOf(
        "com.anydesk.anydeskandroid", "com.teamviewer.quicksupport.market", "com.teamviewer.teamviewer.market.mobile",
        "com.teamviewer.host.market", "com.carriez.flutter_hbb", "com.realvnc.viewer.android",
        "com.google.chromeremotedesktop", "com.microsoft.rdc.androidx", "com.sand.airdroid", "com.sand.airmirror",
        "com.splashtop.remote.pad.v2", "com.splashtop.sos", "com.zoho.assist", "com.logmein.rescuemobile",
        "com.remotepc.viewer",
    )

    fun installed(context: Context): Boolean {
        val pm = context.packageManager
        for (p in PACKAGES) {
            val found = guard(false) {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(p, 0)
                true
            }
            if (found) return true
        }
        return false
    }
}
