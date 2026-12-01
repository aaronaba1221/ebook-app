// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.playback

/**
 * Read-aloud speed is a synthesis rate, not an AudioTrack stretch.
 * [TRACK] stays 1 so playhead frames stay equal to PCM frames.
 * The sherpa C++ length_scale special case is not in this repository, so the
 * UI rate is passed through as [SpeechRequest.speed] unchanged.
 */
object PlaybackRate {
    const val MIN = 0.5f
    const val MAX = 2.0f
    const val TRACK = 1.0f

    fun clamp(speed: Float): Float = if (speed.isNaN()) TRACK else speed.coerceIn(MIN, MAX)
}
