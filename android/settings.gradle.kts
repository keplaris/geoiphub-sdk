pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "geoiphub-android"

include(":traffic")
include(":sample")

val integrityDir = providers.gradleProperty("geoiphub.integrityDir").orNull
if (integrityDir != null && file(integrityDir).resolve("settings.gradle.kts").exists()) {
    includeBuild(integrityDir)
}
