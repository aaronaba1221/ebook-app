// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/** The import button used to call an empty lambda, so the document picker never opened. */
class ImportWiringTest {
    @Test fun libraryImportLaunchesTheDocumentPickerAndPersistsTheGrant() {
        val source = file("src/main/kotlin/app/ebook/MainActivity.kt").readText()
        assertFalse(source.contains("onImport = {}"))
        assertFalse(source.contains("onImport = { emptyList"))
        assertFalse(source.contains("importLauncher.launch(emptyList"))
        assertTrue(source.contains("ImportDocumentsContract"))
        assertTrue(source.contains("importLauncher.launch(true)"))
        assertTrue(source.contains("takePersistableUriPermission") || source.contains("ImportScheduler.enqueue"))
        assertTrue(source.contains("ReaderScreen"))
        assertTrue(source.contains("bookText"))
    }

    @Test fun importerPersistsTheUriAndDoesNotAskForBroadStorage() {
        val importer = file("src/main/kotlin/app/ebook/importing/DeviceBookImporter.kt").readText()
        assertTrue(importer.contains("takePersistableUriPermission"))
        assertTrue(importer.contains("SecurityException") || importer.contains("SafImportPolicy"))
        assertTrue(importer.contains("PdfTextProbeFactory"))
        assertTrue(importer.contains("pdf render begin"))
        assertTrue(importer.contains("CrashLog"))
        assertTrue(importer.contains("ImportMessages.PDF_NO_PAGES"))
        assertTrue(importer.contains("importing = true"))
        assertTrue(importer.contains("OcrPageRouter") || importer.contains("FlavorOcr.router"))
        assertFalse(importer.contains("MANAGE_EXTERNAL_STORAGE"))
        assertFalse(importer.contains("READ_EXTERNAL_STORAGE"))
        val manifest = file("src/main/AndroidManifest.xml").readText()
        assertFalse(manifest.contains("MANAGE_EXTERNAL_STORAGE"))
        assertFalse(manifest.contains("READ_EXTERNAL_STORAGE"))
        assertFalse(manifest.contains("WRITE_EXTERNAL_STORAGE"))
    }

    @Test fun pickerContractUsesOpenDocumentMimeListAndMultipleSelection() {
        val contract = file("src/main/kotlin/app/ebook/importing/ImportDocumentsContract.kt").readText()
        assertTrue(contract.contains("ACTION_OPEN_DOCUMENT") || contract.contains("ImportPickerSpec"))
        assertTrue(contract.contains("EXTRA_ALLOW_MULTIPLE"))
        assertTrue(contract.contains("FLAG_GRANT_PERSISTABLE_URI_PERMISSION"))
        assertTrue(contract.contains("FLAG_GRANT_READ_URI_PERMISSION"))
        assertFalse(contract.contains("READ_EXTERNAL_STORAGE"))
    }

    private fun file(relative: String): File {
        val candidates = listOf(File(relative), File("app", relative))
        return candidates.firstOrNull { it.isFile } ?: error("$relative not found from ${File(".").absolutePath}")
    }
}
