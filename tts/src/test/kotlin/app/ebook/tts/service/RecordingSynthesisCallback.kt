// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.service

import android.speech.tts.SynthesisCallback
import android.speech.tts.TextToSpeech

/** Test fake for [SynthesisCallback]. Records calls; does not play audio. */
class RecordingSynthesisCallback(
    private val startResult: Int = TextToSpeech.SUCCESS,
    private val audioResult: Int = TextToSpeech.SUCCESS,
    private val bufferSize: Int = 8,
) : SynthesisCallback {
    val calls = mutableListOf<String>()
    var producedAudio: Boolean = false
        private set
    private var started = false
    private var finished = false
    val receivedBytes = mutableListOf<Byte>()

    override fun getMaxBufferSize(): Int = bufferSize

    override fun start(sampleRateInHz: Int, audioFormat: Int, channelCount: Int): Int {
        started = true
        calls += "start:$sampleRateInHz:$audioFormat:$channelCount"
        return startResult
    }

    override fun audioAvailable(buffer: ByteArray?, offset: Int, length: Int): Int {
        producedAudio = true
        calls += "audioAvailable:$offset:$length"
        if (buffer != null && length > 0) {
            receivedBytes += buffer.slice(offset until offset + length)
        }
        return audioResult
    }

    override fun done(): Int {
        finished = true
        calls += "done"
        return TextToSpeech.SUCCESS
    }

    override fun error() {
        calls += "error"
    }

    override fun error(errorCode: Int) {
        calls += "error:$errorCode"
    }

    override fun hasStarted(): Boolean = started

    override fun hasFinished(): Boolean = finished

    override fun rangeStart(markerInFrames: Int, start: Int, end: Int) {
        calls += "rangeStart:$markerInFrames:$start:$end"
    }
}
