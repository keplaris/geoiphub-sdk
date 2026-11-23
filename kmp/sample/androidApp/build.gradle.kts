plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.geoiphub.sample.android"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.geoiphub.sample.kmp"
        minSdk = 23
        targetSdk = 36
        versionCode = 1
        versionName = "0.9.0"
    }
    buildFeatures { compose = true }
}

dependencies {
    implementation(project(":shared"))
    implementation("androidx.activity:activity-compose:1.9.3")
}
