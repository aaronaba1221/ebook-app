// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.notices

import java.io.InputStream

/** Third-party licence texts packaged as APK assets (L-G01) under [licenses/]. */
data class PackagedLicenses(
    val notice: String,
    val apache20: String,
    val leptonicaBsd2: String,
    val libpng: String,
    val libjpegIjg: String,
    val sherpaOnnx: String,
    val onnxruntime: String,
    val onnxruntimeThirdPartyNotices: String,
)

/**
 * Loads the packaged repository [LICENSE][ASSET_NAME] file (L-G04) and the third-party licence
 * texts under [licenses/] (L-G01). The APK ships them as assets; JVM unit tests read the same
 * files from the test classpath (copied by the `copyLicenseAsset` task).
 */
object LicenseAssets {
    const val ASSET_NAME = "LICENSE"
    const val NOTICE_ASSET = "licenses/NOTICE"
    const val APACHE_20_ASSET = "licenses/APACHE-2.0.txt"
    const val LEPTONICA_ASSET = "licenses/LEPTONICA-BSD-2.txt"
    const val LIBPNG_ASSET = "licenses/LIBPNG.txt"
    const val LIBJPEG_ASSET = "licenses/LIBJPEG-IJG-README.txt"
    const val SHERPA_ONNX_ASSET = "licenses/LICENSE.sherpa-onnx"
    const val ONNXRUNTIME_ASSET = "licenses/LICENSE.onnxruntime"
    const val ONNXRUNTIME_THIRD_PARTY_ASSET = "licenses/ThirdPartyNotices.onnxruntime.txt"

    val ALL_ASSETS: List<String> = listOf(
        ASSET_NAME,
        NOTICE_ASSET,
        APACHE_20_ASSET,
        LEPTONICA_ASSET,
        LIBPNG_ASSET,
        LIBJPEG_ASSET,
        SHERPA_ONNX_ASSET,
        ONNXRUNTIME_ASSET,
        ONNXRUNTIME_THIRD_PARTY_ASSET,
    )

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

    /** Load every L-G01 packaged text through [open], which must throw if the named asset is missing. */
    fun packaged(open: (String) -> InputStream): PackagedLicenses = PackagedLicenses(
        notice = read(open(NOTICE_ASSET)),
        apache20 = read(open(APACHE_20_ASSET)),
        leptonicaBsd2 = read(open(LEPTONICA_ASSET)),
        libpng = read(open(LIBPNG_ASSET)),
        libjpegIjg = read(open(LIBJPEG_ASSET)),
        sherpaOnnx = read(open(SHERPA_ONNX_ASSET)),
        onnxruntime = read(open(ONNXRUNTIME_ASSET)),
        onnxruntimeThirdPartyNotices = read(open(ONNXRUNTIME_THIRD_PARTY_ASSET)),
    )
}
