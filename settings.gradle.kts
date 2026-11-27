// SPDX-License-Identifier: GPL-3.0-or-later
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // No jitpack.io, no file or mavenLocal repositories (F-Droid builds the free flavor from source).
    }
}

rootProject.name = "ebook-reader"

include(":app")
include(":core:model")
include(":core:text")
include(":feature:library")
include(":feature:reader")
include(":feature:player")
include(":tts")
include(":ui:theme")

// Lens's OCR, brought in unchanged as the git submodule ./ocr (its own repo, with the nested submodule
// third_party/Tesseract4Android pinned to 4.9.0). Wiring copied from ocr/settings-snippet.gradle.kts.
// After cloning:  git submodule update --init --recursive
include(":ocr")
project(":ocr").projectDir = file("ocr")
include(":tesseract4android")
project(":tesseract4android").projectDir = file("ocr/native/tesseract4android")
