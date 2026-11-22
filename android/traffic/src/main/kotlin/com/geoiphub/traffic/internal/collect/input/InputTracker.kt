package com.geoiphub.traffic.internal.collect.input

import android.os.SystemClock
import android.text.Editable
import android.text.TextWatcher
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.Window
import android.widget.TextView
import com.geoiphub.traffic.internal.Json
import com.geoiphub.traffic.internal.guard
import java.util.WeakHashMap

internal class InputTracker(private val emit: (String, Map<String, Any?>?) -> Unit) {

    class Counts {
        var total = 0
        var gen = 0
        var inj = 0
        var virt = 0
        var toolUnknown = 0
        var constPress = 0
        var obscured = 0
        var partial = 0
        var taps = 0
        var swipes = 0
        val tapMs = IntArray(6)
        val keyMs = IntArray(6)
        var pressN = 0
        var pressSum = 0.0
        var pressSq = 0.0
        var sizeSum = 0.0
        var sizeSq = 0.0
    }

    private val lock = Any()
    private var c = Counts()
    private val wrapped = WeakHashMap<Window, Window.Callback>()

    @Volatile
    var active = false

    @Volatile
    var behaviour = false

    private var downAt = 0L
    private var downX = 0f
    private var downY = 0f
    private var lastKeyAt = 0L
    private var lastOverlayEvent = 0L
    private var lastAutoEvent = 0L

    private val fieldLock = Any()
    private val marked = WeakHashMap<View, Boolean>()
    private var pastes = 0
    private var dwellMs = 0L
    private var focusedAt = 0L
    private var firstFocusAt = 0L
    private var appSwitches = 0

    fun wrap(window: Window) {
        if (!active) return
        guard(Unit) {
            val cur = window.callback ?: return@guard
            if (cur is Wrapper) return@guard
            synchronized(wrapped) {
                if (wrapped.containsKey(window)) return@guard
                val w = Wrapper(cur, this)
                window.callback = w
                wrapped[window] = w
            }
        }
    }

