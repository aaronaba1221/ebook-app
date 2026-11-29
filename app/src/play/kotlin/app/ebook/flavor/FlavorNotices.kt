// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.flavor

import app.ebook.notices.Notice

/** Play-only components. */
object FlavorNotices {
    val entries: List<Notice> = listOf(
        Notice(
            "Google ML Kit Text Recognition v2 (bundled)", "Google ML Kit Terms of Service (proprietary)",
            "This Play build also uses Google ML Kit to recognise text in scanned pages. ML Kit is not open source; " +
                "it is provided by Google under its own terms and may contact Google's servers (for example to send " +
                "usage statistics). Linked under the GPLv3 section 7 additional permission in LICENSE, which covers " +
                "only our own code and only ML Kit and the Google libraries it needs. Finalized as is by the " +
                "copyright holder, 2026-11-29; risk accepted without counsel review. See ocr/docs/GPL_EXCEPTION.md.",
        ),
        Notice("PdfiumAndroid 2.0.3 and PDFium", "Apache-2.0 / BSD-3-Clause", "Play build only. See the NOTICE file."),
    )
}
