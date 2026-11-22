package com.geoiphub.traffic.kmp

import android.content.Context
import androidx.startup.Initializer

public class GeoIPHubInitializer : Initializer<Unit> {
    override fun create(context: Context) {
        AndroidContext.set(context)
    }

    override fun dependencies(): List<Class<out Initializer<*>>> = emptyList()
}