    fun onTouch(e: MotionEvent) {
        if (!active) return
        val action = e.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            var auto = false
            var overlay = false
            synchronized(lock) {
                c.total++
                val f = e.flags
                if (f and FLAG_IS_GENERATED_GESTURE != 0) {
                    c.gen++
                    auto = true
                }
                if (f and FLAG_IS_ACCESSIBILITY_EVENT != 0) {
                    c.inj++
                    auto = true
                }
                if (f and MotionEvent.FLAG_WINDOW_IS_OBSCURED != 0) {
                    c.obscured++
                    overlay = true
                }
                if (f and FLAG_WINDOW_IS_PARTIALLY_OBSCURED != 0) {
                    c.partial++
                    overlay = true
                }
                val dev = e.deviceId
                val virtual = dev == -1 || dev == 0 || guard(false) { InputDevice.getDevice(dev)?.isVirtual == true }
                if (virtual) {
                    c.virt++
                    auto = true
                }
                if (e.pointerCount > 0 && e.getToolType(0) == MotionEvent.TOOL_TYPE_UNKNOWN) c.toolUnknown++
                if (e.pressure == 1.0f && e.size == 0f) c.constPress++
                if (behaviour) {
                    c.pressN++
                    c.pressSum += e.pressure
                    c.pressSq += e.pressure.toDouble() * e.pressure
                    c.sizeSum += e.size
                    c.sizeSq += e.size.toDouble() * e.size
                }
            }
            downAt = e.eventTime
            downX = e.rawX
            downY = e.rawY
            val now = SystemClock.elapsedRealtime()
            if (overlay && now - lastOverlayEvent > EVENT_GAP_MS) {
                lastOverlayEvent = now
                emit("overlay", null)
            }
            if (auto && now - lastAutoEvent > EVENT_GAP_MS) {
                lastAutoEvent = now
                emit("auto_input", null)
            }
        } else if (action == MotionEvent.ACTION_UP && behaviour) {
            val dt = e.eventTime - downAt
            val dist = Math.hypot((e.rawX - downX).toDouble(), (e.rawY - downY).toDouble())
            synchronized(lock) {
                if (dist < TAP_SLOP_PX) {
                    c.taps++
                    c.tapMs[tapBucket(dt)]++
                } else {
                    c.swipes++
                }
            }
        }
    }

    fun onKey(e: KeyEvent) {
        if (!active || !behaviour || e.action != KeyEvent.ACTION_DOWN) return
        val t = e.eventTime
        if (lastKeyAt > 0) {
            val gap = t - lastKeyAt
            synchronized(lock) { c.keyMs[keyBucket(gap)]++ }
        }
        lastKeyAt = t
    }

    fun snapshot(): Map<String, Any?> {
        val x: Counts
        synchronized(lock) {
            x = c
            c = Counts()
        }
        val m = Json.obj(
            "total" to x.total, "gen" to x.gen, "inj" to x.inj, "virt_dev" to x.virt, "tool_unknown" to x.toolUnknown,
            "const_press" to x.constPress, "obscured" to x.obscured, "obscured_partial" to x.partial,
        )
        if (behaviour) {
            val b = Json.obj("taps" to x.taps, "swipes" to x.swipes, "tap_ms" to x.tapMs.toList(), "key_ms" to x.keyMs.toList())
            if (x.pressN > 1) {
                b["press_sd"] = sd(x.pressN, x.pressSum, x.pressSq)
                b["size_sd"] = sd(x.pressN, x.sizeSum, x.sizeSq)
            }
            m["bhv"] = b
        }
        return m
    }

    fun markSensitive(view: View) {
        if (!behaviour) return
        synchronized(fieldLock) {
            if (marked.containsKey(view)) return
            marked[view] = true
        }
        guard(Unit) {
            view.viewTreeObserver.addOnGlobalFocusChangeListener(ViewTreeObserver.OnGlobalFocusChangeListener { old, new ->
                val now = SystemClock.elapsedRealtime()
                synchronized(fieldLock) {
                    if (old != null && marked.containsKey(old) && focusedAt > 0) {
                        dwellMs += now - focusedAt
                        focusedAt = 0
                    }
                    if (new != null && marked.containsKey(new)) {
                        focusedAt = now
                        if (firstFocusAt == 0L) firstFocusAt = now
                    }
                }
            })
            if (view is TextView) {
                view.addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                        if (count - before >= PASTE_CHARS) synchronized(fieldLock) { pastes++ }
                    }

                    override fun afterTextChanged(s: Editable?) {}
                })
            }
        }
    }

    fun onBackground() {
        synchronized(fieldLock) {
            if (firstFocusAt > 0) appSwitches++
            if (focusedAt > 0) {
                dwellMs += SystemClock.elapsedRealtime() - focusedAt
                focusedAt = 0
            }
        }
    }

    fun fields(): Map<String, Any?>? {
        synchronized(fieldLock) {
            val n = marked.size
            if (n == 0) return null
            var dwell = dwellMs
            if (focusedAt > 0) dwell += SystemClock.elapsedRealtime() - focusedAt
            return Json.obj(
                "marked" to n.coerceAtMost(100),
                "paste" to pastes.coerceAtMost(1000),
                "dwell_b" to when {
                    dwell < 2000 -> "lt2s"
                    dwell < 10_000 -> "2to10s"
                    dwell < 60_000 -> "10to60s"
                    else -> "gt60s"
                },
                "app_switch" to appSwitches.coerceAtMost(1000),
            )
        }
    }

    private class Wrapper(private val d: Window.Callback, private val t: InputTracker) : Window.Callback by d {
        override fun dispatchTouchEvent(event: MotionEvent?): Boolean {
            if (event != null) guard(Unit) { t.onTouch(event) }
            return d.dispatchTouchEvent(event)
        }

        override fun dispatchKeyEvent(event: KeyEvent?): Boolean {
            if (event != null) guard(Unit) { t.onKey(event) }
            return d.dispatchKeyEvent(event)
        }
    }

    companion object {
        const val FLAG_IS_GENERATED_GESTURE = 0x8
        const val FLAG_WINDOW_IS_PARTIALLY_OBSCURED = 0x2
        const val FLAG_IS_ACCESSIBILITY_EVENT = 0x800
        const val EVENT_GAP_MS = 10_000L
        const val TAP_SLOP_PX = 24.0
        const val PASTE_CHARS = 6

        fun tapBucket(ms: Long): Int = when {
            ms < 40 -> 0
            ms < 80 -> 1
            ms < 120 -> 2
            ms < 200 -> 3
            ms < 400 -> 4
            else -> 5
        }

        fun keyBucket(ms: Long): Int = when {
            ms < 20 -> 0
            ms < 50 -> 1
            ms < 100 -> 2
            ms < 200 -> 3
            ms < 500 -> 4
            else -> 5
        }

        fun sd(n: Int, sum: Double, sq: Double): Double {
            val mean = sum / n
            val v = (sq / n - mean * mean).coerceAtLeast(0.0)
            return Math.round(Math.sqrt(v).coerceAtMost(10.0) * 1000) / 1000.0
        }
    }
}
