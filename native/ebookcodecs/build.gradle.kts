// SPDX-License-Identifier: GPL-3.0-or-later
// :ebookcodecs -- libmobi 0.12 (LGPL-3.0-or-later, USE_ENCRYPTION off) and DjVuLibre 3.5.27
// (GPL-2.0-or-later) built from the vendored sources. Owner accepted both on 2026-12-01.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "app.ebook.codecs"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) { minorApiLevel = libs.versions.compileSdkMinor.get().toInt() }
    }
    ndkVersion = libs.versions.ndk.get()
    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        val abis = providers.gradleProperty("ocr.abis").orElse("arm64-v8a,armeabi-v7a,x86_64,x86").get()
            .split(',').map { it.trim() }.filter { it.isNotEmpty() }
        ndk { abiFilters += abis }
        externalNativeBuild {
            cmake {
                arguments += listOf(
                    "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON",
                    "-DCMAKE_BUILD_TYPE=Release",
                )
            }
        }
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.31.6"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
