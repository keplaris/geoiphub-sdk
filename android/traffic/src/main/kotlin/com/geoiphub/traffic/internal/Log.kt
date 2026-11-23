package com.geoiphub.traffic.internal

import com.geoiphub.traffic.LogLevel

internal object Log {
    private const val TAG = "GeoIPHub"

    @Volatile
    var level: LogLevel = LogLevel.WARN

    private fun on(l: LogLevel): Boolean = level != LogLevel.NONE && l.ordinal <= level.ordinal

    fun e(msg: String, t: Throwable? = null) {
        if (on(LogLevel.ERROR)) safe { android.util.Log.e(TAG, msg + (t?.let { ": " + it.javaClass.simpleName } ?: "")) }
    }

    fun w(msg: String) {
        if (on(LogLevel.WARN)) safe { android.util.Log.w(TAG, msg) }
    }

    fun i(msg: String) {
        if (on(LogLevel.INFO)) safe { android.util.Log.i(TAG, msg) }
    }

    fun d(msg: () -> String) {
        if (on(LogLevel.DEBUG)) safe { android.util.Log.d(TAG, msg()) }
    }

    private inline fun safe(f: () -> Unit) {
        try {
            f()
        } catch (t: Throwable) {
        }
    }
}

internal inline fun <T> guard(fallback: T, f: () -> T): T =
    try {
        f()
    } catch (t: Throwable) {
        Log.d { "guarded: " + t.javaClass.simpleName }
        fallback
    }
