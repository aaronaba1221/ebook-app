// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.importing

import android.content.Context
import android.util.Log
import app.ebook.ocr.tesseract.TessData
import java.io.File

/**
 * Copies bundled eng.traineddata into the Tesseract data directory before OCR.
 * [app.ebook.ocr.tesseract.TessDataInstaller] publishes that file with renameTo, which
 * Android rejects when a second install is already moving the same temp file. A copy
 * here, with the checksum sidecar, makes the installer treat the model as already present.
 */
object TessdataSeed {
    fun install(context: Context) {
        val spec = TessData.ENG_FAST
        val dir = File(context.filesDir, "ocr-tess/tessdata")
        if (!dir.isDirectory && !dir.mkdirs()) {
            Log.w("EbookTts", "ocr-seed cannot create ${dir.path}")
            return
        }
        val target = File(dir, "${spec.tessLang}.traineddata")
        val sidecar = File(dir, "${spec.tessLang}.traineddata.sha256")
        if (target.isFile && target.length() == spec.sizeBytes &&
            sidecar.isFile && sidecar.readText().trim() == spec.sha256
        ) {
            return
        }
        val tmp = File(dir, "${spec.tessLang}.traineddata.seed")
        try {
            context.assets.open(spec.assetPath).use { input ->
                tmp.outputStream().use { input.copyTo(it) }
            }
        } catch (error: Exception) {
            tmp.delete()
            Log.w("EbookTts", "ocr-seed read ${error.javaClass.simpleName} ${error.message}")
            return
        }
        if (target.exists() && !target.delete()) {
            Log.w("EbookTts", "ocr-seed cannot replace ${target.path}")
            tmp.delete()
            return
        }
        if (!tmp.renameTo(target)) {
            tmp.inputStream().use { input -> target.outputStream().use { input.copyTo(it) } }
            tmp.delete()
        }
        if (!target.isFile || target.length() <= 0L) {
            Log.w("EbookTts", "ocr-seed empty ${target.path}")
            return
        }
        sidecar.writeText(spec.sha256 + "\n")
        Log.i("EbookTts", "ocr-seed bytes=${target.length()}")
    }
}
