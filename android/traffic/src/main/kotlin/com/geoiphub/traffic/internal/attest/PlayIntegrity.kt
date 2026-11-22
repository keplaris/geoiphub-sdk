package com.geoiphub.traffic.internal.attest

import android.content.Context
import com.google.android.play.core.integrity.IntegrityManagerFactory
import com.google.android.play.core.integrity.StandardIntegrityException
import com.google.android.play.core.integrity.StandardIntegrityManager

internal class PlayIntegrity(private val context: Context, private val projectNumber: Long) {

    @Volatile
    private var provider: StandardIntegrityManager.StandardIntegrityTokenProvider? = null

    @Volatile
    private var preparing = false

    private val waiters = ArrayList<(String?) -> Unit>()

    fun prepare(done: ((String?) -> Unit)? = null) {
        synchronized(waiters) {
            if (provider != null) {
                done?.invoke(null)
                return
            }
            done?.let { waiters.add(it) }
            if (preparing) return
            preparing = true
        }
        try {
            val mgr = IntegrityManagerFactory.createStandard(context.applicationContext)
            val req = StandardIntegrityManager.PrepareIntegrityTokenRequest.builder().setCloudProjectNumber(projectNumber).build()
            mgr.prepareIntegrityToken(req)
                .addOnSuccessListener { p ->
                    provider = p
                    release(null)
                }
                .addOnFailureListener { e -> release(code(e)) }
        } catch (t: Throwable) {
            release("unavailable")
        }
    }

    private fun release(err: String?) {
        val list: List<(String?) -> Unit>
        synchronized(waiters) {
            preparing = false
            list = ArrayList(waiters)
            waiters.clear()
        }
        list.forEach { it(err) }
    }

    fun request(hashHex: String, done: (token: String?, err: String?) -> Unit) {
        val p = provider
        if (p == null) {
            prepare { e -> if (e != null) done(null, e) else request(hashHex, done) }
            return
        }
        try {
            val req = StandardIntegrityManager.StandardIntegrityTokenRequest.builder().setRequestHash(hashHex).build()
            p.request(req)
                .addOnSuccessListener { t -> done(t.token(), null) }
                .addOnFailureListener { e ->
                    if (e is StandardIntegrityException && e.errorCode == PROVIDER_INVALID) provider = null
                    done(null, code(e))
                }
        } catch (t: Throwable) {
            done(null, "other")
        }
    }

    private fun code(e: Throwable): String {
        val c = (e as? StandardIntegrityException)?.errorCode ?: return "other"
        return when (c) {
            -1, -2, -5, -6, -14, -15 -> "unavailable"
            -3, -12 -> "network"
            -8 -> "quota"
            -16 -> "not_configured"
            PROVIDER_INVALID -> "other"
            else -> "other"
        }
    }

    companion object {
        const val PROVIDER_INVALID = -19

        fun available(): Boolean = try {
            Class.forName("com.google.android.play.core.integrity.IntegrityManagerFactory")
            true
        } catch (t: Throwable) {
            false
        }
    }
}
