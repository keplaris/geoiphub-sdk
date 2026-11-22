pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "geoiphub-traffic-kmp"

include(":traffic-kmp")

val useNativeFake = providers.gradleProperty("geoiphub.nativeFake").orNull == "true"

if (useNativeFake) {
    include(":native-fake")
} else if (file("../android/settings.gradle.kts").exists()) {
    includeBuild("../android") {
        dependencySubstitution {
            substitute(module("com.geoiphub:traffic-android")).using(project(":traffic"))
        }
    }
}
