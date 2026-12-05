import java.util.Properties

plugins {
    id("com.android.application")
    kotlin("plugin.compose")
    kotlin("plugin.serialization")
    id("com.google.devtools.ksp")
}

val releaseVersion = Properties().apply {
    rootProject.file("release/version.properties").inputStream().use { load(it) }
}
val apkVersion = releaseVersion.getProperty("versionName")
val apkCode = releaseVersion.getProperty("versionCode").toInt()
val lastPublishedCode = releaseVersion.getProperty("lastPublishedCode").toInt()
require(apkVersion.matches(Regex("[0-9]+\\.[0-9]+\\.[0-9]+"))) { "Use an x.y.z release version." }
require(lastPublishedCode >= 0 && apkCode in 1..2_100_000_000 && apkCode >= lastPublishedCode) {
    "Invalid release versionCode baseline."
}

android {
    namespace = "com.pilllog.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.pilllog.app"
        minSdk = 26
        targetSdk = 37
        versionCode = apkCode
        versionName = apkVersion
        resourceConfigurations += listOf("en", "ru")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    val localDebugKey = rootProject.file(".toolchain/debug.keystore")
    if (localDebugKey.isFile) {
        signingConfigs.getByName("debug").storeFile = localDebugKey
    }

    buildTypes {
        release {
            // The local release script signs the unsigned build with an external key.
            signingConfig = null
        }
    }

    sourceSets.getByName("main").assets.srcDir(rootProject.file("licenses"))
    sourceSets.getByName("androidTest").assets.srcDir("$projectDir/schemas")

    buildFeatures { compose = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.room:room-runtime:2.8.3")
    implementation("androidx.room:room-ktx:2.8.3")
    ksp("androidx.room:room-compiler:2.8.3")
    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation("androidx.biometric:biometric:1.4.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")

    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.room:room-testing:2.8.3")
}
