package com.geoiphub.traffic.internal.integrity

import android.content.Context
import com.geoiphub.traffic.internal.Json
import com.geoiphub.traffic.internal.Log
import com.geoiphub.traffic.internal.bool
import com.geoiphub.traffic.internal.list
import com.geoiphub.traffic.internal.long
import com.geoiphub.traffic.internal.map
import com.geoiphub.traffic.internal.str
import java.lang.reflect.Method
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal class IntegrityBridge(
    private val sdkVersion: String,
    private val className: String = CLASS_NAME,
) {
    private var runMethod: Method? = null
    private var executor: ExecutorService? = null

    val version: String? by lazy { load() }

    private fun load(): String? = try {
        val c = Class.forName(className)
        val v = c.getMethod("moduleVersion").invoke(null) as? String
        if (v == null || !SEMVER.matches(v)) {
            null
        } else if (!compatible(v, sdkVersion)) {
            Log.w("integrity module version does not match the SDK, not used")
            null
        } else {
            runMethod = c.getMethod("run", Context::class.java, String::class.java, String::class.java)
            v
        }
    } catch (t: Throwable) {
        null
    }

    @Synchronized
    private fun exec(): ExecutorService = executor ?: Executors.newSingleThreadExecutor { r ->
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            r.run()
        }, "geoiphub-integrity").also { it.isDaemon = true }
    }.also { executor = it }

    fun run(context: Context, set: String, params: Map<String, Any?>): Map<String, Any?>? {
        val m = runMethod ?: return null
        val v = version ?: return null
        return try {
            val f = exec().submit(Callable { m.invoke(null, context, set, Json.write(params)) as? String })
            val text = f.get(TIMEOUT_MS, TimeUnit.MILLISECONDS) ?: return null
            sanitize(Json.parseObject(text) ?: return null, v, set)
        } catch (t: Throwable) {
            null
        }
    }

    companion object {
        const val CLASS_NAME = "com.geoiphub.traffic.integrity.Integrity"
        const val TIMEOUT_MS = 150L
        private val SEMVER = Regex("^[0-9]{1,4}\\.[0-9]{1,4}\\.[0-9]{1,6}(-[0-9A-Za-z.-]{1,32})?$")
        private val SET = Regex("^[a-z0-9]{1,16}$")
        private val MARKER = Regex("^[a-z]{1,4}[0-9]{1,3}$")
        private val GROUPS = listOf("emu", "root", "hook", "clone", "jb")
        private val FLAGS = listOf("debugger", "instr", "on_mac", "sim_env")

        fun compatible(module: String, sdk: String): Boolean {
            val a = module.split('.', '-')
            val b = sdk.split('.', '-')
            return a.size >= 2 && b.size >= 2 && a[0] == b[0] && a[1] == b[1]
        }

        fun sanitize(m: Map<String, Any?>, version: String, set: String): Map<String, Any?> {
            val out = Json.obj("v" to (m.str("v")?.takeIf { SEMVER.matches(it) } ?: version))
            out["set"] = m.str("set")?.takeIf { SET.matches(it) } ?: set
            m.long("ms")?.let { out["ms"] = it.coerceIn(0, 60000) }
            for (g in GROUPS) {
                val x = m.map(g) ?: continue
                val n = x.long("n")?.coerceIn(0, 64) ?: continue
                val grp = Json.obj("n" to n)
                val ids = x.list("m")?.mapNotNull { it as? String }?.filter { MARKER.matches(it) }?.distinct()?.take(16)
                if (!ids.isNullOrEmpty()) grp["m"] = ids
                out[g] = grp
            }
            for (f in FLAGS) m.bool(f)?.let { out[f] = it }
            return out
        }
    }
}
