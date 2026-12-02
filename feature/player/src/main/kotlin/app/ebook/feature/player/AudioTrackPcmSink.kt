// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import app.ebook.tts.playback.PcmSink
import java.util.concurrent.Executors
import java.util.concurrent.locks.ReentrantLock

/**
 * [PcmSink] that writes 16-bit mono PCM to an [AudioTrack] configured with
 * [AudioAttributes.USAGE_MEDIA] and [AudioAttributes.CONTENT_TYPE_SPEECH].
 *
 * Playhead is [AudioTrack.getPlaybackHeadPosition] plus the start frame of the current buffer.
 * Mid-sentence seek reloads the remaining samples from the retained copy.
 * [append] writes the next clause while this one plays: it does not pause, flush,
 * or replace the buffer. [load] remains the path that does.
 *
 * The state lock is not held across [AudioTrack.write]. Writes and release share
 * [writeLock] so the track is not freed mid-write. A paused write that accepts
 * only a prefix commits that prefix; the rest stays pending until a later drain.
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
    private val buffer = PcmTrackBuffer()
    private var startFrame: Long = 0L
    private var generation = 0
    private var listener: PcmSink.Listener? = null
    private val lock = Any()
    private val writeLock = ReentrantLock()
    /** Writes PCM off the playback looper so WRITE_BLOCKING cannot stall poll, pause, or the next sentence. */
    private val writer = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "pcm-writer").apply { isDaemon = true }
    }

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
        // Pause and bump generation before taking writeLock. A WRITE_BLOCKING
        // drain holds writeLock; pausing the track lets that write return, and
        // the generation check drops the commit. Taking writeLock first deadlocks
        // with that drain.
        synchronized(lock) {
            generation++
            track?.pause()
            isPlaying = false
        }
        writeLock.lock()
        try {
            val snapshot = synchronized(lock) {
                if (track == null) track = buildTrack(sampleRateHz)
                val t = track ?: return
                t.pause()
                t.flush()
                buffer.replace(samples)
                this.startFrame = startFrame
                reportedPlayhead = startFrame
                t to generation
            }
            stage(snapshot.first, snapshot.second)
        } finally {
            writeLock.unlock()
        }
    }

    override fun append(samples: ShortArray) {
        if (samples.isEmpty()) return
        val snapshot = synchronized(lock) {
            if (track == null) track = buildTrack(sampleRateHz)
            val t = track ?: return
            buffer.enqueue(samples)
            t to generation
        }
        stage(snapshot.first, snapshot.second)
    }

    override fun play() {
        val snapshot = synchronized(lock) {
            val t = track ?: return
            t.play()
            isPlaying = true
            t to generation
        }
        stage(snapshot.first, snapshot.second)
    }

    override fun pause() {
        val event = synchronized(lock) {
            track?.pause()
            isPlaying = false
            refreshPlayhead(ended = false)
        }
        dispatch(event)
    }

    override fun flush() {
        synchronized(lock) {
            generation++
            track?.pause()
            isPlaying = false
        }
        writeLock.lock()
        try {
            synchronized(lock) {
                track?.flush()
                buffer.clear()
                startFrame = 0L
                reportedPlayhead = 0L
                isPlaying = false
            }
        } finally {
            writeLock.unlock()
        }
    }

    override fun seekToFrame(frame: Long) {
        val committed = synchronized(lock) { buffer.copyCommitted() }
        val relative = (frame - startFrame).toInt().coerceAtLeast(0)
        val remaining = if (relative >= committed.size) {
            ShortArray(0)
        } else {
            committed.copyOfRange(relative, committed.size)
        }
        val wasPlaying = isPlaying
        load(remaining, startFrame = frame)
        if (wasPlaying) play()
    }

    override fun setListener(listener: PcmSink.Listener?) {
        this.listener = listener
    }

    /** Sample the AudioTrack playhead; the player should call this on its looper tick. */
    fun pollPlayhead() {
        val event = synchronized(lock) { refreshPlayhead(ended = false) }
        dispatch(event)
    }

    override fun close() {
        writeLock.lock()
        try {
            synchronized(lock) {
                generation++
                releaseTrack()
                buffer.clear()
                listener = null
                isPlaying = false
            }
        } finally {
            writeLock.unlock()
        }
        writer.shutdownNow()
    }

    /**
     * Writes pending samples without holding [lock]. [gen] is the buffer generation
     * captured when this write was staged; a flush or load bumps it and the commit is dropped.
     */
    private fun stage(track: AudioTrack, gen: Int) {
        writer.execute {
            writeLock.lock()
            try {
                drain(track, gen)
            } finally {
                writeLock.unlock()
            }
        }
    }

    private fun drain(t: AudioTrack, gen: Int) {
        while (true) {
            val chunk = synchronized(lock) {
                if (generation != gen || track !== t || !buffer.hasUnwritten) return
                buffer.copyPending()
            }
            val n = t.write(chunk, 0, chunk.size, AudioTrack.WRITE_BLOCKING)
            if (n <= 0) return
            val take = n.coerceAtMost(chunk.size)
            synchronized(lock) {
                if (generation != gen || track !== t) return
                buffer.commitPrefix(take)
            }
            if (take < chunk.size) {
                // A short write can be a paused track. Try once more; a non-positive
                // result leaves the rest pending instead of pretending it was stored.
                continue
            }
        }
    }

    private fun currentPlayheadLocked(): Long {
        val t = track
        val head = if (t != null) {
            startFrame + (t.playbackHeadPosition.toLong() and 0xFFFF_FFFFL)
        } else {
            reportedPlayhead
        }
        val total = startFrame + buffer.committedFrames
        return head.coerceAtMost(total)
    }

    private fun refreshPlayhead(ended: Boolean): HeadEvent {
        val total = startFrame + buffer.committedFrames
        val clamped = currentPlayheadLocked()
        reportedPlayhead = clamped
        val atEnd = !buffer.hasUnwritten && total > 0 && clamped >= total
        return HeadEvent(clamped, total, ended || atEnd)
    }

    /** Invoke the listener outside [lock] so it can load/flush without deadlocking drain. */
    private fun dispatch(event: HeadEvent) {
        listener?.onPlayhead(event.frame, event.total, event.ended)
    }

    private data class HeadEvent(val frame: Long, val total: Long, val ended: Boolean)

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
        val bufferSize = (minBuf * 4).coerceAtLeast(minBuf)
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
