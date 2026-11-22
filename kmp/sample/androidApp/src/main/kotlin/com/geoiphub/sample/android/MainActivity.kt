package com.geoiphub.sample.android

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.geoiphub.sample.App
import com.geoiphub.sample.startTraffic
import com.geoiphub.traffic.kmp.GeoIPHub
import com.geoiphub.traffic.kmp.protect

class SampleApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        startTraffic()
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        GeoIPHub.protect(this)
        setContent { App() }
    }
}
