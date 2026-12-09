// SPDX-License-Identifier: GPL-3.0-or-later
// :app -- single activity, Compose, product flavors play | free (dimension "distribution", same as :ocr).
//   play: ML Kit (through :ocr's playImplementation) + an opt-in Crashlytics hook that is STUBBED (no Firebase dependency,
//         no google-services.json). Enabling real Crashlytics needs (1) the user's go-ahead, (2) a Firebase project and
//         (3) a wider GPLv3 section 7 permission: the finalized permission covers only the Firebase parts that ML Kit itself requires.
//   free: no com.google.android.gms, com.google.firebase, com.google.mlkit, and no PdfiumAndroid (io.legere / *pdfium*)
//         anywhere (F-Droid). Enforced by
//         :app:checkFreeClasspath (below) and scripts/check-free-apk.sh.
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val crashlyticsHook = providers.gradleProperty("crashlytics.enabled").orElse("false").get().toBoolean()

fun gitOutput(vararg args: String): String {
    val exec = providers.exec {
        commandLine(listOf("git") + args)
        workingDir(rootProject.projectDir)
        isIgnoreExitValue = true
    }
    val output = exec.standardOutput.asText.get()
    val error = exec.standardError.asText.get()
    val exit = exec.result.get().exitValue
    if (exit != 0) {
        throw GradleException(
            "git ${args.joinToString(" ")} exited $exit: ${error.ifBlank { output }.trim()}",
        )
    }
    return output
}

fun gitSha(): String {
    // Pull-request CI checks out the merge commit. The head sha is the one under test.
    val fromEnv = System.getenv("PR_HEAD_SHA")?.trim()?.filter { it.isLetterOrDigit() }?.take(12)
    if (!fromEnv.isNullOrBlank() && fromEnv.length >= 7) return fromEnv
    return gitOutput("rev-parse", "--short=12", "HEAD").trim().filter { it.isLetterOrDigit() }.ifBlank { "unknown" }
}

fun gitCommitCount(): Int {
    if (gitOutput("rev-parse", "--is-shallow-repository").trim() == "true") {
        gitOutput("fetch", "--unshallow", "origin")
    }
    val text = gitOutput("rev-list", "--count", "HEAD").trim()
    val count = text.toIntOrNull()
        ?: throw GradleException("git rev-list --count HEAD returned '$text'")
    if (count <= 1) {
        throw GradleException(
            "git rev-list --count HEAD returned $count. A shallow checkout cannot assign a monotonic versionCode. Use fetch-depth 0 or -PversionCodeOverride.",
        )
    }
    return count
}

fun appVersionCode(): Int {
    val override = providers.gradleProperty("versionCodeOverride").orNull?.toIntOrNull()
    if (override != null && override > 0) return override
    return gitCommitCount()
}

