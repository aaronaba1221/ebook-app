// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AcceptedFileTypesTest {
    @Test fun everyPickerExtensionIsClassified() {
        assertEquals(ImportPickerSpec.extensions.toSet(), AcceptedFileTypes.classifiedExtensions().toSet())
    }

    @Test fun loadedCodecsListEveryPickerExtensionOnce() {
        val catalog = AcceptedFileTypes.catalog(djvuLoaded = true, huffLoaded = true)
        val shown = catalog.groups.flatMap { it.extensions }
        assertEquals(ImportPickerSpec.extensions, shown)
        assertTrue(catalog.groups.any { it.line.contains("HUFF/CDIC") })
        assertTrue(catalog.groups.any { it.line.contains(".zip that contains a .fb2") })
        assertTrue(catalog.notOpened.contains("Adobe ADEPT"))
        assertTrue(catalog.notOpened.contains("Readium LCP"))
        assertTrue(catalog.notOpened.contains("Kindle DRM"))
        assertTrue(catalog.notOpened.contains("KFX"))
        assertTrue(catalog.notOpened.contains("Topaz"))
        assertTrue(catalog.notOpened.contains("password-protected CBR"))
        assertTrue(catalog.notOpened.contains("old .doc"))
        assertEquals(AcceptedFileTypes.LEAD_IN, catalog.leadIn)
    }

    @Test fun missingDjvuAndHuffAreNotDescribedAsSupported() {
        val catalog = AcceptedFileTypes.catalog(djvuLoaded = false, huffLoaded = false)
        val shown = catalog.groups.flatMap { it.extensions }
        assertFalse(shown.contains("djvu"))
        assertFalse(shown.contains("djv"))
        assertTrue(shown.contains("mobi"))
        assertTrue(shown.contains("azw3"))
        val text = catalog.groups.joinToString(" ") { it.line }
        assertFalse(text.contains("DjVu"))
        assertFalse(text.contains("HUFF"))
        assertEquals(ImportPickerSpec.extensions.filter { it != "djvu" && it != "djv" }, shown)
    }
}
