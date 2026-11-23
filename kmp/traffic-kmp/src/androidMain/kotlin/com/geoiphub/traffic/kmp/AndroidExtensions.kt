package com.geoiphub.traffic.kmp

import android.app.Activity
import android.content.Context
import android.location.Location
import android.view.View
import android.view.Window
import okhttp3.Interceptor
import com.geoiphub.traffic.GeoIPHub as Native

public fun GeoIPHub.start(context: Context, appKey: String, options: GeoIPHubOptions = GeoIPHubOptions()) {
    runCatching { AndroidContext.set(context) }
    start(appKey, options)
}

public fun GeoIPHub.setLocation(location: Location?) {
    runCatching { Native.setLocation(location) }
}

public fun GeoIPHub.protect(activity: Activity) {
    runCatching { Native.protect(activity) }
}

public fun GeoIPHub.protect(window: Window) {
    runCatching { Native.protect(window) }
}

public fun GeoIPHub.markSensitive(view: View) {
    runCatching { Native.markSensitive(view) }
}

public fun GeoIPHub.showBlockScreen(activity: Activity?) {
    runCatching { Native.showBlockScreen(activity) }
}

public fun GeoIPHub.interceptor(): Interceptor =
    runCatching { Native.interceptor() }.getOrElse { Interceptor { chain -> chain.proceed(chain.request()) } }
