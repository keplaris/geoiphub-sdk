package com.geoiphub.traffic.internal.collect.motion

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import com.geoiphub.traffic.internal.Json
import com.geoiphub.traffic.internal.guard
import java.util.concurrent.atomic.AtomicBoolean

internal class MotionSampler(private val context: Context) {

    class Stats {
        var n = 0
        var sum = 0.0
        var sq = 0.0
        var first: FloatArray? = null
        var constant = true

        fun add(v: FloatArray) {
            val mag = Math.sqrt((v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).toDouble())
            n++
            sum += mag
            sq += mag * mag
            val f = first
            if (f == null) first = v.copyOf(3) else if (constant && (f[0] != v[0] || f[1] != v[1] || f[2] != v[2])) constant = false
        }

        fun variance(): Double = if (n < 2) 0.0 else (sq / n - (sum / n) * (sum / n)).coerceAtLeast(0.0)
    }

    private var thread: HandlerThread? = null

    @Synchronized
    private fun handler(): Handler {
        val t = thread ?: HandlerThread("geoiphub-motion", Process.THREAD_PRIORITY_BACKGROUND).also {
            it.start()
            thread = it
        }
        return Handler(t.looper)
    }

    fun sample(windowMs: Long, done: (Map<String, Any?>?) -> Unit) {
        val sm = guard(null) { context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager }
        val acc = sm?.let { guard(null) { it.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) } }
        val gyr = sm?.let { guard(null) { it.getDefaultSensor(Sensor.TYPE_GYROSCOPE) } }
        if (sm == null || (acc == null && gyr == null)) {
            done(Json.obj("n" to 0, "ms" to 0))
            return
        }
        val a = Stats()
        val g = Stats()
        val finished = AtomicBoolean(false)
        val h = handler()
        val start = android.os.SystemClock.elapsedRealtime()
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                if (e.values.size < 3) return
                if (e.sensor.type == Sensor.TYPE_ACCELEROMETER) a.add(e.values) else g.add(e.values)
                if (a.n + g.n >= 1000) finish()
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

            fun finish() {
                if (!finished.compareAndSet(false, true)) return
                guard(Unit) { sm.unregisterListener(this) }
                val ms = (android.os.SystemClock.elapsedRealtime() - start).coerceIn(0, 10000)
                done(result(a, g, acc != null, gyr != null, ms))
            }
        }
        guard(Unit) {
            acc?.let { sm.registerListener(l, it, SensorManager.SENSOR_DELAY_GAME, h) }
            gyr?.let { sm.registerListener(l, it, SensorManager.SENSOR_DELAY_GAME, h) }
        }
        h.postDelayed({ l.finish() }, windowMs)
    }

    companion object {
        private val ACC_EDGES = doubleArrayOf(1e-5, 1e-4, 1e-3, 0.01, 0.05, 0.2, 1.0)
        private val GYR_EDGES = doubleArrayOf(1e-7, 1e-6, 1e-5, 1e-4, 1e-3, 0.01, 0.1)

        fun bucket(v: Double, edges: DoubleArray): Int {
            for (i in edges.indices) if (v < edges[i]) return i
            return 7
        }

        fun result(a: Stats, g: Stats, hasAcc: Boolean, hasGyr: Boolean, ms: Long): Map<String, Any?> {
            val m = Json.obj("n" to (a.n + g.n).coerceAtMost(1000), "ms" to ms)
            if (hasAcc && a.n > 0) m["acc"] = bucket(a.variance(), ACC_EDGES)
            if (hasGyr && g.n > 0) m["gyr"] = bucket(g.variance(), GYR_EDGES)
            if (a.n + g.n > 1) m["const"] = (a.n == 0 || a.constant) && (g.n == 0 || g.constant)
            return m
        }
    }
}
