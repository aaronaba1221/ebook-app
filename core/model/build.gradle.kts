// SPDX-License-Identifier: GPL-3.0-or-later
// :core:model -- plain Kotlin/JVM, no Android dependencies (fast JVM tests, shareable by every module).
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
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test { useJUnitPlatform() }

tasks.register<Test>("smokeTest") {
    group = "verification"
    description = "On-screen locator regression tests."
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    useJUnitPlatform()
    filter {
        includeTestsMatching("app.ebook.core.model.OnScreenLocatorRegressionTest")
        isFailOnNoMatchingTests = true
    }
}
