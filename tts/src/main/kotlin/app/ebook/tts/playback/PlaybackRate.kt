// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.playback

/**
 * Read-aloud speed is a synthesis rate, not an AudioTrack playback rate.
 * [TRACK] stays 1 so the playhead stays in PCM frames. A UI rate of 1 keeps
 * sherpa length_scale 1.08. Any other UI rate is divided by 1.08 in
 * [app.ebook.tts.engines.SherpaSpeed] before it is given to the engine.
 */
object PlaybackRate {
    const val MIN = 0.5f
    const val MAX = 2.0f
    const val TRACK = 1.0f

    fun clamp(speed: Float): Float = if (speed.isNaN()) TRACK else speed.coerceIn(MIN, MAX)
}
