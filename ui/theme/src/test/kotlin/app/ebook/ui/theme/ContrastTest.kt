// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.ui.theme

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.math.round

class ContrastTest {
    private val table = ArtNeutralSchemes.parse(
        File("src/main/assets/theme-schemes/artneutral.json").readText(),
    )

    @Test fun bodyTextMeetsWcagAaOnEveryTheme() {
        for (slug in ArtThemes.SLUGS) {
            for (dark in listOf(false, true)) {
                val c = ArtNeutralSchemes.colors(table, slug, dark)
                val label = "$slug ${if (dark) "dark" else "light"}"
                assertTrue(
                    Contrast.passesAaBody(parseHexColor(c.onSurface), parseHexColor(c.surface)),
                    "$label onSurface/surface ${Contrast.ratio(parseHexColor(c.onSurface), parseHexColor(c.surface))}",
                )
                assertTrue(
                    Contrast.passesAaBody(parseHexColor(c.onSurfaceVariant), parseHexColor(c.surface)),
                    "$label onSurfaceVariant/surface",
                )
                assertTrue(
                    Contrast.passesAaBody(parseHexColor(c.onSurfaceVariant), parseHexColor(c.surfaceContainer)),
                    "$label onSurfaceVariant/surfaceContainer",
                )
                assertTrue(
                    Contrast.passesAaBody(parseHexColor(c.onPrimary), parseHexColor(c.primary)),
                    "$label onPrimary/primary",
                )
                assertTrue(
                    Contrast.passesAaBody(parseHexColor(c.onPrimaryContainer), parseHexColor(c.primaryContainer)),
                    "$label onPrimaryContainer/primaryContainer",
                )
            }
        }
    }

    @Test fun rawAccentIsNotLegalBodyTextOnLightSurfaces() {
        for (slug in ArtThemes.SLUGS) {
            val seed = parseHexColor(table.getValue(slug).seed)
            val surface = parseHexColor(ArtNeutralSchemes.colors(table, slug, dark = false).surface)
            val ratio = Contrast.ratio(seed, surface)
            assertTrue(ratio < Contrast.AA_BODY, "$slug raw accent/light surface is $ratio")
            assertFalse(Contrast.rawAccentMayPaintTextOrIcon(surfaceIsLight = true), slug)
            assertTrue(Contrast.rawAccentMayPaintTextOrIcon(surfaceIsLight = false), slug)
        }
    }

    @Test fun readerPageBodyTextMeetsWcagAa() {
        for (page in PageTheme.entries) {
            val colors = ReaderPalettes.of(page)
            val ratio = Contrast.ratio(colors.text, colors.page)
            assertTrue(Contrast.passesAaBody(colors.text, colors.page), "$page body text $ratio")
            assertTrue(
                Contrast.passesAaBody(colors.onReaderHighlight, colors.readerHighlight),
                "$page highlight text",
            )
        }
    }

    @Test fun knownRatioIsStable() {
        // White on black is 21:1.
        val r = Contrast.ratio(0xFFFFFFFF.toInt(), 0xFF000000.toInt())
        assertTrue(kotlin.math.abs(r - 21.0) < 0.01, "got $r")
        assertTrue(round(r) == 21.0)
    }
}
