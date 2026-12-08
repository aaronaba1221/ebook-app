// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.model

/**
 * The only seek command. Sentence skip, a word tap, a page-turn seek, and a Media3
 * seek all become one of these. [spokenOffset] is an index into the sentence that is
 * spoken. [frame] is a PCM frame inside that sentence when the audio already exists.
 */
data class SeekTo(
    val sentenceIndex: Int,
    val spokenOffset: Int = 0,
    val frame: Long? = null,
    /** Source-text offset of a page turn. The player maps it onto the loaded utterances and drops the old look-ahead. */
    val sourceChar: Int? = null,
)
