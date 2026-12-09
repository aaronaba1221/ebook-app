// SPDX-License-Identifier: GPL-3.0-or-later
// :feature:reader -- Reader: Readium navigator host, TOC, search, highlights. Stub screen (no art in the reader, per Pixel/Wren).
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "app.ebook.feature.reader"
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
        isCoreLibraryDesugaringEnabled = true
    }
    testOptions { unitTests.all { it.useJUnitPlatform() } }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        optIn.add("org.readium.r2.shared.ExperimentalReadiumApi")
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:formats"))
    // Readium Kotlin Toolkit 3.4.0 (BSD-3-Clause) from Maven Central.
    // shared + streamer + navigator only. No readium-lcp, no Pdfium adapter, no JitPack.
    // Koi's old support-v4 is excluded; the streamer POM already excludes it too.
    implementation(libs.readium.navigator)
    implementation(libs.readium.streamer) {
        exclude(group = "com.android.support")
    }
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    implementation(project(":ui:theme"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

afterEvaluate {
    val unit = tasks.getByName("testDebugUnitTest") as org.gradle.api.tasks.testing.Test
    tasks.register<org.gradle.api.tasks.testing.Test>("smokeTest") {
        group = "verification"
        description = "Standing product-rule regression tests."
        testClassesDirs = unit.testClassesDirs
        classpath = unit.classpath
        dependsOn("compileDebugKotlin", "compileDebugUnitTestKotlin")
        useJUnitPlatform()
        filter {
            includeTestsMatching("app.ebook.feature.reader.StandingRulesTest")
            isFailOnNoMatchingTests = true
        }
    }
}
