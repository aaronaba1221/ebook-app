// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color

/** Loads theme specs and art from assets. Art is only read when the feature flag is on. */
class ThemeRepository(private val context: Context) {
    private val artCache = HashMap<String, Bitmap?>()
    fun all(): List<ArtThemeSpec> = ArtThemes.SLUGS.map { load(it) }

    fun load(slug: String): ArtThemeSpec = context.assets.open(ArtThemes.assetPath(slug, ArtThemes.Files.SPEC))
        .bufferedReader().use { ArtThemes.parse(it.readText()) }

    fun artNeutralTable(): Map<String, ArtNeutralTheme> =
        context.assets.open(ArtNeutralSchemes.ASSET).bufferedReader().use { ArtNeutralSchemes.parse(it.readText()) }

    /** Decodes pixel art without filtering; callers draw it with FilterQuality.None (nearest neighbour). */
    fun art(slug: String, file: String): Bitmap? {
        val key = "$slug/$file"
        if (artCache.containsKey(key)) return artCache[key]
        val decoded = runCatching {
            context.assets.open(ArtThemes.assetPath(slug, file)).use { BitmapFactory.decodeStream(it) }
        }.getOrNull()
        artCache[key] = decoded
        return decoded
    }
}

/** Feature flags for the art layer. Packs ship in the APK; the default is on (bundling decision, PICKER_SPEC §9). */
object ThemeFlags {
    val artThemesDefault: Boolean get() = BuildConfig.ART_THEMES_DEFAULT
}

fun SeedScheme.toColorScheme(dark: Boolean): ColorScheme {
    fun c(argb: Int) = Color(argb)
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = c(primary), onPrimary = c(onPrimary), primaryContainer = c(primaryContainer),
        onPrimaryContainer = c(onPrimaryContainer), inversePrimary = c(inversePrimary),
        secondary = c(secondary), onSecondary = c(onSecondary), secondaryContainer = c(secondaryContainer),
        onSecondaryContainer = c(onSecondaryContainer),
        tertiary = c(tertiary), onTertiary = c(onTertiary), tertiaryContainer = c(tertiaryContainer),
        onTertiaryContainer = c(onTertiaryContainer),
        background = c(background), onBackground = c(onBackground),
        surface = c(surface), onSurface = c(onSurface), surfaceVariant = c(surfaceVariant),
        onSurfaceVariant = c(onSurfaceVariant), surfaceTint = c(surfaceTint),
        inverseSurface = c(inverseSurface), inverseOnSurface = c(inverseOnSurface),
        error = c(error), onError = c(onError), errorContainer = c(errorContainer), onErrorContainer = c(onErrorContainer),
        outline = c(outline), outlineVariant = c(outlineVariant), scrim = c(scrim),
        surfaceBright = c(surfaceBright), surfaceDim = c(surfaceDim),
        surfaceContainer = c(surfaceContainer), surfaceContainerHigh = c(surfaceContainerHigh),
        surfaceContainerHighest = c(surfaceContainerHighest), surfaceContainerLow = c(surfaceContainerLow),
        surfaceContainerLowest = c(surfaceContainerLowest),
    )
}

/**
 * App theme. The art theme only picks the seed; light/dark follows the separate Appearance setting
 * (system by default), never the art theme (PICKER_SPEC_v3 section 1).
 */
@Composable
fun EbookTheme(
    spec: ArtThemeSpec?,
    dark: Boolean = isSystemInDarkTheme(),
    artNeutralTable: Map<String, ArtNeutralTheme>? = null,
    content: @Composable () -> Unit,
) {
    val slug = spec?.id ?: ArtThemes.DEFAULT_SLUG
    val seed = spec?.seedArgb ?: parseHexColor("#FFB02E")
    val scheme = remember(slug, seed, dark, artNeutralTable) {
        val tokens = if (artNeutralTable != null) {
            ArtNeutralSchemes.schemeFor(slug, dark, artNeutralTable)
        } else {
            SeedScheme.tonalSpot(seed, dark)
        }
        tokens.toColorScheme(dark)
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
