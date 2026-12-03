// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import kotlin.math.roundToInt

data class ZoomPan(val zoom: Float, val x: Float, val y: Float)

/**
 * Fit-to-width zoom for a fixed page. 1 fills the screen width so the type is as large as the
 * page allows; pinch and double-tap enlarge it further. This is the in-tree equivalent of a
 * Telephoto zoomable image: one page, pan inside the zoomed bitmap, no extra library.
 */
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
    /**
     * Keeps the page point under [centroidX]/[centroidY] fixed while the scale changes.
     * [panX] and [panY] are the translation used with a top-left transform origin.
     */
    fun zoomAbout(
        zoom: Float,
        newZoom: Float,
        panX: Float,
        panY: Float,
        centroidX: Float,
        centroidY: Float,
        panDeltaX: Float,
        panDeltaY: Float,
    ): ZoomPan {
        val next = clamp(newZoom)
        val factor = next / zoom.coerceAtLeast(0.01f)
        return ZoomPan(
            next,
            centroidX - factor * (centroidX - panX) + panDeltaX,
            centroidY - factor * (centroidY - panY) + panDeltaY,
        )
    }

    /** Stops the page from being dragged past its own edges. */
    fun clampPan(x: Float, y: Float, viewportW: Float, viewportH: Float, contentW: Float, contentH: Float): ZoomPan {
        val minX = (viewportW - contentW).coerceAtMost(0f)
        val minY = (viewportH - contentH).coerceAtMost(0f)
        return ZoomPan(1f, x.coerceIn(minX, 0f), y.coerceIn(minY, 0f))
    }

    fun bucket(zoom: Float): Int = when {
        zoom < 1.25f -> 1
        zoom < 2.25f -> 2
        zoom < 3.25f -> 3
        else -> 4
    }
}
