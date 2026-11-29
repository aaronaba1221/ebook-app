// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.flavor

import app.ebook.notices.LicenseAssets
import app.ebook.notices.Notice
import app.ebook.notices.PackagedLicenses

/** Play-only components. */
object FlavorNotices {
    const val SECTION_7_COMPONENT = "GPLv3 section 7 additional permission for Google ML Kit"

    const val PDFIUM_NOTICE =
        "Play build only. PdfiumAndroid 2.0.3 is Apache-2.0 (Maven POM). The 2.0.3 Maven Central " +
            "AARs (io.legere:pdfiumandroid, pdfiumandroid-api, and pdfiumandroid-core) and their " +
            "classes.jar files contain no META-INF/NOTICE and no LICENSE file (checked 2026-11-29). " +
            "This repository does not vendor PDFium sources, so no upstream PDFium NOTICE text is " +
            "available to excerpt. The Apache License 2.0 text is packaged as assets/licenses/APACHE-2.0.txt " +
            "and shown in the Tesseract4Android / Tesseract notice."

    fun entries(licenseText: String, packaged: PackagedLicenses): List<Notice> = listOf(
        Notice(
            "Google ML Kit Text Recognition v2 (bundled)", "Google ML Kit Terms of Service (proprietary)",
            "This Play build also uses Google ML Kit to recognise text in scanned pages. ML Kit is not open source; " +
                "it is provided by Google under its own terms and may contact Google's servers (for example to send " +
                "usage statistics). Linked under the GPLv3 section 7 additional permission in LICENSE, which covers " +
                "only our own code and only ML Kit and the Google libraries it needs. Finalized as is by the " +
                "copyright holder, 2026-11-29; risk accepted without counsel review. See ocr/docs/GPL_EXCEPTION.md.",
        ),
        Notice(
            SECTION_7_COMPONENT,
            "Additional permission under GNU GPL version 3 section 7",
            LicenseAssets.section7Permission(licenseText),
        ),
        Notice(
            "PdfiumAndroid 2.0.3 and PDFium",
            "Apache-2.0 / BSD-3-Clause",
            PDFIUM_NOTICE + "\n\n" + packaged.apache20,
        ),
    )
}
