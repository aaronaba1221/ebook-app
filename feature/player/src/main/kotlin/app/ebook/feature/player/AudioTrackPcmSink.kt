// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import app.ebook.tts.playback.PcmSink

/**
 * [PcmSink] that writes 16-bit mono PCM to an [AudioTrack] configured with
 * [AudioAttributes.USAGE_MEDIA] and [AudioAttributes.CONTENT_TYPE_SPEECH].
 *
 * Playhead is [AudioTrack.getPlaybackHeadPosition] plus the start frame of the current buffer.
 * Mid-sentence seek reloads the remaining samples from the retained copy.
 * [append] writes the next clause while this one plays: it does not pause, flush,
 * or replace the buffer. [load] remains the path that does.
 */
class AudioTrackPcmSink(
    private val audioManager: AudioManager,
) : PcmSink {

    @Volatile override var sampleRateHz: Int = 22_050
        private set
    @Volatile override var isPlaying: Boolean = false
        private set
    private var reportedPlayhead: Long = 0L
    private var track: AudioTrack? = null
    private var loaded: ShortArray = ShortArray(0)
    private var startFrame: Long = 0L
    private var listener: PcmSink.Listener? = null
    private val lock = Any()

    override val playheadFrame: Long
        get() {
            synchronized(lock) { return currentPlayheadLocked() }
        }

    override fun configure(sampleRateHz: Int) {
        synchronized(lock) {
            if (this.sampleRateHz == sampleRateHz && track != null) return
            releaseTrack()
            this.sampleRateHz = sampleRateHz
            track = buildTrack(sampleRateHz)
        }
    }

    override fun load(samples: ShortArray, startFrame: Long) {
        synchronized(lock) {
            if (track == null) track = buildTrack(sampleRateHz)
            val t = track ?: return
            t.pause()
            t.flush()
            loaded = samples.copyOf()
            this.startFrame = startFrame
            reportedPlayhead = startFrame
            var offset = 0
            while (offset < loaded.size) {
                val written = t.write(loaded, offset, loaded.size - offset, AudioTrack.WRITE_BLOCKING)
                if (written <= 0) break
                offset += written
            }
        }
    }

    override fun append(samples: ShortArray) {
        if (samples.isEmpty()) return
        synchronized(lock) {
            if (track == null) track = buildTrack(sampleRateHz)
            val t = track ?: return
            val grown = ShortArray(loaded.size + samples.size)
            loaded.copyInto(grown)
            samples.copyInto(grown, loaded.size)
            loaded = grown
            var offset = 0
            while (offset < samples.size) {
                val written = t.write(samples, offset, samples.size - offset, AudioTrack.WRITE_BLOCKING)
                if (written <= 0) break
                offset += written
            }
        }
    }

    override fun play() {
        synchronized(lock) {
            track?.play()
            isPlaying = true
        }
    }

    override fun pause() {
        synchronized(lock) {
            track?.pause()
            isPlaying = false
            refreshPlayhead(ended = false)
        }
    }

    override fun flush() {
        synchronized(lock) {
            track?.pause()
            track?.flush()
            loaded = ShortArray(0)
            startFrame = 0L
            reportedPlayhead = 0L
            isPlaying = false
        }
    }

    override fun seekToFrame(frame: Long) {
        val relative = (frame - startFrame).toInt().coerceAtLeast(0)
        val remaining = if (relative >= loaded.size) ShortArray(0) else loaded.copyOfRange(relative, loaded.size)
        load(remaining, startFrame = frame)
        if (isPlaying) play()
    }

    override fun setListener(listener: PcmSink.Listener?) {
        this.listener = listener
    }

    /** Sample the AudioTrack playhead; the player should call this on its looper tick. */
    fun pollPlayhead() {
        synchronized(lock) { refreshPlayhead(ended = false) }
    }

    override fun close() {
        synchronized(lock) {
            releaseTrack()
            loaded = ShortArray(0)
            listener = null
            isPlaying = false
        }
    }

    private fun currentPlayheadLocked(): Long {
        val t = track
        val head = if (t != null) {
            startFrame + (t.playbackHeadPosition.toLong() and 0xFFFF_FFFFL)
        } else {
            reportedPlayhead
        }
        val total = startFrame + loaded.size
        return head.coerceAtMost(total)
    }

    private fun refreshPlayhead(ended: Boolean) {
        val total = startFrame + loaded.size
        val clamped = currentPlayheadLocked()
        reportedPlayhead = clamped
        val atEnd = total > 0 && clamped >= total
        listener?.onPlayhead(clamped, total, ended || atEnd)
    }

    private fun releaseTrack() {
        try {
            track?.pause()
            track?.flush()
            track?.release()
        } catch (_: Throwable) {
            // Best-effort.
        }
        track = null
    }

    private fun buildTrack(sampleRateHz: Int): AudioTrack {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(sampleRateHz)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRateHz,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val bufferSize = (minBuf * 2).coerceAtLeast(minBuf)
        val builder = AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(format)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(bufferSize)
        // AudioTrack.Builder.setSessionId is annotated @IntRange(from = 1)
        // (AOSP frameworks/base AudioTrack.java, retrieved 2026-11-29).
        // AudioManager.AUDIO_SESSION_ID_GENERATE is 0, so passing it fails
        // lint even though the runtime also accepts it. generateAudioSessionId()
        // returns a strictly positive id, or AudioManager.ERROR if allocation
        // failed (AudioManager docs, 2026-11-29). If generation fails, omit
        // setSessionId: "If the session ID is not specified with
        // setSessionId(int), a new one will be generated."
        val sessionId = audioManager.generateAudioSessionId()
        if (sessionId != AudioManager.ERROR && sessionId >= 1) {
            builder.setSessionId(sessionId)
        }
        return builder.build()
    }
}
