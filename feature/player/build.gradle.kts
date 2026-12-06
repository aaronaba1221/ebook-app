// SPDX-License-Identifier: GPL-3.0-or-later
// :feature:player -- Player: Media3 MediaSessionService (mediaPlayback FGS), sentence queue, word highlight sync. Stub screen.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "app.ebook.feature.player"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) { minorApiLevel = libs.versions.compileSdkMinor.get().toInt() }
    }
    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions { unitTests.all { it.useJUnitPlatform() } }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        // SimpleBasePlayer is @UnstableApi in Media3 1.11.1 (checked against the AAR).
        optIn.add("androidx.media3.common.util.UnstableApi")
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:text"))
    implementation(project(":tts"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(project(":core:formats"))
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.datastore.preferences.core)
}

afterEvaluate {
    val unit = tasks.getByName("testDebugUnitTest") as org.gradle.api.tasks.testing.Test
    tasks.register<org.gradle.api.tasks.testing.Test>("smokeTest") {
        group = "verification"
        description = "PDF sentence-index regression tests."
        testClassesDirs = unit.testClassesDirs
        classpath = unit.classpath
        dependsOn("compileDebugKotlin", "compileDebugUnitTestKotlin")
        useJUnitPlatform()
        filter {
            includeTestsMatching("app.ebook.feature.player.PdfSentenceIndexRegressionTest")
            isFailOnNoMatchingTests = true
        }
    }
}
