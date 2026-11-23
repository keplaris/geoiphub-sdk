package com.geoiphub.traffic.internal.attest

import android.content.Context
import com.geoiphub.traffic.internal.Crypto
import com.geoiphub.traffic.internal.Json
import java.util.concurrent.Executor
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

internal class Attestor(
    private val context: Context,
    private val projectNumber: Long?,
    private val background: Executor,
    private val scheduler: ScheduledExecutorService,
) {
    private val pi: PlayIntegrity? =
        if (projectNumber != null && PlayIntegrity.available()) PlayIntegrity(context, projectNumber) else null

    fun prepare() {
        try {
            pi?.prepare()
        } catch (t: Throwable) {
        }
    }

    fun attest(binding: ByteArray, budgetMs: Long, done: (Map<String, Any?>) -> Unit) {
        val out = Json.obj()
        val lock = Any()
        val finished = AtomicBoolean(false)
        var piDone = false
        var kaDone = false
        fun finish() {
            if (!finished.compareAndSet(false, true)) return
            synchronized(lock) {
                if (!piDone && !out.containsKey("pi")) out["pi_err"] = "timeout"
                if (!kaDone && !out.containsKey("ka")) out["ka_err"] = "timeout"
                done(LinkedHashMap(out))
            }
        }
        fun check() {
            if (piDone && kaDone) finish()
        }
        if (projectNumber == null) {
            out["pi_err"] = "not_configured"
            piDone = true
        } else if (pi == null) {
            out["pi_err"] = "unavailable"
            piDone = true
        } else {
            try {
                pi.request(Crypto.hex(binding)) { token, err ->
                    synchronized(lock) {
                        if (finished.get()) return@synchronized
                        if (token != null && token.length in 16..16384) out["pi"] = token else out["pi_err"] = err ?: "other"
                        piDone = true
                    }
                    check()
                }
            } catch (t: Throwable) {
                synchronized(lock) {
                    out["pi_err"] = "other"
                    piDone = true
                }
            }
        }
        background.execute {
            val (chain, err) = try {
                KeyAttestation.chain(binding)
            } catch (t: Throwable) {
                null to "other"
            }
            synchronized(lock) {
                if (!finished.get()) {
                    if (chain != null) out["ka"] = chain else out["ka_err"] = err ?: "other"
                    kaDone = true
                }
            }
            check()
        }
        scheduler.schedule({ finish() }, budgetMs.coerceAtLeast(50), TimeUnit.MILLISECONDS)
        check()
    }
}
