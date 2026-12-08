// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.importing

import android.content.Context
import app.ebook.ocr.OcrEngine
import app.ebook.ocr.flavor.FlavorOcr
import app.ebook.ocr.tesseract.AssetOpener
import java.io.File

/** Free OCR engines: Tesseract only. ML Kit and Pdfium are not on this classpath. */
object FlavorPdfOcr {
    fun engines(context: Context): List<OcrEngine> {
        TessdataSeed.install(context)
        val dataPath = File(context.filesDir, "ocr-tess")
        val assets = AssetOpener { path -> context.assets.open(path) }
        return FlavorOcr.engines(dataPath, assets)
    }
}