android {
    namespace = "app.ebook"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) { minorApiLevel = libs.versions.compileSdkMinor.get().toInt() }
    }

    // Same NDK as :tesseract4android (overridable the same way). Used here only to strip native debug symbols.
    ndkVersion = providers.gradleProperty("ocr.ndk.version").orElse(libs.versions.ndk).get()

    defaultConfig {
        applicationId = "app.ebook.reader"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = appVersionCode()
        versionName = "0.2.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "GIT_SHA", "\"${gitSha()}\"")
        buildConfigField("String", "MAPPING_ID", "\"${providers.gradleProperty("mappingId").orElse("none").get()}\"")
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("play") {
            dimension = "distribution"
            ndk {
                abiFilters += listOf("arm64-v8a", "x86_64")
            }
            // Opt-in crash reporting hook: present in play only, OFF unless built with -Pcrashlytics.enabled=true AND the
            // user opts in at runtime. Today it is a no-op stub either way.
            buildConfigField("boolean", "CRASH_REPORTING_AVAILABLE", crashlyticsHook.toString())
        }
        create("free") {
            dimension = "distribution"
            applicationIdSuffix = ".fdroid"
            buildConfigField("boolean", "CRASH_REPORTING_AVAILABLE", "false")
        }
    }

    // Upload-key signing for Play releases, read from environment variables ONLY (set by .github/workflows/release.yml
    // from the protected "release" environment's secrets). Never read from gradle.properties or local.properties, never
    // committed. If any variable is missing (local builds, ci.yml, F-Droid's buildserver) the release build stays unsigned.
    val uploadKeystore = providers.environmentVariable("UPLOAD_KEYSTORE_FILE").orNull
    val uploadStorePassword = providers.environmentVariable("UPLOAD_KEYSTORE_PASSWORD").orNull
    val uploadKeyAlias = providers.environmentVariable("UPLOAD_KEY_ALIAS").orNull
    val uploadKeyPassword = providers.environmentVariable("UPLOAD_KEY_PASSWORD").orNull
    val hasUploadKey = listOf(uploadKeystore, uploadStorePassword, uploadKeyAlias, uploadKeyPassword).all { !it.isNullOrEmpty() }
    if (hasUploadKey && uploadKeystore != null && uploadStorePassword != null &&
        uploadKeyAlias != null && uploadKeyPassword != null
    ) {
        signingConfigs {
            create("upload") {
                storeFile = file(uploadKeystore)
                storePassword = uploadStorePassword
                keyAlias = uploadKeyAlias
                keyPassword = uploadKeyPassword
                storeType = "PKCS12"
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfigs.findByName("upload")?.let { signingConfig = it }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // F-Droid: AGP otherwise adds an encrypted dependency-metadata block (0x504B4453) to the APK Signing Block when it
    // signs, which fdroidserver's scanner rejects (Gauge P1, 2026-11-27). Off for the AAB too, so Play and F-Droid
    // builds carry the same metadata (Play Console's SDK dependency insights are given up).
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    packaging {
        // 16 KB page sizes: keep native libraries uncompressed and page-aligned in the APK (AGP aligns them to 16 KB when
        // not using legacy packaging). The .so files themselves are linked with flexible page sizes (:tesseract4android
        // passes -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON). Checked by scripts/check-16kb.sh.
        jniLibs.useLegacyPackaging = false
    }

    // Candidate voice model.ort and g2p_en checkpoint20.npz: leave uncompressed so they can
    // be mapped from the APK. The library module sets the same list; the app packaging wins.
    androidResources {
        noCompress += listOf("ort", "onnx", "npz")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // Readium 3.4.0's AAR metadata requires this. The desugared library is Apache-2.0.
        isCoreLibraryDesugaringEnabled = true
    }

    testOptions { unitTests.all { it.useJUnitPlatform() } }

    lint {
        // Lint is part of the CI gate (lintPlayRelease / lintFreeRelease / lintRelease plus
        // scripts/check-lint-results.py). Fail this module's lint task on Error/Fatal as well.
        abortOnError = true
    }

}

// Zipflinger holds each stored APK entry in the heap. The two release packages both
// contain model.ort, so they must not run at the same time. Other work still uses
// org.gradle.workers.max.
tasks.configureEach {
    if (name == "packageFreeRelease") {
        mustRunAfter("packagePlayRelease")
    }
}

// BuildConfig.GIT_SHA is fixed when Gradle configures, so an incremental assemble
// can stamp an older commit. The asset is written at execution time from HEAD.
val gitShaDir = file("build/generated/gitSha")
val writeGitSha = tasks.register("writeGitSha") {
    outputs.file(gitShaDir.resolve("git-sha.txt"))
    outputs.upToDateWhen { false }
    doLast {
        val fromEnv = System.getenv("PR_HEAD_SHA")?.trim()?.filter { it.isLetterOrDigit() }?.take(12)
        val proc = ProcessBuilder("git", "rev-parse", "--short=12", "HEAD")
            .directory(rootDir)
            .redirectErrorStream(true)
            .start()
        val head = proc.inputStream.bufferedReader().readText().trim().filter { it.isLetterOrDigit() }
        proc.waitFor()
        val parents = ProcessBuilder("git", "rev-list", "--parents", "-n", "1", "HEAD")
            .directory(rootDir)
            .redirectErrorStream(true)
            .start()
        val parentLine = parents.inputStream.bufferedReader().readText().trim().split(Regex("\\s+"))
        parents.waitFor()
        val merge = parentLine.size > 2
        val sha = when {
            !fromEnv.isNullOrBlank() && fromEnv.length >= 7 -> fromEnv
            head.length >= 7 && merge -> "merge $head"
            head.length >= 7 -> head
            else -> "unknown"
        }
        gitShaDir.mkdirs()
        gitShaDir.resolve("git-sha.txt").writeText(sha)
    }
}
android.sourceSets.getByName("main").assets.srcDir(gitShaDir)
tasks.named("preBuild").configure { dependsOn(writeGitSha) }

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

// L-G04 / L-G01: copy the repo LICENSE, NOTICE, and upstream third-party licence texts into
// generated assets / unit-test resources so both APKs and JVM tests read the same files.
// Wired through the Variant API because AGP 9 rejects Provider paths on the old SourceSet.srcDir API.
abstract class CopyLicenseAssetTask : DefaultTask() {
    @get:InputFile
    abstract val licenseFile: RegularFileProperty

    @get:InputFile
    abstract val noticeFile: RegularFileProperty

    @get:InputFile
    abstract val apache20File: RegularFileProperty

    @get:InputFile
    abstract val leptonicaFile: RegularFileProperty

    @get:InputFile
    abstract val libpngFile: RegularFileProperty

    @get:InputFile
    abstract val libjpegReadmeFile: RegularFileProperty

    @get:InputFile
    abstract val sherpaOnnxLicenseFile: RegularFileProperty

    @get:InputFile
    abstract val onnxruntimeLicenseFile: RegularFileProperty

    @get:InputFile
    abstract val onnxruntimeThirdPartyNoticesFile: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    // Separate srcDir so unit-test Java-res packaging still sees LICENSE at the classpath root.
    // AGP's CompressJavaResTask omits a root-level LICENSE when the same srcDir also contains a
    // subdirectory (observed 2026-11-29: licenses/* was packaged, LICENSE was not).
    @get:OutputDirectory
    abstract val testLicenseRootDirectory: DirectoryProperty

    @TaskAction
    fun copy() {
        val dest = outputDirectory.get().asFile
        dest.mkdirs()
        val licenses = dest.resolve("licenses")
        licenses.mkdirs()
        fun copyRequired(src: RegularFileProperty, target: java.io.File) {
            val file = src.get().asFile
            check(file.isFile) { "Required licence source missing: ${file.path}" }
            file.copyTo(target, overwrite = true)
        }
        copyRequired(licenseFile, dest.resolve("LICENSE"))
        copyRequired(noticeFile, licenses.resolve("NOTICE"))
        copyRequired(apache20File, licenses.resolve("APACHE-2.0.txt"))
        copyRequired(leptonicaFile, licenses.resolve("LEPTONICA-BSD-2.txt"))
        copyRequired(libpngFile, licenses.resolve("LIBPNG.txt"))
        copyRequired(libjpegReadmeFile, licenses.resolve("LIBJPEG-IJG-README.txt"))
        copyRequired(sherpaOnnxLicenseFile, licenses.resolve("LICENSE.sherpa-onnx"))
        copyRequired(onnxruntimeLicenseFile, licenses.resolve("LICENSE.onnxruntime"))
        copyRequired(onnxruntimeThirdPartyNoticesFile, licenses.resolve("ThirdPartyNotices.onnxruntime.txt"))
        val testRoot = testLicenseRootDirectory.get().asFile
        testRoot.mkdirs()
        dest.resolve("LICENSE").copyTo(testRoot.resolve("LICENSE"), overwrite = true)
    }
}

val copyLicenseAsset = tasks.register<CopyLicenseAssetTask>("copyLicenseAsset") {
    group = "build"
    description = "Copy LICENSE, NOTICE, and third-party licence texts into generated APK assets and unit-test resources."
    val root = rootProject.layout.projectDirectory
    val t4aCpp = "ocr/third_party/Tesseract4Android/tesseract4android/src/main/cpp"
    licenseFile.set(root.file("LICENSE"))
    noticeFile.set(root.file("NOTICE"))
    apache20File.set(root.file("ocr/third_party/Tesseract4Android/LICENSE"))
    leptonicaFile.set(root.file("$t4aCpp/leptonica/src/leptonica-license.txt"))
    libpngFile.set(root.file("$t4aCpp/libpng/src/LICENSE"))
    libjpegReadmeFile.set(root.file("$t4aCpp/libjpeg/src/README"))
    val sherpaLicenses = "tts/sherpa-native/src/main/assets/licenses"
    sherpaOnnxLicenseFile.set(root.file("$sherpaLicenses/LICENSE.sherpa-onnx"))
    onnxruntimeLicenseFile.set(root.file("$sherpaLicenses/LICENSE.onnxruntime"))
    onnxruntimeThirdPartyNoticesFile.set(root.file("$sherpaLicenses/ThirdPartyNotices.onnxruntime.txt"))
    outputDirectory.set(layout.buildDirectory.dir("generated/licenseAsset"))
    testLicenseRootDirectory.set(layout.buildDirectory.dir("generated/licenseAssetTestRoot"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(
            copyLicenseAsset,
            CopyLicenseAssetTask::outputDirectory,
        )
    }
}

// JVM tests: a plain File path (not a Provider) so the old SourceSet API accepts it,
// with builtBy so tasks like compress*UnitTestJavaRes depend on the copy. Also
// depend explicitly: AGP's CompressJavaResTask did not always inherit builtBy.
// licenses/* is picked up through this srcDir. A root-level LICENSE is not: AGP's
// compressor omits it (observed 2026-11-29). Tests previously passed only because
// fromClasspathOrRepo() walked the repository filesystem. Add LICENSE to the Test
// task classpath directly so it is visible as the classpath-root resource "LICENSE".
android.sourceSets.getByName("test").resources.srcDir(
    files("build/generated/licenseAsset").builtBy(copyLicenseAsset),
)
tasks.configureEach {
    if (name.contains("UnitTest")) dependsOn(copyLicenseAsset)
}
// Add the dirs in doFirst: AGP overwrites the unit-test classpath during its own configuration.
tasks.withType<Test>().configureEach {
    dependsOn(copyLicenseAsset)
    doFirst {
        classpath = classpath.plus(
            files(
                layout.buildDirectory.dir("generated/licenseAsset").get().asFile,
                layout.buildDirectory.dir("generated/licenseAssetTestRoot").get().asFile,
            ),
        )
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:text"))
    implementation(project(":core:formats"))
    implementation(project(":ebookcodecs"))
    implementation(project(":feature:library"))
    implementation(project(":feature:reader"))
    implementation(project(":feature:player"))
    implementation(project(":tts"))
    implementation(project(":ui:theme"))
    implementation(project(":ocr")) // flavor-aware: play -> ML Kit + Tesseract, free -> Tesseract only
    // Play draws PDF pages with Pdfium. The free flavor keeps framework PdfRenderer and must not see this artifact.
    "playImplementation"(libs.ocr.pdfiumandroid)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.fragment.ktx)
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.datastore.preferences)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.leakcanary.android)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.androidx.datastore.preferences.core)
    testRuntimeOnly(libs.junit.platform.launcher)

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
}

