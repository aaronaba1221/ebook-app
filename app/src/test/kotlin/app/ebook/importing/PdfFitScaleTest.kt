// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.importing

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The scale passed to PdfRenderer so a page is not drawn at 1:1 into a differently sized bitmap. */
class PdfFitScaleTest {
    @Test fun letterPageIsScaledOntoTheBitmap() {
        val bitmap = pdfPixelSize(612, 792)
        assertEquals(1224, bitmap.first)
        assertEquals(1584, bitmap.second)
        val fit = pdfFitScales(612, 792, bitmap.first, bitmap.second)
        assertEquals(2f, fit.first)
        assertEquals(2f, fit.second)
    }

    @Test fun aScreenSizedPageDoesNotUseTheImportScale() {
        val bitmap = pdfScreenSize(612, 792, 1080)
        assertTrue(bitmap.first in 1000..1080)
        assertTrue(bitmap.second in 1200..1600)
    }

    @Test fun a0AtHighDpiStaysInsideTheScreenCap() {
        val bitmap = pdfScreenSize(9933, 14043, 1440)
        val longSide = maxOf(bitmap.first, bitmap.second)
        assertTrue(longSide <= 1600, "longSide=$longSide ${bitmap.first}x${bitmap.second}")
    }
    @Test fun aHugePageIsCappedOnTheLongSide() {
        val bitmap = pdfPixelSize(4000, 1000)
        assertEquals(2000, bitmap.first)
        assertEquals(500, bitmap.second)
    }
}
