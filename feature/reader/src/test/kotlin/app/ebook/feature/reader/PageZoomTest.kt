// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PageZoomTest {
    @Test fun fitWidthIsTheDefaultAndDoubleTapToggles() {
        assertEquals(1080, PageZoom.renderWidth(1080, 1f))
        assertEquals(2160, PageZoom.renderWidth(1080, 2f))
        assertEquals(3200, PageZoom.renderWidth(1080, 4f))
        assertEquals(PageZoom.DOUBLE, PageZoom.doubleTap(1f))
        assertEquals(PageZoom.MIN, PageZoom.doubleTap(2.5f))
        assertEquals(1, PageZoom.bucket(1f))
        assertEquals(2, PageZoom.bucket(2f))
    }

    @Test fun pinchKeepsTheCentroidAndPanStaysInsideThePage() {
        val zoomed = PageZoom.zoomAbout(
            zoom = 1f,
            newZoom = 2f,
            panX = 0f,
            panY = 0f,
            centroidX = 10f,
            centroidY = 20f,
            panDeltaX = 0f,
            panDeltaY = 0f,
        )
        assertEquals(2f, zoomed.zoom)
        assertEquals(-10f, zoomed.x)
        assertEquals(-20f, zoomed.y)
        val clamped = PageZoom.clampPan(-150f, 10f, viewportW = 100f, viewportH = 100f, contentW = 200f, contentH = 80f)
        assertEquals(-100f, clamped.x)
        assertEquals(0f, clamped.y)
    }
}
