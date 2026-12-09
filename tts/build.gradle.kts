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
    // The script requires VOICE_MODEL=required|none (no default). required exits 1
    // if the fetch or sha check fails; none exits 1 if model.ort is already present.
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
                    "Unit tests still run. Set VOICE_MODEL=required to fetch the sha-pinned " +
                    "URL or API asset in scripts/voice-model-pin.env, or VOICE_MODEL=none to " +
                    "package without the model. There is no default and no local-path fallback.",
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
    // DataStore for the bundled-voice on/off and deleted flags, shared with the system TTS service.
    implementation(libs.androidx.datastore.preferences)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.androidx.datastore.preferences.core)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.kotlinx.coroutines.test)
}

afterEvaluate {
    val unit = tasks.getByName("testDebugUnitTest") as org.gradle.api.tasks.testing.Test
    tasks.register<org.gradle.api.tasks.testing.Test>("smokeTest") {
        group = "verification"
        description = "Highlight sync regression tests."
        testClassesDirs = unit.testClassesDirs
        classpath = unit.classpath
        dependsOn("compileDebugKotlin", "compileDebugUnitTestKotlin")
        useJUnitPlatform()
        filter {
            includeTestsMatching("app.ebook.tts.playback.HighlightSyncRegressionTest")
            isFailOnNoMatchingTests = true
        }
    }
}
