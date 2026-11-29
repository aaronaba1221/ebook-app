// SPDX-License-Identifier: GPL-3.0-or-later
// :tts -- engine-neutral read-aloud API plus engines: owner voice (sherpa-onnx, stub), Kokoro (stub), system TextToSpeech.
// No flavors: nothing here is a Google SDK (android.speech.tts is part of the Android framework).
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "app.ebook.tts"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) { minorApiLevel = libs.versions.compileSdkMinor.get().toInt() }
    }
    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions { unitTests.all { it.useJUnitPlatform() } }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    api(project(":core:text"))
    api(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    // sherpa-onnx v2.0.3 + ORT 1.28.0, both built from source (third_party/sherpa-android-build).
    // Apache-2.0 / MIT. The .so files are not committed; CI and F-Droid run build.sh first.
    implementation(project(":tts:sherpa-native"))

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.kotlinx.coroutines.test)
}
