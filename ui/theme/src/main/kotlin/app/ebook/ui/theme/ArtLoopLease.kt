// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.ui.theme

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Only one animated WebP may be running. The reader replaces the library header. */
object ArtLoopLease {
    const val LIBRARY = "library"
    const val READER = "reader"

    private val _holder = MutableStateFlow<String?>(null)
    val holder: StateFlow<String?> = _holder

    fun claim(id: String) {
        _holder.value = id
    }

    fun release(id: String) {
        if (_holder.value == id) _holder.value = null
    }
}
