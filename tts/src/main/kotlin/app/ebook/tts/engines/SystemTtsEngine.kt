// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.engines

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import app.ebook.core.model.TextRange
import app.ebook.tts.SpeechEngine
import app.ebook.tts.SpeechEvent
import app.ebook.tts.SpeechRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Fallback engine: the phone's own TextToSpeech. Plays audio itself (no PCM), and reports words through
 * [UtteranceProgressListener.onRangeStart] (API 26+, our minSdk), which drives highlighting.
 * Untested on device (no S22 run yet); onRangeStart support depends on the installed engine.
 */
class SystemTtsEngine(private val context: Context) : SpeechEngine {
    override val id = "system"
    override val displayName = "System voice"
    override val isSyntheticVoice = true
    override val producesPcm = false

    private val mutex = Mutex()
    private var tts: TextToSpeech? = null

    private suspend fun engine(): TextToSpeech? = mutex.withLock {
        tts?.let { return it }
        val ready = CompletableDeferred<Boolean>()
        val created = TextToSpeech(context.applicationContext) { status -> ready.complete(status == TextToSpeech.SUCCESS) }
        if (ready.await()) created.also { tts = it } else { created.shutdown(); null }
    }

    override suspend fun isAvailable(): Boolean = engine() != null

    override fun speak(request: SpeechRequest): Flow<SpeechEvent> = callbackFlow {
        val t = engine()
        if (t == null) {
            trySend(SpeechEvent.Failed(request.utteranceId, "System TextToSpeech unavailable"))
            close()
            return@callbackFlow
        }
        var finished = false
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) { trySend(SpeechEvent.Started(utteranceId)) }
            override fun onRangeStart(utteranceId: String, start: Int, end: Int, frame: Int) {
                if (end >= start) trySend(SpeechEvent.WordRange(utteranceId, TextRange(start, end)))
            }
            override fun onDone(utteranceId: String) {
                finished = true
                trySend(SpeechEvent.Done(utteranceId))
                close()
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String) { trySend(SpeechEvent.Failed(utteranceId, "TTS error")); close() }
            override fun onError(utteranceId: String, errorCode: Int) {
                trySend(SpeechEvent.Failed(utteranceId, "TTS error $errorCode")); close()
            }
        })
        t.language = request.locale
        t.setSpeechRate(request.speed)
        t.setPitch(request.pitch)
        val rc = t.speak(request.text, TextToSpeech.QUEUE_FLUSH, Bundle(), request.utteranceId)
        if (rc != TextToSpeech.SUCCESS) {
            trySend(SpeechEvent.Failed(request.utteranceId, "speak() returned $rc"))
            close()
        }
        // onDone already ended this utterance. Stopping here would cut off the next
        // sentence if the player started it from the Done callback. Stop only when
        // the collector is cancelled mid-utterance.
        awaitClose { if (!finished) t.stop() }
    }

    override fun close() {
        tts?.shutdown()
        tts = null
    }
}
