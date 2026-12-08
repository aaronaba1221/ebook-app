// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import app.ebook.core.model.NarrationGate
import app.ebook.core.model.NarrationSource
import app.ebook.core.model.SeekTo
import app.ebook.tts.ReadAloudVoiceKind
import app.ebook.tts.WordHighlight
import app.ebook.tts.playback.PlaybackRate
import app.ebook.tts.playback.QueuedSentence
import app.ebook.tts.playback.ReadAloudPlaybackController
import app.ebook.tts.playback.ReadAloudSession
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Media3 1.11.1 [SimpleBasePlayer] adapter over [ReadAloudPlaybackController].
 *
 * Signatures checked against the media3-common 1.11.1 AAR on the box
 * (`SimpleBasePlayer`, `State.Builder`, `MediaItemData.Builder`, `PositionSupplier`,
 * `Player.Commands`) and the official docs for
 * [SimpleBasePlayer](https://developer.android.com/reference/androidx/media3/common/SimpleBasePlayer)
 * (2026-11-29). The class is `@UnstableApi` in 1.11.1; this opt-in is required to subclass it.
 *
 * Prev/next map to sentence skip (DESIGN.md §10). Playback state is unit-tested on the
 * controller with a fake PCM sink; this wrapper is a thin Media3 surface.
 *
 * [play]/[pause] are final on [androidx.media3.common.BasePlayer] and implement
 * [ReadAloudPlayer] by calling [handleSetPlayWhenReady].
 */
@UnstableApi
class Media3PcmReadAloudPlayer(
    looper: Looper,
    private val controller: ReadAloudPlaybackController,
    private val becomingNoisy: BecomingNoisyMonitor? = null,
    scope: CoroutineScope,
    private val audioTrackSink: AudioTrackPcmSink? = null,
) : SimpleBasePlayer(looper), ReadAloudPlayer {

    private val handler = Handler(looper)
    private val mediaAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
        .build()
    private val _playbackPitch = MutableStateFlow(1.0f)

    private var published: PlaybackSample? = null

    private val pollPlayhead = object : Runnable {
        override fun run() {
            audioTrackSink?.pollPlayhead()
            publishPlayback()
            if (controller.isPlaying.value) {
                handler.postDelayed(this, PLAYHEAD_POLL_MS)
            }
        }
    }

    /** Skips a session update when the item, transport, and playhead have not moved. */
    private fun publishPlayback() {
        val snap = controller.snapshot()
        val sample = PlaybackSample(
            playing = controller.isPlaying.value,
            index = controller.currentSentenceIndex.value,
            ended = controller.isEnded.value,
            frame = snap?.atFrame ?: -1L,
        )
        if (!PlaybackSample.changed(published, sample)) return
        published = sample
        invalidateState()
    }

    init {
        scope.launch {
            combine(controller.isPlaying, controller.currentSentenceIndex, controller.isEnded) { _, _, _ -> }
                .collect {
                    handler.post {
                        becomingNoisy?.setListening(controller.isPlaying.value)
                        if (controller.isPlaying.value) {
                            handler.removeCallbacks(pollPlayhead)
                            handler.post(pollPlayhead)
                        }
                        publishPlayback()
                    }
                }
        }
    }

    override val isPlaying: StateFlow<Boolean> = controller.isPlaying
    override val currentSentenceIndex: StateFlow<Int> = controller.currentSentenceIndex
    override val playbackSpeed: StateFlow<Float> = controller.playbackSpeed
    override val playbackPitch: StateFlow<Float> = _playbackPitch
    override val current: StateFlow<WordHighlight?> = controller.current
    override val highlights = controller.highlights

    override fun load(sentences: List<QueuedSentence>) {
        val existing = controller.session
        controller.load(
            ReadAloudSession(
                bookTitle = existing?.bookTitle ?: "",
                chapterTitle = existing?.chapterTitle,
                voiceKind = existing?.voiceKind ?: ReadAloudVoiceKind.CLONED,
                sentences = sentences,
            ),
        )
        handler.post { invalidateState() }
    }

    fun load(session: ReadAloudSession) {
        controller.load(session)
        handler.post { invalidateState() }
    }

    override fun skipToSentence(index: Int) {
        controller.skipToSentence(index)
        handler.post { invalidateState() }
    }

    override fun seekToFrame(frame: Long) {
        controller.seekToFrame(frame)
        handler.post { invalidateState() }
    }

    override fun setSpeed(speed: Float) {
        controller.setPlaybackSpeed(speed)
        handler.post { invalidateState() }
    }
    override fun setPitch(pitch: Float) { _playbackPitch.value = pitch }

    override fun handleSetPlaybackParameters(playbackParameters: PlaybackParameters): ListenableFuture<*> {
        controller.setPlaybackSpeed(playbackParameters.speed)
        return Futures.immediateVoidFuture()
    }

    override fun close() {
        release()
    }

    override fun getState(): State {
        val session = controller.session
        val labels = controller.mediaLabels
        val playlist = (session?.sentences ?: emptyList()).map { sentence ->
            val metadata = MediaMetadata.Builder()
                .setTitle(session?.bookTitle.orEmpty())
                .setSubtitle(labels.subtitle)
                .setDescription(labels.contentDescription)
                .build()
            MediaItemData.Builder(sentence.index)
                .setMediaItem(
                    MediaItem.Builder()
                        .setMediaId(sentence.index.toString())
                        .setMediaMetadata(metadata)
                        .build(),
                )
                .setMediaMetadata(metadata)
                .setIsSeekable(true)
                .setDurationUs(durationUs(sentence))
                .build()
        }
        val commands = Player.Commands.Builder()
            .addAll(
                Player.COMMAND_PLAY_PAUSE,
                Player.COMMAND_PREPARE,
                Player.COMMAND_STOP,
                Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_MEDIA_ITEM,
                Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                Player.COMMAND_GET_TIMELINE,
                Player.COMMAND_GET_METADATA,
                Player.COMMAND_GET_AUDIO_ATTRIBUTES,
                Player.COMMAND_SET_SPEED_AND_PITCH,
                Player.COMMAND_SET_MEDIA_ITEM,
                Player.COMMAND_CHANGE_MEDIA_ITEMS,
                Player.COMMAND_RELEASE,
            )
            .build()
        val index = controller.currentSentenceIndex.value
        val snapshot = controller.snapshot()
        val rate = snapshot?.sampleRateHz ?: 22_050
        val positionMs = if (rate > 0) (snapshot?.atFrame ?: 0L) * 1000L / rate else 0L
        val playbackState = sessionPlaybackState(
            hasSession = session != null,
            playlistEmpty = playlist.isEmpty(),
            isEnded = controller.isEnded.value,
            hasPreparedSnapshot = snapshot != null,
            isPlaying = controller.isPlaying.value,
        )
        val safeIndex = if (playlist.isEmpty()) 0 else index.coerceIn(0, playlist.lastIndex)
        val builder = State.Builder()
            .setAvailableCommands(commands)
            .setPlayWhenReady(
                controller.isPlaying.value,
                Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST,
            )
            .setPlaybackState(playbackState)
            .setAudioAttributes(mediaAttributes)
            .setPlaybackParameters(PlaybackParameters(controller.playbackSpeed.value))
            .setPlaylist(playlist)
            .setCurrentMediaItemIndex(safeIndex)
        // The track plays the resynthesized buffer at 1x. Extrapolating at the UI
        // rate would run the notification position ahead of the PCM playhead.
        if (controller.isPlaying.value) {
            builder.setContentPositionMs(PositionSupplier.getExtrapolating(positionMs, PlaybackRate.TRACK))
        } else {
            builder.setContentPositionMs(positionMs)
        }
        return builder.build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (playWhenReady) {
            if (NarrationGate.startsSpeech(NarrationSource.MEDIA_KEY)) controller.play()
        } else {
            controller.pause()
        }
        becomingNoisy?.setListening(controller.isPlaying.value)
        return Futures.immediateVoidFuture()
    }

    override fun handlePrepare(): ListenableFuture<*> = Futures.immediateVoidFuture()

    override fun handleStop(): ListenableFuture<*> {
        handler.removeCallbacks(pollPlayhead)
        becomingNoisy?.setListening(false)
        controller.stop()
        return Futures.immediateVoidFuture()
    }

    override fun handleRelease(): ListenableFuture<*> {
        handler.removeCallbacks(pollPlayhead)
        becomingNoisy?.setListening(false)
        controller.close()
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        val rate = controller.snapshot()?.sampleRateHz ?: 22_050
        val frame = if (positionMs > 0 && positionMs != C.TIME_UNSET && rate > 0) {
            positionMs * rate / 1000L
        } else {
            null
        }
        controller.seekTo(SeekTo(sentenceIndex = mediaItemIndex, frame = frame))
        return Futures.immediateVoidFuture()
    }

    private fun durationUs(sentence: QueuedSentence): Long {
        val prepared = controller.snapshot()
        return if (prepared != null && prepared.sentenceIndex == sentence.index && prepared.sampleRateHz > 0) {
            prepared.timing.totalFrames * 1_000_000L / prepared.sampleRateHz
        } else {
            C.TIME_UNSET
        }
    }

    companion object {
        const val PLAYHEAD_POLL_MS = 50L

        /**
         * Media3 [Player] state for a loaded read-aloud session. Idle when nothing is queued,
         * ended after the last sentence, ready once PCM is prepared (or already playing),
         * otherwise buffering.
         */
        fun sessionPlaybackState(
            hasSession: Boolean,
            playlistEmpty: Boolean,
            isEnded: Boolean,
            hasPreparedSnapshot: Boolean,
            isPlaying: Boolean,
        ): Int = when {
            !hasSession || playlistEmpty -> Player.STATE_IDLE
            isEnded -> Player.STATE_ENDED
            hasPreparedSnapshot || isPlaying -> Player.STATE_READY
            else -> Player.STATE_BUFFERING
        }
    }
}
