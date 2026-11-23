package com.geoiphub.sample

import android.app.Application
import com.geoiphub.traffic.GeoIPHub
import com.geoiphub.traffic.GeoIPHubOptions
import com.geoiphub.traffic.InlineOptions
import com.geoiphub.traffic.LogLevel

class SampleApp : Application() {
    override fun onCreate() {
        super.onCreate()
        GeoIPHub.start(
            this,
            BuildConfig.APP_KEY,
            GeoIPHubOptions(
                inline = InlineOptions(hosts = listOf("api.example.com")),
                playCloudProjectNumber = BuildConfig.PLAY_PROJECT.takeIf { it > 0 },
                logLevel = LogLevel.DEBUG,
            ),
        )
    }
}
