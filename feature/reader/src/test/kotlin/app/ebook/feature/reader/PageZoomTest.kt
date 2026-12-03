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
}
