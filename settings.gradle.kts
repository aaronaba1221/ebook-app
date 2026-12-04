// SPDX-License-Identifier: GPL-3.0-or-later
pluginManagement {
    repositories {
        google()
        maven {
            name = "googleMavenCentralMirror"
            url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // Asked before Maven Central. A 429 from repo.maven.apache.org fails the resolve
        // instead of trying the next repository, so Readium has to be found here first.
        maven {
            name = "googleMavenCentralMirror"
            url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
        }
        mavenCentral()
        // No jitpack.io, no file or mavenLocal repositories (F-Droid builds the free flavor from source).
    }
}

rootProject.name = "ebook-reader"

include(":app")
include(":core:model")
include(":core:text")
include(":core:formats")
include(":ebookcodecs")
project(":ebookcodecs").projectDir = file("native/ebookcodecs")
include(":feature:library")
include(":feature:reader")
include(":feature:player")
include(":tts")
include(":tts:sherpa-native")
include(":ui:theme")

// Lens's OCR, brought in unchanged as the git submodule ./ocr (its own repo).
// Tesseract4Android is vendored and pruned in that tree (no nested submodule). Wiring copied from
// ocr/settings-snippet.gradle.kts. After cloning:  git submodule update --init
include(":ocr")
project(":ocr").projectDir = file("ocr")
include(":tesseract4android")
project(":tesseract4android").projectDir = file("ocr/native/tesseract4android")
