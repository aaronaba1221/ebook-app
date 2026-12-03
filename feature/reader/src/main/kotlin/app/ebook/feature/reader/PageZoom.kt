// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import kotlin.math.roundToInt

/** Fit-to-width is 1. Pinch and double-tap stay inside this range. */
object PageZoom {
    const val MIN = 1f
    const val MAX = 4f
    const val DOUBLE = 2.5f

    fun clamp(zoom: Float): Float = zoom.coerceIn(MIN, MAX)

    fun doubleTap(current: Float): Float = if (current < 1.5f) DOUBLE else MIN

    /** Bitmap width for the current zoom. 1 draws at the screen width. */
    fun renderWidth(viewportPx: Int, zoom: Float, cap: Int = 3200): Int {
        if (viewportPx <= 0) return 1
        return (viewportPx * clamp(zoom)).roundToInt().coerceIn(1, cap)
    }

    /** Reload the bitmap only when zoom crosses a step, not on every pinch frame. */
    fun bucket(zoom: Float): Int = when {
        zoom < 1.25f -> 1
        zoom < 2.25f -> 2
        zoom < 3.25f -> 3
        else -> 4
    }
}
