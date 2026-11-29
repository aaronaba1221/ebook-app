// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.ui.theme

import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.dynamiccolor.DynamicScheme
import com.materialkolor.hct.Hct
import com.materialkolor.palettes.TonalPalette
import com.materialkolor.scheme.SchemeTonalSpot

/**
 * M3 roles generated from a seed with material-color-utilities TonalSpot (MaterialKolor's Kotlin port).
 * Spec 2021 matches the values Pixel contrast-checked with MCU 0.3.0 (PICKER_SPEC §5).
 *
 * [artNeutralTonalSpot] is the art-neutral baseline: primary, secondary, and tertiary palettes
 * come from TonalSpot at the theme's accent seed, and the neutral palettes use that theme's
 * art-matched [neutralHue] (Pixel's themes_v4_artneutral.cjs). Pixel's 15 measured roles are
 * overlaid on top of this baseline in [ArtNeutralSchemes].
 */
data class SeedScheme(
    val primary: Int, val onPrimary: Int, val primaryContainer: Int, val onPrimaryContainer: Int,
    val inversePrimary: Int,
    val secondary: Int, val onSecondary: Int, val secondaryContainer: Int, val onSecondaryContainer: Int,
    val tertiary: Int, val onTertiary: Int, val tertiaryContainer: Int, val onTertiaryContainer: Int,
    val background: Int, val onBackground: Int,
    val surface: Int, val onSurface: Int, val surfaceVariant: Int, val onSurfaceVariant: Int,
    val surfaceTint: Int, val inverseSurface: Int, val inverseOnSurface: Int,
    val error: Int, val onError: Int, val errorContainer: Int, val onErrorContainer: Int,
    val outline: Int, val outlineVariant: Int, val scrim: Int,
    val surfaceBright: Int, val surfaceDim: Int,
    val surfaceContainer: Int, val surfaceContainerHigh: Int, val surfaceContainerHighest: Int,
    val surfaceContainerLow: Int, val surfaceContainerLowest: Int,
) {
    companion object {
        /** Neutral chroma from Pixel's MCU 0.3.0 art-neutral generator. */
        const val ART_NEUTRAL_CHROMA = 6.0

        /** Neutral-variant chroma from Pixel's MCU 0.3.0 art-neutral generator (not TonalSpot's 8.0). */
        const val ART_NEUTRAL_VARIANT_CHROMA = 10.0

        fun from(s: DynamicScheme): SeedScheme = SeedScheme(
            s.primary, s.onPrimary, s.primaryContainer, s.onPrimaryContainer, s.inversePrimary,
            s.secondary, s.onSecondary, s.secondaryContainer, s.onSecondaryContainer,
            s.tertiary, s.onTertiary, s.tertiaryContainer, s.onTertiaryContainer,
            s.background, s.onBackground,
            s.surface, s.onSurface, s.surfaceVariant, s.onSurfaceVariant,
            s.surfaceTint, s.inverseSurface, s.inverseOnSurface,
            s.error, s.onError, s.errorContainer, s.onErrorContainer,
            s.outline, s.outlineVariant, s.scrim,
            s.surfaceBright, s.surfaceDim,
            s.surfaceContainer, s.surfaceContainerHigh, s.surfaceContainerHighest,
            s.surfaceContainerLow, s.surfaceContainerLowest,
        )

        fun tonalSpot(seedArgb: Int, dark: Boolean, contrastLevel: Double = 0.0): SeedScheme {
            val s = SchemeTonalSpot(Hct.fromInt(seedArgb), dark, contrastLevel, ColorSpec.SpecVersion.SPEC_2021)
            return from(s)
        }

        /**
         * TonalSpot at [seedArgb], with neutral and neutral-variant palettes remapped to
         * [neutralHue] at Pixel's generator chromas (6 and 10).
         */
        fun artNeutralTonalSpot(
            seedArgb: Int,
            dark: Boolean,
            neutralHue: Double,
            contrastLevel: Double = 0.0,
        ): SeedScheme {
            val source = Hct.fromInt(seedArgb)
            val base = SchemeTonalSpot(source, dark, contrastLevel, ColorSpec.SpecVersion.SPEC_2021)
            val scheme = DynamicScheme(
                sourceColorHct = source,
                variant = base.variant,
                isDark = dark,
                contrastLevel = contrastLevel,
                platform = base.platform,
                specVersion = base.specVersion,
                primaryPalette = base.primaryPalette,
                secondaryPalette = base.secondaryPalette,
                tertiaryPalette = base.tertiaryPalette,
                neutralPalette = TonalPalette.fromHueAndChroma(neutralHue, ART_NEUTRAL_CHROMA),
                neutralVariantPalette = TonalPalette.fromHueAndChroma(neutralHue, ART_NEUTRAL_VARIANT_CHROMA),
                errorPalette = base.errorPalette,
            )
            return from(scheme)
        }
    }
}
