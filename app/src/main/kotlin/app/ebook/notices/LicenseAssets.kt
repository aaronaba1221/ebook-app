// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.notices

import java.io.File
import java.io.InputStream

/**
 * Loads the packaged copy of the repository [LICENSE][ASSET_NAME] file (L-G04) and extracts the
 * GPLv3 section 7 additional permission from it. The APK ships the file as an asset; JVM unit
 * tests read the same file from the test classpath (copied by the `copyLicenseAsset` task).
 */
object LicenseAssets {
    const val ASSET_NAME = "LICENSE"

    private const val SECTION_7_START = "Additional permission under GNU GPL version 3 section 7"
    private const val SECTION_7_END = "=========================================================================================================================="

    fun read(stream: InputStream): String = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }

    /**
     * The exact section 7 additional-permission body from [license], including the heading,
     * terminated by a single trailing newline.
     */
    fun section7Permission(license: String): String {
        val start = license.indexOf(SECTION_7_START)
        require(start >= 0) { "LICENSE is missing the section 7 additional permission" }
        val end = license.indexOf(SECTION_7_END, start)
        require(end > start) { "LICENSE section 7 permission is not terminated as expected" }
        return license.substring(start, end).trimEnd() + "\n"
    }

    /**
     * Classpath first (unit tests), then walk up from the working directory looking for the
     * repository `LICENSE`. Not used on device; the notices screen opens the APK asset instead.
     */
    fun fromClasspathOrRepo(): String {
        val fromClasspath = LicenseAssets::class.java.classLoader?.getResourceAsStream(ASSET_NAME)
            ?: Thread.currentThread().contextClassLoader?.getResourceAsStream(ASSET_NAME)
        if (fromClasspath != null) return read(fromClasspath)
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(8) {
            val candidate = File(dir, "LICENSE")
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile ?: return@repeat
        }
        error("Could not load bundled LICENSE from the classpath or the repository")
    }
}
