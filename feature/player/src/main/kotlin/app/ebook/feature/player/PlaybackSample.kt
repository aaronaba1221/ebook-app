// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

/**
 * The part of a media session update that listeners can observe.
 * An unchanged sample must not be published again. The chapter-end loop was
 * the session announcing the same frozen position with a flipping item id.
 */
data class PlaybackSample(
    val playing: Boolean,
    val index: Int,
    val ended: Boolean,
    val frame: Long,
) {
    companion object {
        fun changed(previous: PlaybackSample?, next: PlaybackSample): Boolean = previous != next
    }
}