// ---------------------------------------------------------------------------------------------------------------------
// F-Droid gate: fail if any free runtime classpath resolves a Google SDK. Positive control: the play graph must contain
// ML Kit, otherwise the check could not detect anything. Configuration-cache compatible (graph passed as a provider).
// ---------------------------------------------------------------------------------------------------------------------
abstract class CheckNoGoogleSdks : DefaultTask() {
    @get:Input abstract val forbiddenGroups: ListProperty<String>
    /** Module-name substrings banned in free regardless of group (PDFium wrappers: play-only, steering 2026-11-27). */
    @get:Input abstract val forbiddenNameParts: ListProperty<String>
    @get:Input abstract val freeGraphs: MapProperty<String, ResolvedComponentResult>
    @get:Input abstract val playControl: Property<ResolvedComponentResult>

    private fun modules(root: ResolvedComponentResult): Set<String> {
        val seen = mutableSetOf<ResolvedComponentResult>()
        val queue = ArrayDeque(listOf(root))
        val out = sortedSetOf<String>()
        while (queue.isNotEmpty()) {
            val c = queue.removeFirst()
            if (!seen.add(c)) continue
            c.moduleVersion?.let { out += "${it.group}:${it.name}:${it.version}" }
            c.dependencies.filterIsInstance<ResolvedDependencyResult>().forEach { queue += it.selected }
        }
        return out
    }

