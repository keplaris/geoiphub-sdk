package com.geoiphub.traffic.reactnative

import com.facebook.react.BaseReactPackage
import com.facebook.react.bridge.NativeModule
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.module.model.ReactModuleInfo
import com.facebook.react.module.model.ReactModuleInfoProvider

class GeoIPHubPackage : BaseReactPackage() {
    override fun getModule(name: String, reactContext: ReactApplicationContext): NativeModule? =
        if (name == GeoIPHubModuleImpl.NAME) GeoIPHubModule(reactContext) else null

    override fun getReactModuleInfoProvider(): ReactModuleInfoProvider = ReactModuleInfoProvider {
        mapOf(
            GeoIPHubModuleImpl.NAME to ReactModuleInfo(
                GeoIPHubModuleImpl.NAME,
                GeoIPHubModule::class.java.name,
                false,
                false,
                false,
                BuildConfig.IS_NEW_ARCHITECTURE_ENABLED,
            ),
        )
    }
}
