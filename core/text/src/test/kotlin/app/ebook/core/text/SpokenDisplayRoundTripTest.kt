// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.text

import app.ebook.core.model.TextRange
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * The pill and a word tap both use this map. A spoken offset has to land on the
 * display token it came from, and a display offset has to land on the spoken form.
 */
class SpokenDisplayRoundTripTest {
    private val normalizer = BasicSpeakableTextNormalizer()

    @Test fun normalisationDropsSoftHyphensAndCollapsesWhitespace() {
        // WHY: the voice must not speak a soft hyphen or a run of spaces, and the highlight still has to cover the printed word.
        val display = "  won\u00ADder\u200Bful\u00A0\n  day. "
        val map = SpokenDisplayMap.of(display)
        assertEquals("wonderful day.", map.spoken)
        val word = map.spoken.indexOf("wonderful")
        val back = map.toDisplay(TextRange(word, word + "wonderful".length))
        assertEquals("won\u00ADder\u200Bful", display.substring(back.start, back.end))
        assertEquals(word, map.toSpoken(display.indexOf("won")))
    }

    @Test fun abbreviationsAndNumbersExpandWithoutWalkingIntoTheNextWord() {
        // WHY: "Dr." and "42" are spoken as words, but the pill and a tap stay on the printed token.
        val display = "Ask Dr. Ada for 42 of 7 and 100 items, Mrs. Smith."
        val map = SpokenDisplayMap.of(display)
        assertEquals("Ask Doctor Ada for forty-two of seven and one hundred items, Missus Smith.", map.spoken)
        assertToken(display, map, "Dr.", "Doctor")
        assertToken(display, map, "42", "forty-two")
        assertToken(display, map, "7", "seven")
        assertToken(display, map, "100", "one hundred")
        assertToken(display, map, "Mrs.", "Missus")
        assertToken("Mr. Ms. Prof. St. 0 13.", SpokenDisplayMap.of("Mr. Ms. Prof. St. 0 13."), "Mr.", "Mister")
        val fourDigits = SpokenDisplayMap.of("Year 1000.")
        assertEquals("Year 1000.", fourDigits.spoken)
        assertToken("Year 1000.", fourDigits, "1000", "1000")
    }

    @Test fun ligaturesRtlAndCjkRoundTripAsUtf16() {
        // WHY: those scripts are kept as written. Digits expand only as their own token, so a CJK run is not rewritten.
        assertIdentity("The ﬁle is ﬁne.")
        assertIdentity("cafe\u0301")
        assertIdentity("مرحبا بالعالم")
        assertIdentity("第3章")
        val spaced = "第 3 章"
        val map = SpokenDisplayMap.of(spaced)
        assertEquals("第 three 章", map.spoken)
        assertToken(spaced, map, "3", "three")
        val rtlNumber = "ראה 42 עכשיו"
        val rtl = SpokenDisplayMap.of(rtlNumber)
        assertTrue(rtl.spoken.contains("forty-two"))
        assertToken(rtlNumber, rtl, "42", "forty-two")
        assertTrue(rtl.spoken.contains("ראה"))
        assertTrue(rtl.spoken.contains("עכשיו"))
    }

    @Test fun displayAndSpokenOffsetsRoundTrip() {
        // WHY: tap-to-word and the moving pill convert a display offset to speech and a spoken offset back to the page.
        for (display in listOf("Hello world.", "cafe\u0301 shop", "مرحبا بالعالم", "第3章", "The ﬁle.", "A b c")) {
            assertIdentity(display)
        }
        val display = "See 42 now. Ask Dr. Ada."
        val map = SpokenDisplayMap.of(display)
        var spoken = 0
        while (spoken < map.spoken.length) {
            val token = map.toDisplay(TextRange(spoken, spoken + 1))
            val start = map.toSpoken(token.start)
            assertTrue(start <= spoken, "spoken $spoken token $token in '${map.spoken}'")
            assertEquals(token.start, map.toDisplay(TextRange(start, start + 1)).start)
            val next = (spoken + 1 until map.spoken.length).firstOrNull {
                map.toDisplay(TextRange(it, it + 1)).start != token.start
            } ?: map.spoken.length
            for (index in start until next) {
                assertEquals(token.start, map.toDisplay(TextRange(index, index + 1)).start)
            }
            spoken = next
        }
        assertEquals(display.indexOf("42"), map.toDisplay(TextRange(map.spoken.indexOf("forty-two"), map.spoken.indexOf("forty-two") + 1)).start)
        assertEquals(map.spoken.indexOf("forty-two"), map.toSpoken(display.indexOf("42")))
        assertEquals(map.spoken.indexOf("Doctor"), map.toSpoken(display.indexOf("Dr.")))
    }

    private fun assertIdentity(display: String) {
        val map = SpokenDisplayMap.of(display)
        assertEquals(normalizer.normalize(display).text, map.spoken)
        for (index in map.spoken.indices) {
            val back = map.toDisplay(TextRange(index, index + 1))
            assertEquals(index, map.toSpoken(back.start), display)
            assertEquals(map.spoken[index], display.substring(back.start, back.end).single { it != '\u00AD' && it != '\u200B' })
        }
    }

    private fun assertToken(display: String, map: SpokenDisplayMap, printed: String, said: String) {
        val spokenAt = map.spoken.indexOf(said)
        assertTrue(spokenAt >= 0, "missing '$said' in '${map.spoken}'")
        val back = map.toDisplay(TextRange(spokenAt, spokenAt + said.length))
        assertEquals(printed, display.substring(back.start, back.end))
        assertEquals(spokenAt, map.toSpoken(display.indexOf(printed)))
        if (said != printed) {
            val one = map.toDisplay(TextRange(spokenAt, spokenAt + 1))
            assertEquals(printed, display.substring(one.start, one.end))
        }
    }
}
