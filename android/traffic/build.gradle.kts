import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    `maven-publish`
    signing
}

val sdkVersion = providers.gradleProperty("VERSION_NAME").get()
val protocolDir = rootProject.layout.projectDirectory.dir("../protocol").asFile
val contractOut = layout.buildDirectory.dir("contract").get().asFile

android {
    namespace = "com.geoiphub.traffic"
    compileSdk = 36

    defaultConfig {
        minSdk = 23
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
        buildConfigField("String", "SDK_VERSION", "\"$sdkVersion\"")
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    testOptions {
        unitTests {
            isReturnDefaultValues = true
            all {
                it.systemProperty("geoiphub.protocolDir", protocolDir.absolutePath)
                it.systemProperty("geoiphub.contractOut", contractOut.absolutePath)
                it.outputs.dir(contractOut)
            }
        }
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
    }

    publishing {
        singleVariant("release") {
            withSourcesJar()
            withJavadocJar()
        }
    }
}

androidComponents {
    beforeVariants(selector().withBuildType("release")) { (it as com.android.build.api.variant.HasUnitTestBuilder).enableUnitTest = false }
}

kotlin {
    explicitApi()
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_1_8)
        freeCompilerArgs.addAll("-Xjvm-default=all", "-Xno-param-assertions", "-Xno-call-assertions", "-Xno-receiver-assertions", "-Xstring-concat=inline")
    }
}

dependencies {
    api(libs.okhttp)
    compileOnly(libs.play.integrity)
    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
}

val contractCheck by tasks.registering(Exec::class) {
    group = "verification"
    description = "Validates the messages the unit tests produced against the protocol schemas."
    dependsOn("testDebugUnitTest")
    workingDir = rootProject.projectDir
    commandLine("node", "tools/validate-produced.mjs", contractOut.absolutePath)
}

tasks.matching { it.name == "syncReleaseLibJars" }.configureEach {
    doLast {
        outputs.files.asFileTree.matching { include("**/classes.jar") }.forEach { storeEntries(it) }
    }
}

fun storeEntries(jar: File) {
    val entries = ZipFile(jar).use { z ->
        z.entries().toList().map { it.name to z.getInputStream(it).readBytes() }
    }
    val tmp = File(jar.parentFile, jar.name + ".tmp")
    ZipOutputStream(tmp.outputStream().buffered()).use { out ->
        for ((name, bytes) in entries) {
            val crc = CRC32().apply { update(bytes) }
            val e = ZipEntry(name)
            e.method = ZipEntry.STORED
            e.size = bytes.size.toLong()
            e.compressedSize = bytes.size.toLong()
            e.crc = crc.value
            e.time = 315532800000L
            out.putNextEntry(e)
            out.write(bytes)
            out.closeEntry()
        }
    }
    check(tmp.renameTo(jar) || (jar.delete() && tmp.renameTo(jar)))
}

val sizeReport by tasks.registering {
    group = "verification"
    description = "Prints the release AAR size and fails when it is over the budget (geoiphub.aarBudgetKb, default 150)."
    dependsOn("assembleRelease")
    val budget = providers.gradleProperty("geoiphub.aarBudgetKb").getOrElse("150").toLong()
    val aarFile = layout.buildDirectory.file("outputs/aar/traffic-release.aar")
    doLast {
        val aar = aarFile.get().asFile
        val kb = aar.length() / 1024.0
        println("traffic-release.aar: %.1f KB (budget %d KB)".format(kb, budget))
        check(aar.length() <= budget * 1024) { "AAR is %.1f KB, budget is %d KB".format(kb, budget) }
    }
}

publishing {
    publications {
        register<MavenPublication>("release") {
            groupId = "com.geoiphub"
            artifactId = "traffic-android"
            version = sdkVersion
            afterEvaluate { from(components["release"]) }
            pom {
                name.set("GeoIPHub Traffic for Android")
                description.set("Device, network and scam signals with signed verdict tokens for Android apps.")
                url.set("https://github.com/keplaris/geoiphub-sdk")
                licenses {
                    license {
                        name.set("The Apache License, Version 2.0")
                        url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                    }
                }
                developers {
                    developer {
                        id.set("geoiphub")
                        name.set("GeoIPHub")
                    }
                }
                scm {
                    url.set("https://github.com/keplaris/geoiphub-sdk")
                    connection.set("scm:git:https://github.com/keplaris/geoiphub-sdk.git")
                }
            }
        }
    }
    repositories {
        maven {
            name = "staging"
            url = uri(rootProject.layout.buildDirectory.dir("staging-repo"))
        }
    }
}

signing {
    val key = System.getenv("SIGNING_KEY")
    val password = System.getenv("SIGNING_PASSWORD")
    isRequired = key != null
    if (key != null) {
        useInMemoryPgpKeys(key, password)
        sign(publishing.publications)
    }
}
