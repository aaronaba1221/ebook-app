// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

/** How Listen / Play treats a session that is already loaded. */
enum class ListenStart {
    /** Same chapter, and the user tapped a word. */
    SEEK,
    /** Same chapter, still in progress. Keep the sentence instead of reloading from 0. */
    RESUME,
    /** Different chapter, ended, or nothing loaded. */
    RELOAD,
}

object ReadAloudStart {
    fun choose(sameLiveSession: Boolean, sourceOffset: Int?): ListenStart = when {
        sameLiveSession && sourceOffset != null -> ListenStart.SEEK
        sameLiveSession -> ListenStart.RESUME
        else -> ListenStart.RELOAD
    }
}
