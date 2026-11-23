package com.geoiphub.traffic.internal.block

import android.annotation.TargetApi
import android.os.Build
import android.view.View
import android.view.Window
import com.geoiphub.traffic.internal.guard

internal object Protect {
    fun window(w: Window) {
        if (Build.VERSION.SDK_INT >= 31) guard(Unit) { Hide31.apply(w) }
        if (Build.VERSION.SDK_INT >= 35) guard(Unit) { Sensitive35.apply(w.decorView) }
    }

    @TargetApi(31)
    private object Hide31 {
        fun apply(w: Window) = w.setHideOverlayWindows(true)
    }

    @TargetApi(35)
    private object Sensitive35 {
        fun apply(v: View) {
            v.contentSensitivity = View.CONTENT_SENSITIVITY_SENSITIVE
        }
    }
}
