// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.text

import app.ebook.core.model.TextRange
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SpokenDisplayMapTest {
    @Test fun aNumberHighlightsTheDigitsNotTheSpokenExpansion() {
        val display = "See 42 now."
        val map = SpokenDisplayMap.of(display)
        assertEquals("See forty-two now.", map.spoken)
        val spoken = map.spoken.indexOf("forty-two")
        val back = map.toDisplay(TextRange(spoken, spoken + "forty-two".length))
        assertEquals("42", display.substring(back.start, back.end))
    }

    @Test fun anAbbreviationHighlightsTheOriginalToken() {
        val display = "Ask Dr. Ada."
        val map = SpokenDisplayMap.of(display)
        assertEquals("Ask Doctor Ada.", map.spoken)
        val spoken = map.spoken.indexOf("Doctor")
        val back = map.toDisplay(TextRange(spoken, spoken + "Doctor".length))
        assertEquals("Dr.", display.substring(back.start, back.end))
    }

    @Test fun aDisplayOffsetLandsOnTheSpokenExpansion() {
        val display = "See 42 now."
        val map = SpokenDisplayMap.of(display)
        val digits = display.indexOf("42")
        val spoken = map.toSpoken(digits)
        assertEquals("forty-two", map.spoken.substring(spoken, spoken + "forty-two".length))
    }
}
