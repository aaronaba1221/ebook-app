// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

/**
 * Text for the in-app voice report. The mail client is opened by the caller.
 * Nothing is sent from this process.
 */
object VoiceReport {
    fun message(versionName: String, bookTitle: String?, sentence: String?): String = buildString {
        append("App version: ").append(versionName.ifBlank { "unknown" }).append('\n')
        append("Book: ").append(bookTitle?.takeIf { it.isNotBlank() } ?: "(none)").append('\n')
        append("Sentence: ").append(sentence?.takeIf { it.isNotBlank() } ?: "(none)").append('\n')
    }
}
