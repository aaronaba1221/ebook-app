// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.library

import app.ebook.core.model.Book

/**
 * Shelf presentation derived from the imported [books] list (PICKER_SPEC_v3 section 7):
 * the empty state is text-only, and the art header is shown only when the library is populated.
 */
data class LibraryContent(val books: List<Book>, val loaded: Boolean = true) {
    val isEmpty: Boolean get() = loaded && books.isEmpty()
    val showArtHeader: Boolean get() = books.isNotEmpty()
}
