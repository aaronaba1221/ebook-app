// SPDX-License-Identifier: GPL-3.0-or-later
// :tts -- engine-neutral read-aloud API plus engines: owner voice (candidate, sherpa-onnx),
// Kokoro (stub), system TextToSpeech.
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
    // Keep the candidate ORT model and g2p weights uncompressed so sherpa / the
    // npz reader can map them from the APK.
    androidResources {
        noCompress += listOf("ort", "onnx", "npz")
    }
    testOptions { unitTests.all { it.useJUnitPlatform() } }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

val syncCandidateVoice by tasks.registering(Exec::class) {
    group = "voice"
    description = "Copy sha256-pinned model.ort into tts assets (not committed)."
    workingDir = rootProject.projectDir
    commandLine("bash", "scripts/sync-voice-model.sh")
    // The script exits 0 when the model is missing and optional, 1 on a sha mismatch.
    isIgnoreExitValue = false
    onlyIf {
        val dest = file("src/main/assets/voice/candidate/model.ort")
        !dest.isFile
    }
    doLast {
        val dest = file("src/main/assets/voice/candidate/model.ort")
        if (!dest.isFile) {
            logger.lifecycle(
                "syncCandidateVoice: model.ort not installed. " +
                    "Unit tests still run. CI, the release workflow and the F-Droid prebuild " +
                    "call scripts/sync-voice-model.sh, which fetches the sha-pinned URL in " +
                    "scripts/voice-model-pin.env when it is hosted, and otherwise continues " +
                    "without the model.",
            )
        }
    }
}

// Not hooked to preBuild: local unit tests must not require the 64 MB file or a network fetch.
// Public/CI release builds run scripts/sync-voice-model.sh before assemble.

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
