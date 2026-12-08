// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import app.ebook.core.model.BookFormat
import app.ebook.core.model.readsAsText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

/**
 * Every format the importer recognises opens one of the two readers that share
 * line highlight, the word mark, tap-a-word, and Play from the top of the current page.
 */
class FormatReaderTest {
    @ParameterizedTest
    @EnumSource(BookFormat::class)
    fun eachFormatUsesTheSharedSpeechHandlers(format: BookFormat) {
        val speech = ReaderRoute.speech(format)
        val surface = ReaderRoute.surface(format)
        assertEquals(format, speech.format)
        assertTrue(speech.lineHighlight, format.name)
        assertTrue(speech.wordMark, format.name)
        assertTrue(speech.tapWord, format.name)
        assertTrue(speech.playFromPageStart, format.name)
        if (format.readsAsText()) {
            assertEquals(ReaderSurface.READIUM_TEXT, surface)
            assertEquals("ReadiumEpub", speech.reader)
            assertTrue(ReaderRoute.opensNewReader(format, readiumFailed = false, hasEpubCopy = true))
            assertFalse(ReaderRoute.opensNewReader(format, readiumFailed = true, hasEpubCopy = true))
            assertFalse(ReaderRoute.opensNewReader(format, readiumFailed = false, hasEpubCopy = false))
        } else {
            assertEquals(ReaderSurface.FIXED_PAGE, surface)
            assertEquals("PageReader", speech.reader)
            assertFalse(ReaderRoute.opensNewReader(format, readiumFailed = false, hasEpubCopy = true))
        }
    }
}
