// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.importing

/** Last PDF raster attempt, written into crash.log with the page count. */
internal object PdfRenderTrace {
    @Volatile var last: String = ""
}
