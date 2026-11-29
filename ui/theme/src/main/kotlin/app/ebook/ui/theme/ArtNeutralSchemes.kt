// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.ui.theme

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Pixel's contrast-checked art-neutral M3 tokens (MCU 0.3.0, PICKER_SPEC §5).
 * Primary/secondary come from TonalSpot; neutrals take the hue of the art N4.
 * The JSON only lists the pairs Gauge/Pixel measured; other roles stay TonalSpot.
 */
@Serializable
data class ArtNeutralColors(
    val primary: String,
    val onPrimary: String,
    val primaryContainer: String,
    val onPrimaryContainer: String,
    val secondaryContainer: String,
    val onSecondaryContainer: String,
    val surface: String,
    val onSurface: String,
    val surfaceContainer: String,
    val surfaceContainerHigh: String,
    val onSurfaceVariant: String,
    val outline: String,
    val outlineVariant: String,
    val error: String,
    val onError: String,
) {
    fun argb(hex: String): Int = parseHexColor(hex)
}

@Serializable
data class ArtNeutralMode(val colors: ArtNeutralColors)

@Serializable
data class ArtNeutralTheme(
    val seed: String,
    val light: ArtNeutralMode,
    val dark: ArtNeutralMode,
)

object ArtNeutralSchemes {
    const val ASSET = "theme-schemes/artneutral.json"

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String): Map<String, ArtNeutralTheme> =
        json.decodeFromString<Map<String, ArtNeutralTheme>>(text)

    fun colors(themes: Map<String, ArtNeutralTheme>, slug: String, dark: Boolean): ArtNeutralColors {
        val theme = themes[slug] ?: themes.getValue(ArtThemes.DEFAULT_SLUG)
        return if (dark) theme.dark.colors else theme.light.colors
    }

    /** Overlay Pixel's measured roles onto a TonalSpot baseline so the ColorScheme is complete. */
    fun overlay(base: SeedScheme, colors: ArtNeutralColors): SeedScheme {
        fun c(hex: String) = parseHexColor(hex)
        val surface = c(colors.surface)
        val onSurface = c(colors.onSurface)
        return base.copy(
            primary = c(colors.primary),
            onPrimary = c(colors.onPrimary),
            primaryContainer = c(colors.primaryContainer),
            onPrimaryContainer = c(colors.onPrimaryContainer),
            secondaryContainer = c(colors.secondaryContainer),
            onSecondaryContainer = c(colors.onSecondaryContainer),
            surface = surface,
            onSurface = onSurface,
            background = surface,
            onBackground = onSurface,
            surfaceContainer = c(colors.surfaceContainer),
            surfaceContainerHigh = c(colors.surfaceContainerHigh),
            onSurfaceVariant = c(colors.onSurfaceVariant),
            outline = c(colors.outline),
            outlineVariant = c(colors.outlineVariant),
            error = c(colors.error),
            onError = c(colors.onError),
        )
    }

    fun schemeFor(slug: String, seedArgb: Int, dark: Boolean, table: Map<String, ArtNeutralTheme>): SeedScheme {
        val base = SeedScheme.tonalSpot(seedArgb, dark)
        return overlay(base, colors(table, slug, dark))
    }
}
