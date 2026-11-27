// SPDX-License-Identifier: GPL-3.0-or-later
// :ui:theme -- Pixel's six art themes (assets/themes/<slug>/, copied from /workspace/ebook-app/ui/themes v4; the
// _v3_recolours set is NOT shipped), M3 colour schemes seeded with TonalSpot, and the theme picker shell.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "app.ebook.ui.theme"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) { minorApiLevel = libs.versions.compileSdkMinor.get().toInt() }
    }
    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    buildTypes {
        // Feature flag "art_themes" (PICKER_SPEC_v3 section 7): art on in debug, off in release until QA signs off.
        getByName("debug") { buildConfigField("boolean", "ART_THEMES_DEFAULT", "true") }
        getByName("release") { buildConfigField("boolean", "ART_THEMES_DEFAULT", "false") }
    }
    androidResources { noCompress += "webp" }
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
    implementation(platform(libs.androidx.compose.bom))
    api(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.material.color.utilities)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}
