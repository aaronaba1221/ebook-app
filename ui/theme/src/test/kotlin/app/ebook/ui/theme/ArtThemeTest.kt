// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.ui.theme

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class ArtThemeTest {
    // Gradle runs unit tests with the module directory as the working directory.
    private val assets = File("src/main/assets/themes")

    private fun spec(slug: String) = ArtThemes.parse(File(assets, "$slug/theme.json").readText())

    @Test fun exactlyTheSixV4ThemesShip() {
        val dirs = assets.listFiles()!!.filter { it.isDirectory }.map { it.name }.toSet()
        assertEquals(ArtThemes.SLUGS.toSet(), dirs)
        assertFalse(dirs.any { it.startsWith("_") }, "_v3_recolours must not ship")
    }

    @Test fun everyThemeHasSpecAndArtFiles() {
        for (slug in ArtThemes.SLUGS) {
            val s = spec(slug)
            assertEquals(slug, s.id)
            assertEquals(8, s.neutral.size, slug)
            assertEquals(3, s.accentRamp.size, slug)
            for (f in listOf(ArtThemes.Files.TILE, ArtThemes.Files.LIBRARY_STILL, ArtThemes.Files.LIBRARY_BAND,
                ArtThemes.Files.CONTINUE_CARD, ArtThemes.Files.ONBOARDING, ArtThemes.Files.VOICES, ArtThemes.Files.LIBRARY_LOOP)) {
                assertTrue(File(assets, "$slug/$f").isFile, "$slug/$f")
            }
        }
    }

    @Test fun midnightStacksIsTheOnlyDefault() {
        assertEquals(listOf(ArtThemes.DEFAULT_SLUG), ArtThemes.SLUGS.filter { spec(it).default })
        assertEquals(ArtThemes.DEFAULT_SLUG, ArtThemes.SLUGS.first())
    }

    @Test fun seedsMatchPixelsV4Report() {
        val expected = mapOf(
            "midnight-stacks" to "#FFB02E", "mossy-hollow" to "#E86BFF", "ice-crypt" to "#FF6B3D",
            "rose-window-chapel" to "#20E0A0", "bog-witch-cottage" to "#B24DFF", "alchemist-lab" to "#5A9CFF",
        )
        expected.forEach { (slug, seed) -> assertEquals(seed, spec(slug).seed.uppercase(), slug) }
    }

    @Test fun tonalSpotMatchesPixelsContrastCheckedValues() {
        // PICKER_SPEC_v3 section 5, Midnight Stacks (MCU 0.3.0): light primary #805610, dark primary #f5bd6f.
        val seed = parseHexColor("#FFB02E")
        assertEquals(parseHexColor("#805610"), SeedScheme.tonalSpot(seed, dark = false).primary)
        assertEquals(parseHexColor("#f5bd6f"), SeedScheme.tonalSpot(seed, dark = true).primary)
        assertEquals(parseHexColor("#ffddb3"), SeedScheme.tonalSpot(seed, dark = false).primaryContainer)
    }

    @Test fun pickerGoesToOneColumnAtLargeFont() {
        assertEquals(2, pickerColumns(1.0f))
        assertEquals(2, pickerColumns(1.49f))
        assertEquals(1, pickerColumns(1.5f))
        assertEquals(1, pickerColumns(2.0f))
    }

    @Test fun parsesHexColours() {
        assertEquals(0xFFFFB02E.toInt(), parseHexColor("#FFB02E"))
        assertEquals(0x80000000.toInt(), parseHexColor("#80000000"))
    }
}

class ReaderPaletteTest {
    @Test fun tokensMatchTheSpec() {
        assertEquals(parseHexColor("#7A4F00"), ReaderPalettes.of(PageTheme.LIGHT).readerHighlight)
        assertEquals(parseHexColor("#FFF8EC"), ReaderPalettes.of(PageTheme.SEPIA).onReaderHighlight)
        assertEquals(parseHexColor("#121212"), ReaderPalettes.of(PageTheme.DARK).page)
        assertEquals(parseHexColor("#1A1200"), ReaderPalettes.of(PageTheme.DARK).onReaderHighlight)
    }

    @Test fun highlightDefaultsArePillAndNoSentenceTint() {
        assertEquals(HighlightStyle.PILL, HighlightSettings().style)
        assertFalse(HighlightSettings().tintCurrentSentence)
        assertFalse(HighlightSettings().highlightLine)
    }
}
