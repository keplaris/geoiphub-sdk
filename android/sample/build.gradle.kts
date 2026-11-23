plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.geoiphub.sample"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.geoiphub.sample"
        minSdk = 23
        targetSdk = 36
        versionCode = 1
        versionName = "0.9.0"
        buildConfigField("String", "APP_KEY", "\"${providers.gradleProperty("geoiphub.appKey").getOrElse("ak_test_SampleAppKeyChangeMe0001")}\"")
        buildConfigField("long", "PLAY_PROJECT", providers.gradleProperty("geoiphub.playProject").getOrElse("0") + "L")
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_1_8)
    }
}

dependencies {
    implementation(project(":traffic"))
    if (providers.gradleProperty("geoiphub.integrityDir").isPresent) {
        implementation("com.geoiphub:traffic-integrity:0.9.0")
    }
}
