// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook

import app.ebook.notices.LicenseAssets
import app.ebook.notices.LicenseTestAssets
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class NoticesTest {
    private val licenseText = LicenseTestAssets.license()
    private val packaged = LicenseTestAssets.packaged()
    private val notices = LicenseTestAssets.testNotices()
    private val text = notices.joinToString("\n") { it.component + " " + it.license + " " + it.text }

    @Test fun ijgAndLibpngAttributionsArePresent() {
        assertTrue(text.contains("based in part on the work of the Independent JPEG Group"))
        assertTrue(text.contains("PNG Reference Library Authors"))
    }

    @Test fun hifiTtsCcByAttributionIsPresent() {
        assertTrue(text.contains("en_US-hifi_tts_92-medium"))
        assertTrue(text.contains("CC BY 4.0"))
        assertTrue(text.contains("https://creativecommons.org/licenses/by/4.0/"))
    }

    @Test fun voiceStackNoticesArePresent() {
        assertTrue(text.contains("espeak-ng-generated pronunciation lexicon"))
        assertTrue(text.contains("exception E1"))
        assertTrue(text.contains("sherpa-onnx 2.0.3"))
        assertTrue(text.contains("ONNX Runtime 1.28.0"))
        assertTrue(text.contains("g2p_en"))
        assertTrue(text.contains("https://github.com/k2-fsa/sherpa-onnx"))
        assertTrue(text.contains("https://github.com/Kyubyong/g2p"))
    }

    @Test fun mlKitExceptionIsNoLongerMarkedDraft() {
        assertTrue(!text.contains("DRAFT, needs legal review"))
        assertTrue(text.contains("finalized as is by the copyright holder, 2026-11-29"))
    }

    @Test fun ebookReaderNoticeShowsTheFullPackagedLicense() {
        val ebook = notices.single { it.component == "Ebook Reader" }
        assertEquals(licenseText, ebook.text)
        assertTrue(ebook.text.contains("GNU GENERAL PUBLIC LICENSE"))
        assertTrue(ebook.text.contains("Additional permission under GNU GPL version 3 section 7"))
        assertTrue(ebook.text.contains("grant you additional permission to convey the resulting work."))
        // The short "See LICENSE." stub is no longer the whole notice text.
        assertTrue(ebook.text.length > 1000)
    }

    @Test fun section7PermissionExtractMatchesTheLicenseFile() {
        val extracted = LicenseAssets.section7Permission(licenseText)
        assertTrue(extracted.startsWith("Additional permission under GNU GPL version 3 section 7"))
        assertTrue(extracted.contains("grant you additional permission to convey the resulting work."))
        assertTrue(extracted.contains("You may remove this additional permission from your copy"))
        assertTrue(extracted.endsWith("\n"))
    }

    @Test fun packagedLicenceAssetsMatchUpstreamSources() {
        val pairs = listOf(
            LicenseAssets.ASSET_NAME to "LICENSE",
            LicenseAssets.NOTICE_ASSET to "NOTICE",
            LicenseAssets.APACHE_20_ASSET to "ocr/third_party/Tesseract4Android/LICENSE",
            LicenseAssets.LEPTONICA_ASSET to
                "ocr/third_party/Tesseract4Android/tesseract4android/src/main/cpp/leptonica/src/leptonica-license.txt",
            LicenseAssets.LIBPNG_ASSET to
                "ocr/third_party/Tesseract4Android/tesseract4android/src/main/cpp/libpng/src/LICENSE",
            LicenseAssets.LIBJPEG_ASSET to
                "ocr/third_party/Tesseract4Android/tesseract4android/src/main/cpp/libjpeg/src/README",
            LicenseAssets.SHERPA_ONNX_ASSET to
                "tts/sherpa-native/src/main/assets/licenses/LICENSE.sherpa-onnx",
            LicenseAssets.ONNXRUNTIME_ASSET to
                "tts/sherpa-native/src/main/assets/licenses/LICENSE.onnxruntime",
            LicenseAssets.ONNXRUNTIME_THIRD_PARTY_ASSET to
                "tts/sherpa-native/src/main/assets/licenses/ThirdPartyNotices.onnxruntime.txt",
        )
        for ((asset, relative) in pairs) {
            val packagedBytes = LicenseTestAssets.require(asset).toByteArray(Charsets.UTF_8)
            val upstream = LicenseTestAssets.repoFile(relative).readBytes()
            assertEquals(upstream.toList(), packagedBytes.toList(), "packaged $asset must be byte-identical to $relative")
        }
    }

    @Test fun inAppNoticesShowPackagedThirdPartyLicenceTexts() {
        assertFalse(text.contains("See the NOTICE file."))
        val apache = notices.single { it.component == "Tesseract4Android 4.9.0 and Tesseract 5.5.1" }
        assertEquals(packaged.apache20, apache.text)
        assertTrue(apache.text.contains("Apache License"))
        assertTrue(apache.text.contains("Version 2.0, January 2004"))
        val leptonica = notices.single { it.component == "Leptonica 1.85.0 (in Tesseract4Android)" }
        assertEquals(packaged.leptonicaBsd2, leptonica.text)
        assertTrue(leptonica.text.contains("Copyright (C) 2001-2020 Leptonica"))
        assertTrue(leptonica.text.contains("Redistribution and use in source and binary forms"))
        assertTrue(leptonica.text.contains("Redistributions in binary form must reproduce the above"))
        val notice = notices.single { it.component == "NOTICE (third-party attributions)" }
        assertEquals(packaged.notice, notice.text)
        val libpng = notices.single { it.component.contains("libpng") }
        assertEquals(packaged.libpng, libpng.text)
        val libjpeg = notices.single { it.component.contains("libjpeg") }
        assertTrue(libjpeg.text.startsWith(app.ebook.notices.Notices.IJG_LINE))
        assertTrue(libjpeg.text.contains(packaged.libjpegIjg))
        val sherpa = notices.single { it.component.startsWith("sherpa-onnx 2.0.3") }
        assertTrue(sherpa.text.contains(packaged.sherpaOnnx))
        val ort = notices.single { it.component.startsWith("ONNX Runtime 1.28.0") }
        assertTrue(ort.text.contains(packaged.onnxruntime))
        assertTrue(ort.text.contains(packaged.onnxruntimeThirdPartyNotices))
        assertTrue(ort.text.contains("Copyright (c) Microsoft Corporation"))
    }

    @Test fun missingClasspathAssetFailsTheTest() {
        val ex = assertThrows<IllegalStateException> {
            LicenseTestAssets.require("licenses/DOES-NOT-EXIST.txt")
        }
        assertTrue(ex.message!!.contains("licenses/DOES-NOT-EXIST.txt"))
        assertTrue(ex.message!!.contains("missing from classpath"))
    }

    @Test fun lG01MapListsEveryPackagedAsset() {
        val map = LicenseTestAssets.repoFile("scripts/l-g01-map.json").readText()
        for (asset in LicenseAssets.ALL_ASSETS) {
            assertTrue(map.contains("\"" + asset + "\""), "l-g01-map.json must list asset $asset")
        }
    }

    @Test fun lG01MapListsEveryOnScreenNotice() {
        val map = LicenseTestAssets.repoFile("scripts/l-g01-map.json").readText()
        for (notice in notices) {
            assertTrue(
                map.contains("\"component\": \"" + notice.component + "\""),
                "l-g01-map.json must list notices-screen component ${notice.component}",
            )
        }
    }

}
