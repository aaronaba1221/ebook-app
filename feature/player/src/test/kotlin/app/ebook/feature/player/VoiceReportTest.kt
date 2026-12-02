// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class VoiceReportTest {
    @Test fun messageIncludesVersionBookAndSentence() {
        val text = VoiceReport.message("0.2.0", "Moby Dick", "Call me Ishmael.")
        assertTrue(text.contains("App version: 0.2.0"))
        assertTrue(text.contains("Book: Moby Dick"))
        assertTrue(text.contains("Sentence: Call me Ishmael."))
    }

    @Test fun blanksBecomePlaceholders() {
        val text = VoiceReport.message("", "  ", null)
        assertTrue(text.contains("App version: unknown"))
        assertTrue(text.contains("Book: (none)"))
        assertTrue(text.contains("Sentence: (none)"))
    }
}
