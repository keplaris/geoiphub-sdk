import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.library)
    `maven-publish`
}

val compileSdkLevel = providers.gradleProperty("geoiphub.compileSdk").orNull?.toInt() ?: 36
val useNativeFake = providers.gradleProperty("geoiphub.nativeFake").orNull == "true"

kotlin {
    explicitApi()

    androidTarget {
        publishLibraryVariants("release")
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_1_8)
        }
    }

    listOf(iosArm64(), iosSimulatorArm64(), iosX64()).forEach { target ->
        target.compilations.getByName("main") {
            cinterops {
                val ghtraffic by creating {
                    defFile(project.file("src/nativeInterop/cinterop/GHTraffic.def"))
                    includeDirs(project.file("src/nativeInterop/cinterop"))
                }
            }
        }
        target.binaries.all {
            linkerOpts("-undefined", "dynamic_lookup")
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
        androidMain.dependencies {
            if (useNativeFake) {
                api(project(":native-fake"))
            } else {
                api(libs.geoiphub.traffic.android)
            }
            implementation(libs.androidx.startup)
            api(libs.okhttp)
        }
    }
}

android {
    namespace = "com.geoiphub.traffic.kmp"
    compileSdk = compileSdkLevel
    defaultConfig {
        minSdk = 23
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

publishing {
    publications.withType<MavenPublication>().configureEach {
        pom {
            name.set("GeoIPHub Traffic for Kotlin Multiplatform")
            description.set("Kotlin Multiplatform facade over the GeoIPHub Traffic Android and iOS SDKs.")
            url.set("https://github.com/keplaris/geoiphub-sdk")
            licenses {
                license {
                    name.set("Apache-2.0")
                    url.set("https://www.apache.org/licenses/LICENSE-2.0")
                }
            }
        }
    }
}
