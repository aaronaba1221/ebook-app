// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.ui.theme

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** theme.json written by Pixel (v4 layout, keys unchanged since v3). */
@Serializable
data class ArtThemeSpec(
    val id: String,
    val name: String,
    val default: Boolean = false,
    val seed: String,
    val neutral: List<String>,
    @SerialName("accent_ramp") val accentRamp: List<String>,
    val void: String = "#000000",
    @SerialName("internal_scale") val internalScale: Int = 4,
    /** File key -> byte size, e.g. "tile" -> 2516. */
    val files: Map<String, Long> = emptyMap(),
) {
    val seedArgb: Int get() = parseHexColor(seed)
}

object ArtThemes {
    /** Shipped themes in picker order; the first is the default. */
    val SLUGS: List<String> = listOf(
        "midnight-stacks",
        "mossy-hollow",
        "ice-crypt",
        "rose-window-chapel",
        "bog-witch-cottage",
        "alchemist-lab",
    )
    const val DEFAULT_SLUG = "midnight-stacks"
    const val ASSET_ROOT = "themes"

    /** File names inside assets/themes/<slug>/ (PICKER_SPEC_v3 section 3). */
    object Files {
        const val TILE = "tile_128x128.webp"
        const val LIBRARY_STILL = "library_still_270x585.webp"
        const val LIBRARY_BAND = "library_band_270x162.webp"
        const val CONTINUE_CARD = "continue_card_56x56.webp"
        const val ONBOARDING = "onboarding_270x585.webp"
        const val VOICES = "voices_270x162.webp"
        const val LIBRARY_LOOP = "library_loop_270x585_48f_12fps.webp"
        const val SPEC = "theme.json"
    }

    fun assetPath(slug: String, file: String): String = "$ASSET_ROOT/$slug/$file"

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String): ArtThemeSpec = json.decodeFromString(ArtThemeSpec.serializer(), text)
}

/** "#RRGGBB" or "#AARRGGBB" -> ARGB int. */
fun parseHexColor(hex: String): Int {
    val h = hex.removePrefix("#")
    require(h.length == 6 || h.length == 8) { "bad colour '$hex'" }
    val v = h.toLong(16)
    return (if (h.length == 6) v or 0xFF000000L else v).toInt()
}

/** Picker grid columns: 2, or 1 at fontScale >= 1.5 (PICKER_SPEC_v3 section 1, Wren's band rule). */
fun pickerColumns(fontScale: Float): Int = if (fontScale >= 1.5f) 1 else 2
