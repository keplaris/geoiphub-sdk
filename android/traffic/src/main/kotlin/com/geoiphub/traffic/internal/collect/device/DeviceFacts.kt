package com.geoiphub.traffic.internal.collect.device

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Build
import android.os.UserManager
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.WindowManager
import com.geoiphub.traffic.internal.Crypto
import com.geoiphub.traffic.internal.Json
import com.geoiphub.traffic.internal.guard
import com.geoiphub.traffic.internal.session.AppInfo
import com.geoiphub.traffic.internal.store.Store
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

internal class DeviceFacts(
    private val context: Context,
    private val appKey: String,
    private val store: Store,
    private val now: () -> Long,
) {
    private var installId: String? = null
    private var installCreatedMs: Long = 0
    private var installNew = false
    private var hardware: Map<String, Any?>? = null

    @SuppressLint("PackageManagerGetSignatures")
    fun appInfo(): AppInfo {
        val pm = context.packageManager
        val pkg = context.packageName
        val pi = guard(null) {
            if (Build.VERSION.SDK_INT >= 28) pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
            else @Suppress("DEPRECATION") pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES)
        }
        val ver = (pi?.versionName ?: "0").take(32).ifEmpty { "0" }
        val build = pi?.let {
            if (Build.VERSION.SDK_INT >= 28) it.longVersionCode.toString() else @Suppress("DEPRECATION") it.versionCode.toString()
        }?.take(32)
        val cert = guard(null) {
            val sig = if (Build.VERSION.SDK_INT >= 28) {
                val si = pi?.signingInfo
                if (si == null) null
                else if (si.hasMultipleSigners()) si.apkContentsSigners?.firstOrNull()
                else si.signingCertificateHistory?.lastOrNull()
            } else {
                @Suppress("DEPRECATION") pi?.signatures?.firstOrNull()
            }
            sig?.let { Crypto.hex(Crypto.sha256(it.toByteArray())) }
        }
        val dbg = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        return AppInfo(pkg.take(255), ver, build, cert, installer(pm, pkg), dbg)
    }

    private fun installer(pm: PackageManager, pkg: String): String? = guard("unknown") {
        val name = if (Build.VERSION.SDK_INT >= 30) {
            val src = pm.getInstallSourceInfo(pkg)
            src.installingPackageName ?: return@guard "adb"
        } else {
            @Suppress("DEPRECATION") pm.getInstallerPackageName(pkg) ?: return@guard "unknown"
        }
        val n = name.lowercase(Locale.ROOT).take(128)
        if (INSTALLER.matches(n)) n else "unknown"
    }

    @Synchronized
    fun ensureInstallId() {
        if (installId != null) return
        val saved = store.get(IID_FILE)?.split(' ')
        if (saved != null && saved.size == 2 && IID.matches(saved[0])) {
            installId = saved[0]
            installCreatedMs = saved[1].toLongOrNull() ?: now()
        } else {
            installId = UUID.randomUUID().toString()
            installCreatedMs = now()
            installNew = true
            store.put(IID_FILE, "$installId $installCreatedMs")
        }
    }

    fun ids(): Map<String, Any?> {
        ensureInstallId()
        val m = Json.obj(
            "iid" to installId,
            "iid_new" to installNew,
            "iid_age_d" to ((now() - installCreatedMs) / 86_400_000L).coerceIn(0, 10000),
        )
        guard(null) {
            @SuppressLint("HardwareIds")
            val aid = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            if (!aid.isNullOrEmpty()) m["aid_h"] = Crypto.keyedHash(appKey, aid)
        }
        return m
    }

    fun hw(child: Boolean): Map<String, Any?> {
        val m = Json.obj("os" to "android", "os_ver" to (Build.VERSION.RELEASE ?: "").take(16), "api" to Build.VERSION.SDK_INT.coerceIn(1, 99))
        if (child) return m
        val h = hardware ?: buildHardware().also { hardware = it }
        val out = Json.obj()
        out["model"] = h["model"]
        out["mfr"] = h["mfr"]
        out["brand"] = h["brand"]
        out.putAll(m)
        for (k in listOf("patch", "abi", "cores", "screen", "sensors")) h[k]?.let { out[k] = it }
        return out.filterValues { it != null }
    }

    private fun buildHardware(): Map<String, Any?> {
        val m = LinkedHashMap<String, Any?>()
        m["model"] = Build.MODEL?.take(64)
        m["mfr"] = Build.MANUFACTURER?.take(64)
        m["brand"] = Build.BRAND?.take(64)
        val patch = Build.VERSION.SECURITY_PATCH
        if (patch != null && patch.length >= 7 && Regex("^[0-9]{4}-[0-9]{2}").containsMatchIn(patch)) m["patch"] = patch.substring(0, 7)
        m["abi"] = Build.SUPPORTED_ABIS?.take(4)?.map { it.take(16) }
        m["cores"] = Runtime.getRuntime().availableProcessors().coerceIn(1, 256)
        guard(Unit) {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            if (dm.widthPixels > 0 && dm.heightPixels > 0) {
                m["screen"] = Json.obj("w" to dm.widthPixels.coerceAtMost(20000), "h" to dm.heightPixels.coerceAtMost(20000), "dpi" to dm.densityDpi.coerceIn(1, 2000))
            }
        }
        guard(Unit) {
            val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
            fun n(t: Int) = (sm.getSensorList(t)?.size ?: 0).coerceAtMost(32)
            m["sensors"] = Json.obj("acc" to n(Sensor.TYPE_ACCELEROMETER), "gyr" to n(Sensor.TYPE_GYROSCOPE), "mag" to n(Sensor.TYPE_MAGNETIC_FIELD), "bar" to n(Sensor.TYPE_PRESSURE))
        }
        return m
    }

    fun locale(): Map<String, Any?> {
        val tz = TimeZone.getDefault()
        val m = Json.obj("tz" to tz.id.take(64), "tzo" to tz.getOffset(now()) / 60000)
        val langs = guard(emptyList<String>()) {
            if (Build.VERSION.SDK_INT >= 24) {
                val ll = android.os.LocaleList.getDefault()
                (0 until minOf(ll.size(), 8)).map { ll[it].toLanguageTag().take(35) }
            } else {
                listOf(Locale.getDefault().toLanguageTag().take(35))
            }
        }
        if (langs.isNotEmpty()) m["langs"] = langs
        val region = Locale.getDefault().country.lowercase(Locale.ROOT)
        if (Regex("^[a-z]{2}$").matches(region)) m["region"] = region
        guard(Unit) { m["h24"] = android.text.format.DateFormat.is24HourFormat(context) }
        return m
    }

    fun clock(): Map<String, Any?> {
        val m = Json.obj("ct" to now())
        m["auto"] = guard(null) { Settings.Global.getInt(context.contentResolver, Settings.Global.AUTO_TIME) == 1 }
        return m
    }

    fun dev(): Map<String, Any?> {
        fun read(name: String): Any = guard("unknown") {
            val v = Settings.Global.getInt(context.contentResolver, name, -1)
            when {
                v < 0 -> "unknown"
                v == 0 && Build.VERSION.SDK_INT >= HIDDEN_DEV_SETTINGS_API -> "unknown"
                else -> v != 0
            }
        }
        val m = Json.obj(
            "devopts" to read(Settings.Global.DEVELOPMENT_SETTINGS_ENABLED),
            "adb" to read(Settings.Global.ADB_ENABLED),
        )
        m["adb_wifi"] = if (Build.VERSION.SDK_INT >= 30) read("adb_wifi_enabled") else "unknown"
        return m
    }

    fun env(proxySdk: List<String>): Map<String, Any?> {
        val m = Json.obj("profile" to profile())
        if (proxySdk.isNotEmpty()) m["proxy_sdk"] = proxySdk.take(8)
        return m
    }

    private fun profile(): String = guard("unknown") {
        val um = context.getSystemService(Context.USER_SERVICE) as UserManager
        when {
            Build.VERSION.SDK_INT >= 30 && um.isManagedProfile -> "work"
            !um.isSystemUser -> "secondary"
            else -> "main"
        }
    }

    fun attestLocal(): Map<String, Any?> {
        val m = Json.obj()
        if (Build.VERSION.SDK_INT >= 36) m["aapm"] = guard(null) { AdvancedProtection.enabled(context) }
        m["lock_set"] = guard(null) { (context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isDeviceSecure }
        return m
    }

    companion object {
        const val IID_FILE = "iid"
        const val HIDDEN_DEV_SETTINGS_API = 37
        val IID = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")
        val INSTALLER = Regex("^([a-z][a-z0-9_]*(\\.[a-z0-9_]+)+|app_store|testflight|development|enterprise|adb|unknown)$")
    }
}
