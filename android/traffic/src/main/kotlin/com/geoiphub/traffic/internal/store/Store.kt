package com.geoiphub.traffic.internal.store

import java.io.File
import java.util.concurrent.ConcurrentHashMap

internal interface Store {
    fun get(name: String): String?
    fun put(name: String, value: String?)
}

internal class MemoryStore : Store {
    private val m = ConcurrentHashMap<String, String>()
    override fun get(name: String): String? = m[name]
    override fun put(name: String, value: String?) {
        if (value == null) m.remove(name) else m[name] = value
    }
}

internal class FileStore(private val dir: File) : Store {
    private val cache = ConcurrentHashMap<String, String>()

    override fun get(name: String): String? {
        cache[name]?.let { return it }
        return try {
            val f = File(dir, name)
            if (!f.isFile) null else f.readText(Charsets.UTF_8).also { cache[name] = it }
        } catch (t: Throwable) {
            null
        }
    }

    override fun put(name: String, value: String?) {
        try {
            if (value == null) {
                cache.remove(name)
                File(dir, name).delete()
                return
            }
            cache[name] = value
            if (!dir.isDirectory) dir.mkdirs()
            val tmp = File(dir, "$name.tmp")
            tmp.writeText(value, Charsets.UTF_8)
            if (!tmp.renameTo(File(dir, name))) {
                File(dir, name).writeText(value, Charsets.UTF_8)
                tmp.delete()
            }
        } catch (t: Throwable) {
        }
    }
}
