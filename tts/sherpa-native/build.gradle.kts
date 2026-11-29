// SPDX-License-Identifier: GPL-3.0-or-later
// :tts:sherpa-native -- sherpa-onnx v2.0.3 JNI + ONNX Runtime 1.28.0 (minimal, reduced ops),
// both built FROM SOURCE by third_party/sherpa-android-build/build.sh. The Kotlin API (Tts.kt)
// is vendored unchanged from sherpa-onnx v2.0.3 (Apache-2.0). The .so files are not committed;
// F-Droid / CI build them in the `build:` / CI step and this module packages them.
import java.io.File
import java.security.MessageDigest

plugins { alias(libs.plugins.android.library) }

android {
    namespace = "com.k2fsa.sherpa.onnx"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }
    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        consumerProguardFiles("consumer-rules.pro")
    }
    packaging { jniLibs.useLegacyPackaging = false }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

// Locate artifacts/minimal (jniLibs/<abi>/*.so) produced by build.sh, verify the expected
// sha256, and copy into this module's generated jniLibs so AGP packages them.
abstract class SyncSherpaNativeJni : DefaultTask() {
    @get:InputFile
    abstract val expectedShas: RegularFileProperty

    @get:Input
    abstract val artifactCandidates: ListProperty<String>

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun sync() {
        val srcRoot = artifactCandidates.get().map { File(it) }.firstOrNull { dir ->
            dir.resolve("jniLibs/arm64-v8a/libsherpa-onnx-jni.so").isFile
        } ?: error(
            "sherpa-onnx native artifacts not found. Build them with:\n" +
                "  ANDROID_SDK=... JOBS=2 third_party/sherpa-android-build/build.sh --abi arm64-v8a --abi x86_64\n" +
                "or set sherpa.native.artifactsDir / SHERPA_ANDROID_BUILD to the artifacts/minimal directory.\n" +
                "Looked in:\n  " + artifactCandidates.get().joinToString("\n  "),
        )
        val src = srcRoot.resolve("jniLibs")
        val dest = outputDirectory.get().asFile
        dest.deleteRecursively()
        dest.mkdirs()
        val expected = expectedShas.get().asFile.readLines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .associate { line ->
                val parts = line.split(Regex("\\s+"))
                check(parts.size == 2) { "bad expected-shas line: $line" }
                parts[0] to parts[1]
            }
        check(expected.isNotEmpty()) { "expected-shas.txt is empty" }
        val digest = MessageDigest.getInstance("SHA-256")
        for ((rel, want) in expected) {
            val so = src.resolve(rel)
            check(so.isFile) { "missing $rel under $src" }
            digest.reset()
            so.inputStream().use { input ->
                val buf = ByteArray(1024 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    digest.update(buf, 0, n)
                }
            }
            val got = digest.digest().joinToString("") { b: Byte -> "%02x".format(b) }
            check(got == want) { "sha256 mismatch for $rel: expected $want, got $got" }
            val out = dest.resolve(rel)
            out.parentFile.mkdirs()
            so.copyTo(out, overwrite = true)
        }
        logger.lifecycle("syncSherpaNativeJni: ${expected.size} libraries verified and copied from $src")
    }
}

val syncSherpaNativeJni = tasks.register<SyncSherpaNativeJni>("syncSherpaNativeJni") {
    group = "build"
    description = "Copy sha256-verified sherpa-onnx / ORT .so files into generated jniLibs."
    expectedShas.set(layout.projectDirectory.file("expected-shas.txt"))
    val prop = providers.gradleProperty("sherpa.native.artifactsDir").orNull
    val env = providers.environmentVariable("SHERPA_ANDROID_BUILD").orNull
    artifactCandidates.set(
        listOfNotNull(
            prop,
            env?.let { "$it/artifacts/minimal" },
            rootProject.layout.projectDirectory.dir("third_party/sherpa-android-build/artifacts/minimal").asFile.path,
            "/workspace/voice-training/echo/sherpa-android-build/artifacts/minimal",
        ),
    )
    outputDirectory.set(layout.buildDirectory.dir("sherpa-native/jniLibs"))
}

android {
    sourceSets.getByName("main") {
        // AGP 9: directories (not the deprecated srcDir). The directory is filled by syncSherpaNativeJni.
        jniLibs.directories += "build/sherpa-native/jniLibs"
    }
}

tasks.configureEach {
    if (name.contains("JniLib") || name.contains("jniLib") || name.contains("MergeNative")) {
        dependsOn(syncSherpaNativeJni)
    }
}
tasks.matching { it.name.startsWith("merge") || it.name.startsWith("package") }.configureEach {
    if ((name.contains("Release") || name.contains("Debug")) && name.contains("Jni") || name.startsWith("package")) {
        dependsOn(syncSherpaNativeJni)
    }
}
