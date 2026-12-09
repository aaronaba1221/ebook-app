// SPDX-License-Identifier: GPL-3.0-or-later
// :core:formats -- plain Kotlin/JVM ebook sniffing, DRM detection (no decryption), and EPUB conversion.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    api(project(":core:model"))
    implementation(libs.junrar)
    implementation(libs.jsoup)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    useJUnitPlatform()
    testLogging {
        events("passed", "failed")
        showStandardStreams = true
    }
}

tasks.register<Test>("smokeTest") {
    group = "verification"
    description = "Format-open and PDF narration regression tests."
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    useJUnitPlatform()
    filter {
        includeTestsMatching("app.ebook.core.formats.FormatOpenRegressionTest")
        includeTestsMatching("app.ebook.core.formats.PdfNarrationRegressionTest")
        isFailOnNoMatchingTests = true
    }
}
