// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.ui.theme

import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Full-screen reader art. Effective art under glyphs is capped at [MAX_ART_UNDER_TEXT]
 * by a page-colour plate so body text stays on the WCAG AA side of the diorama.
 * Pixel measured 0.35 as the floor (Sepia is the limiting theme). This object checks
 * the plate formula; it does not re-sample the WebP frames.
 */
object ReaderBackgroundMath {
    const val MAX_ART_UNDER_TEXT = 0.35f
    const val DEFAULT_STRENGTH = 70
    const val PLATE_FADE_PX = 12

    fun clampStrength(strength: Int): Int = strength.coerceIn(0, 100)

    fun artAlpha(strength: Int): Float = clampStrength(strength) / 100f

    /** 0 when the art is already at or under the cap, otherwise the page plate. */
    fun textPlateAlpha(artAlpha: Float): Float {
        if (artAlpha <= MAX_ART_UNDER_TEXT) return 0f
        if (artAlpha <= 0f) return 0f
        return 1f - MAX_ART_UNDER_TEXT / artAlpha
    }

    fun effectiveArtUnderGlyphs(artAlpha: Float): Float =
        if (artAlpha <= 0f) 0f else min(artAlpha, MAX_ART_UNDER_TEXT)

    @Suppress("UNUSED_PARAMETER")
    fun showArt(strength: Int, fontScale: Float, pageImageMode: Boolean): Boolean =
        strength > 0 && fontScale < 1.5f

    /**
     * Art is off when the background slider is Off, including the Art page theme.
     * Picture pages still show it whenever the slider is above Off.
     */
    fun readerArtVisible(strength: Int, fontScale: Float, fixedPage: Boolean, artThemeChosen: Boolean): Boolean {
        if (strength <= 0) return false
        if (fixedPage || artThemeChosen) return true
        return fontScale < 1.5f
    }

    /** Picture pages let the art through the paper only while the art itself is visible. */
    fun showThroughPages(artVisible: Boolean, enabled: Boolean): Boolean = artVisible && enabled

    /** Page colour over art: `plate * page + (1 - plate) * (artAlpha * art + (1 - artAlpha) * page)`. */
    fun composite(pageArgb: Int, artArgb: Int, artAlpha: Float): Int {
        val effective = effectiveArtUnderGlyphs(artAlpha)
        return mix(pageArgb, artArgb, effective)
    }

    fun mix(base: Int, over: Int, overAlpha: Float): Int {
        val a = overAlpha.coerceIn(0f, 1f)
        fun channel(shift: Int): Int {
            val b = (base shr shift) and 0xFF
            val o = (over shr shift) and 0xFF
            return (b * (1f - a) + o * a).roundToInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }
}
