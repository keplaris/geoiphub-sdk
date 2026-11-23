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
} else {
    val androidBuild = file(providers.gradleProperty("geoiphub.androidBuild").orNull ?: "../android")
    if (androidBuild.resolve("settings.gradle.kts").exists()) {
        includeBuild(androidBuild) {
            dependencySubstitution {
                substitute(module("com.geoiphub:traffic-android")).using(project(":traffic"))
            }
        }
    }
}
