// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import java.io.File

/** Result of a native Kindle or DjVu decoder. Encrypted results must not carry book text. */
sealed class NativeBook {
    data class Text(val title: String, val authors: List<String>, val body: String) : NativeBook()
    data object Encrypted : NativeBook()
    data class Failed(val message: String) : NativeBook()
}

/**
 * Optional native decoders. Unit tests install fakes. The Android importer installs
 * libmobi (encryption compiled out) and DjVuLibre. Null means that codec is not loaded.
 */
object KindleCodecs {
    @Volatile var huff: ((File) -> NativeBook)? = null
    @Volatile var djvuPages: ((File, File) -> List<File>)? = null
    /** Page count only. Rendering one page stays on the reader. */
    @Volatile var djvuPageCount: ((File) -> Int)? = null
}
