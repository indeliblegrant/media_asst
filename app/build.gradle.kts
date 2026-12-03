plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.pulpit.scripture"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.pulpit.scripture"
        minSdk = 24
        targetSdk = 34
        versionCode = 2
        versionName = "2.0"
        // Whisper needs a reasonably modern phone: 64-bit ARM only (almost every phone since 2017)
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    buildTypes {
        release { isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
        // the sherpa-onnx library may be built with a slightly newer Kotlin
        freeCompilerArgs += listOf("-Xskip-metadata-version-check")
    }
    buildFeatures { compose = true }
    packaging { jniLibs { useLegacyPackaging = true } }
    // Keep the big model files uncompressed so they load straight from the APK
    androidResources { noCompress += listOf("db", "onnx") }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.03")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.core:core-ktx:1.13.1")

    val room = "2.6.1"
    implementation("androidx.room:room-runtime:$room")
    implementation("androidx.room:room-ktx:$room")
    ksp("androidx.room:room-compiler:$room")

    // Offline speech (Whisper) via sherpa-onnx. The .aar is downloaded into app/libs by the build workflow.
    implementation(files("libs/sherpa-onnx-2.0.3.aar"))
}
