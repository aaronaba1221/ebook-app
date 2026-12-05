// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.playback

/**
 * Destination for synthesised 16-bit mono PCM. Production uses an AudioTrack; tests use a
 * fake in-memory implementation so the playback state machine can run on the JVM.
 */
interface PcmSink : AutoCloseable {
    val playheadFrame: Long
    val sampleRateHz: Int
    val isPlaying: Boolean

    /** Samples still held by the sink. The fake sink keeps this at 0 so tests do not trim. */
    fun retainedFrames(): Long = 0L

    fun configure(sampleRateHz: Int)

    /** Replaces the current buffer and sets the playhead to [startFrame]. */
    fun load(samples: ShortArray, startFrame: Long = 0L)

    /**
     * Writes [samples] after the PCM already queued for this sentence.
     * Does not pause, flush, replace the buffer, or move the playhead.
     */
    fun append(samples: ShortArray)

    fun play()
    fun pause()
    fun flush()

    /** Move the playhead within the loaded buffer (no re-synthesis). */
    fun seekToFrame(frame: Long)

    fun setListener(listener: Listener?)

    fun interface Listener {
        /** Called when the playhead moves or the loaded buffer is exhausted. */
        fun onPlayhead(frame: Long, totalFrames: Long, ended: Boolean)
    }
}
