package com.geoiphub.traffic

public object GeoIPHubInternal {
    private val NAMES = setOf("react-native", "expo", "flutter", "capacitor", "kmp", "unity")
    private val SEMVER = Regex("^[0-9]{1,4}\\.[0-9]{1,4}\\.[0-9]{1,6}(-[0-9A-Za-z.-]{1,32})?$")

    @JvmStatic
    public fun setWrapper(name: String, version: String) {
        if (name in NAMES && SEMVER.matches(version)) GeoIPHub.wrapper = name to version
    }
}