    private fun bad(mods: Set<String>) = mods.filter { m ->
        forbiddenGroups.get().any { g -> m.startsWith("$g:") || m.startsWith("$g.") } ||
            forbiddenNameParts.get().any { part -> m.split(':').getOrNull(1)?.contains(part, ignoreCase = true) == true }
    }

    @TaskAction fun check() {
        val control = bad(modules(playControl.get()))
        if (control.none { it.startsWith("com.google.mlkit") }) {
            throw GradleException("checkFreeClasspath: control failed, ML Kit not in playReleaseRuntimeClasspath; the check would be meaningless")
        }
        logger.lifecycle("ok  control: playReleaseRuntimeClasspath has ${control.size} Google SDK modules (check is sensitive)")
        val failures = mutableListOf<String>()
        freeGraphs.get().forEach { (name, root) ->
            val mods = modules(root)
            val b = bad(mods)
            if (b.isEmpty()) logger.lifecycle("ok  $name (${mods.size} modules, none from ${forbiddenGroups.get()})")
            else failures += "$name:\n    " + b.joinToString("\n    ")
        }
        if (failures.isNotEmpty()) throw GradleException("Forbidden SDKs in the free flavor (Google SDKs or PdfiumAndroid):\n" + failures.joinToString("\n"))
    }
}

