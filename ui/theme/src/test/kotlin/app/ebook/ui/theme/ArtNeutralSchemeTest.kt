// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.ui.theme

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class ArtNeutralSchemeTest {
    private val table = ArtNeutralSchemes.parse(
        File("src/main/assets/theme-schemes/artneutral.json").readText(),
    )

    @Test fun tableCoversEveryShippedTheme() {
        assertEquals(ArtThemes.SLUGS.toSet(), table.keys)
        table.values.forEach { theme ->
            assertTrue(theme.seed.startsWith("#"))
            assertTrue(theme.neutralHue >= 0.0 && theme.neutralHue < 360.0, "hue ${theme.neutralHue}")
        }
    }

    @Test fun midnightStacksSeedIsAmber() {
        val midnight = table.getValue(ArtThemes.DEFAULT_SLUG)
        assertEquals("#FFB02E", midnight.seed.uppercase())
        assertEquals(parseHexColor("#FFB02E"), parseHexColor(midnight.seed))
        assertEquals(261.6, midnight.neutralHue, 0.0)
    }

    @Test fun tokenTablesMatchPixelsContrastCheckedValues() {
        // PICKER_SPEC §5 (art-neutral, MCU 0.3.0).
        val expected = listOf(
            Triple("midnight-stacks", false, "#805610" to "#f9f9ff"),
            Triple("midnight-stacks", true, "#f5bd6f" to "#111318"),
            Triple("mossy-hollow", false, "#7b4e80" to "#f8faf0"),
            Triple("mossy-hollow", true, "#eab5ee" to "#11140e"),
            Triple("ice-crypt", false, "#8f4c37" to "#f5fafd"),
            Triple("ice-crypt", true, "#ffb59f" to "#0f1416"),
            Triple("rose-window-chapel", false, "#216a4d" to "#fdf7ff"),
            Triple("rose-window-chapel", true, "#8ed5b1" to "#141318"),
            Triple("bog-witch-cottage", false, "#715188" to "#f5fbf7"),
            Triple("bog-witch-cottage", true, "#deb8f7" to "#0e1513"),
            Triple("alchemist-lab", false, "#405f90" to "#fff8f5"),
            Triple("alchemist-lab", true, "#a9c7ff" to "#19120c"),
        )
        for ((slug, dark, pair) in expected) {
            val colors = ArtNeutralSchemes.colors(table, slug, dark)
            val (primary, surface) = pair
            assertEquals(primary, colors.primary, "$slug ${if (dark) "dark" else "light"} primary")
            assertEquals(surface, colors.surface, "$slug ${if (dark) "dark" else "light"} surface")
            val scheme = ArtNeutralSchemes.schemeFor(slug, dark, table)
            assertEquals(parseHexColor(primary), scheme.primary, slug)
            assertEquals(parseHexColor(surface), scheme.surface, slug)
            assertEquals(parseHexColor(colors.onSurface), scheme.onSurface, slug)
        }
    }

    @Test fun unsuppliedRolesComeFromPerThemeSeedAndArtNeutralHue() {
        for (slug in ArtThemes.SLUGS) {
            val theme = table.getValue(slug)
            val seed = parseHexColor(theme.seed)
            for (dark in listOf(false, true)) {
                val expected = SeedScheme.artNeutralTonalSpot(seed, dark, theme.neutralHue)
                val plain = SeedScheme.tonalSpot(seed, dark)
                val scheme = ArtNeutralSchemes.schemeFor(slug, dark, table)
                val label = "$slug ${if (dark) "dark" else "light"}"
                // Roles Pixel did not publish must come from the seed + art-hue baseline,
                // not from a seed-only TonalSpot (whose neutrals follow the accent hue).
                assertEquals(expected.secondary, scheme.secondary, "$label secondary")
                assertEquals(expected.onSecondary, scheme.onSecondary, "$label onSecondary")
                assertEquals(expected.tertiary, scheme.tertiary, "$label tertiary")
                assertEquals(expected.onTertiary, scheme.onTertiary, "$label onTertiary")
                assertEquals(expected.tertiaryContainer, scheme.tertiaryContainer, "$label tertiaryContainer")
                assertEquals(expected.inversePrimary, scheme.inversePrimary, "$label inversePrimary")
                assertEquals(expected.surfaceVariant, scheme.surfaceVariant, "$label surfaceVariant")
                assertEquals(expected.surfaceTint, scheme.surfaceTint, "$label surfaceTint")
                assertEquals(expected.inverseSurface, scheme.inverseSurface, "$label inverseSurface")
                assertEquals(expected.inverseOnSurface, scheme.inverseOnSurface, "$label inverseOnSurface")
                assertEquals(expected.errorContainer, scheme.errorContainer, "$label errorContainer")
                assertEquals(expected.onErrorContainer, scheme.onErrorContainer, "$label onErrorContainer")
                assertEquals(expected.scrim, scheme.scrim, "$label scrim")
                assertEquals(expected.surfaceBright, scheme.surfaceBright, "$label surfaceBright")
                assertEquals(expected.surfaceDim, scheme.surfaceDim, "$label surfaceDim")
                assertEquals(expected.surfaceContainerLowest, scheme.surfaceContainerLowest, "$label surfaceContainerLowest")
                assertEquals(expected.surfaceContainerLow, scheme.surfaceContainerLow, "$label surfaceContainerLow")
                assertEquals(expected.surfaceContainerHighest, scheme.surfaceContainerHighest, "$label surfaceContainerHighest")
                assertTrue(
                    scheme.surfaceVariant != plain.surfaceVariant ||
                        scheme.inverseSurface != plain.inverseSurface ||
                        scheme.surfaceContainerLowest != plain.surfaceContainerLowest,
                    "$label unsupplied neutrals must differ from seed-only TonalSpot",
                )
            }
        }
    }
}
