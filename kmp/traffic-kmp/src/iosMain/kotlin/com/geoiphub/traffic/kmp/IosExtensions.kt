package com.geoiphub.traffic.kmp

public fun GeoIPHub.setLocation(location: HostLocation?) {
    runCatching { IosBridge.setLocation(location) }
}
