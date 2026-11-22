package com.geoiphub.traffic.internal.collect.device

import android.content.Context
import android.security.advancedprotection.AdvancedProtectionManager
import android.annotation.TargetApi

@TargetApi(36)
internal object AdvancedProtection {
    fun enabled(context: Context): Boolean? {
        val m = context.getSystemService(AdvancedProtectionManager::class.java) ?: return null
        return m.isAdvancedProtectionEnabled
    }
}
