// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.playback

/**
 * Narrow audio-focus surface used by [ReadAloudPlaybackController]. The Android wrapper
 * requests [android.media.AudioManager.AUDIOFOCUS_GAIN] with USAGE_MEDIA + CONTENT_TYPE_SPEECH
 * and forwards focus changes into the controller. Tests inject a fake.
 *
 * Policy (DESIGN.md §6): abandon only when playback truly ends, not on a pause the user may
 * resume from.
 */
interface AudioFocusGate {
    /** Request focus immediately before playback. Returns false if the request was denied. */
    fun request(): Boolean

    fun abandon()
}
