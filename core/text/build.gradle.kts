// SPDX-License-Identifier: GPL-3.0-or-later
// :core:text -- plain Kotlin/JVM: speakable-text normalisation and sentence segmentation interfaces (TTS side).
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
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test { useJUnitPlatform() }

tasks.register<Test>("smokeTest") {
    group = "verification"
    description = "Display-to-spoken mapping tests."
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    useJUnitPlatform()
    filter {
        includeTestsMatching("app.ebook.core.text.SpokenDisplayRoundTripTest")
        isFailOnNoMatchingTests = true
    }
}
