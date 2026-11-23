plugins {
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.android.library) apply false
}

allprojects {
    group = "com.geoiphub"
    version = rootProject.file("VERSION").readText().trim()
}
