// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import app.ebook.tts.playback.AudioFocusGate

/**
 * Requests [AudioManager.AUDIOFOCUS_GAIN] with USAGE_MEDIA + CONTENT_TYPE_SPEECH and forwards
 * changes to [onChange]. Transient loss (including CAN_DUCK) is reported as [transient] = true
 * so the controller pauses rather than ducks (DESIGN.md §6).
 */
class AndroidAudioFocus(
    context: Context,
    private val onChange: (transientLoss: Boolean?, gained: Boolean) -> Unit,
) : AudioFocusGate {

    private val audioManager = context.applicationContext.getSystemService(AudioManager::class.java)

    private val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
        )
        .setOnAudioFocusChangeListener { change ->
            when (change) {
                AudioManager.AUDIOFOCUS_LOSS -> onChange(false, false)
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK,
                -> onChange(true, false)
                AudioManager.AUDIOFOCUS_GAIN -> onChange(null, true)
            }
        }
        .setWillPauseWhenDucked(true)
        .build()

    override fun request(): Boolean {
        return audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    override fun abandon() {
        audioManager.abandonAudioFocusRequest(request)
    }
}
