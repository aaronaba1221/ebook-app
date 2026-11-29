// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.ui.theme

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * WCAG 2 relative-luminance contrast. Body text must be at least [AA_BODY] (4.5:1).
 * Large text / UI chrome (icons, outlines) may use [AA_UI] (3:1).
 */
object Contrast {
    const val AA_BODY = 4.5
    const val AA_UI = 3.0

    fun relativeLuminance(argb: Int): Double {
        fun channel(c: Int): Double {
            val s = c / 255.0
            return if (s <= 0.04045) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        val r = channel((argb shr 16) and 0xFF)
        val g = channel((argb shr 8) and 0xFF)
        val b = channel(argb and 0xFF)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    fun ratio(foregroundArgb: Int, backgroundArgb: Int): Double {
        val l1 = relativeLuminance(foregroundArgb)
        val l2 = relativeLuminance(backgroundArgb)
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    fun passesAaBody(foregroundArgb: Int, backgroundArgb: Int): Boolean =
        ratio(foregroundArgb, backgroundArgb) >= AA_BODY

    /** The raw art accent is never text or an icon on a light surface (PICKER_SPEC §9). */
    fun rawAccentMayPaintTextOrIcon(surfaceIsLight: Boolean): Boolean = !surfaceIsLight
}