fun graph(cfg: String) = configurations.named(cfg).flatMap { it.incoming.resolutionResult.rootComponent }

tasks.register<CheckNoGoogleSdks>("checkFreeClasspath") {
    group = "verification"
    description = "Fails if the free runtime classpath contains com.google.android.gms, com.google.firebase, com.google.mlkit, io.legere or any *pdfium* module."
    // io.legere (PdfiumAndroid) is PLAY-ONLY (decision relayed 2026-11-27 07:37 EST): the free flavor's PDF path is
    // PdfRenderer -> OCR (Lens, in the ocr repo).
    // datatransport and odml: ML Kit's transitive Google runtime (Gauge P3), banned like the SDKs that pull them in.
    forbiddenGroups.set(
        listOf("com.google.android.gms", "com.google.firebase", "com.google.mlkit", "com.google.android.datatransport", "com.google.android.odml", "io.legere"),
    )
    forbiddenNameParts.set(listOf("pdfium"))
    freeGraphs.put("freeDebugRuntimeClasspath", graph("freeDebugRuntimeClasspath"))
    freeGraphs.put("freeReleaseRuntimeClasspath", graph("freeReleaseRuntimeClasspath"))
    playControl.set(graph("playReleaseRuntimeClasspath"))
}
tasks.named("check") { dependsOn("checkFreeClasspath") }

tasks.register("checkReleaseVersionCode") {
    group = "verification"
    description = "Fails the release build when versionCode is missing or not greater than 2."
    doLast {
        val code = android.defaultConfig.versionCode
            ?: throw GradleException("versionCode is unset")
        println("versionCode=$code")
        if (code <= 2) {
            throw GradleException("versionCode $code must be greater than 2 (git rev-list --count HEAD, or -PversionCodeOverride)")
        }
    }
}
afterEvaluate {
    tasks.matching { it.name == "assemblePlayRelease" || it.name == "assembleFreeRelease" }.configureEach {
        dependsOn("checkReleaseVersionCode")
    }
    val unit = tasks.getByName("testPlayDebugUnitTest") as org.gradle.api.tasks.testing.Test
    tasks.register<org.gradle.api.tasks.testing.Test>("smokeTest") {
        group = "verification"
        description = "QA log and PDF play-start regression tests."
        testClassesDirs = unit.testClassesDirs
        classpath = unit.classpath
        dependsOn("compilePlayDebugKotlin", "compilePlayDebugUnitTestKotlin")
        useJUnitPlatform()
        filter {
            includeTestsMatching("app.ebook.qa.QaLogRegressionTest")
            includeTestsMatching("app.ebook.PlayStartRegressionTest")
            isFailOnNoMatchingTests = true
        }
    }
}
