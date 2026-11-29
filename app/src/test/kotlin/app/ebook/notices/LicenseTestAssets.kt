// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.notices

import java.io.File

/**
 * Test-only loaders for the packaged licence assets. There is no filesystem fallback: a missing
 * classpath resource fails the test, so a broken `copyLicenseAsset` wiring cannot silently pass.
 */
object LicenseTestAssets {
    fun require(name: String): String {
        val stream = LicenseAssets::class.java.classLoader?.getResourceAsStream(name)
            ?: Thread.currentThread().contextClassLoader?.getResourceAsStream(name)
            ?: error("Required test resource missing from classpath: $name (is copyLicenseAsset wired?)")
        return LicenseAssets.read(stream)
    }

    fun license(): String = require(LicenseAssets.ASSET_NAME)

    fun packaged(): PackagedLicenses = LicenseAssets.packaged { name ->
        LicenseAssets::class.java.classLoader?.getResourceAsStream(name)
            ?: Thread.currentThread().contextClassLoader?.getResourceAsStream(name)
            ?: error("Required test resource missing from classpath: $name (is copyLicenseAsset wired?)")
    }

    fun testNotices(): List<Notice> = Notices.all(license(), packaged())

    /** Resolve a path from the app repository root. Fails if the file is not there. */
    fun repoFile(relative: String): File {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(8) {
            val marker = File(dir, "LICENSE")
            val candidate = File(dir, relative)
            if (marker.isFile && candidate.isFile) return candidate
            dir = dir.parentFile ?: return@repeat
        }
        error("Required upstream licence file not found in the repository: $relative")
    }
}
