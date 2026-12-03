// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.ebook.tts.ReadAloudVoiceKind
import app.ebook.tts.playback.PlaybackRate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * DataStore flag for Wren's first-run cloned-voice explainer (DESIGN.md §14 Q14, 2026-11-29).
 * "Got it" is stored under [KEY_EXPLAINER_GOT_IT].
 *
 * The same flag gates both hosts of [ReadAloudExplainerBottomSheet]:
 * - [shouldShowOnFirstOpen] on the launcher start destination, the first time the app
 *   opens, so the disclosure is not delayed until an in-app playback. Another app can
 *   bind the system engine before the user plays a book here. This check does not
 *   depend on which in-app voice is selected.
 * - [shouldShowExplainer] on the player, before cloned-voice playback, if Got it has
 *   not been tapped (a swipe does not set the flag).
 * Tapping Got it in either place hides both. The user is not asked twice.
 */
class ReadAloudDisclosurePreferences(private val dataStore: DataStore<Preferences>) {

    val explainerDismissed: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_EXPLAINER_GOT_IT] == true
    }

    val playbackSpeed: Flow<Float> = dataStore.data.map { prefs ->
        PlaybackRate.clamp(prefs[KEY_PLAYBACK_SPEED] ?: PlaybackRate.TRACK)
    }

    /** Missing key stays off. A manual page turn then pauses instead of following. */
    val continueWhileTurning: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_CONTINUE_WHILE_TURNING] == true
    }

    /** Missing key stays off. Text books then open in Readium; this switch is the old reader. */
    val usePreviousReader: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_PREVIOUS_READER] == true
    }

    suspend fun setContinueWhileTurning(enabled: Boolean) {
        dataStore.edit { it[KEY_CONTINUE_WHILE_TURNING] = enabled }
    }

    suspend fun setUsePreviousReader(enabled: Boolean) {
        dataStore.edit { it[KEY_PREVIOUS_READER] = enabled }
    }

    suspend fun setPlaybackSpeed(speed: Float) {
        dataStore.edit { it[KEY_PLAYBACK_SPEED] = PlaybackRate.clamp(speed) }
    }

    suspend fun markExplainerGotIt() {
        dataStore.edit { it[KEY_EXPLAINER_GOT_IT] = true }
    }

    companion object {
        const val DATA_STORE_NAME = "read_aloud_disclosure"
        val KEY_EXPLAINER_GOT_IT = booleanPreferencesKey("cloned_voice_explainer_got_it")
        val KEY_PLAYBACK_SPEED = floatPreferencesKey("playback_speed")
        val KEY_CONTINUE_WHILE_TURNING = booleanPreferencesKey("continue_reading_aloud_when_turning_pages")
        val KEY_PREVIOUS_READER = booleanPreferencesKey("use_previous_reader")

        fun shouldShowExplainer(explainerDismissed: Boolean, voiceKind: ReadAloudVoiceKind): Boolean =
            voiceKind == ReadAloudVoiceKind.CLONED && !explainerDismissed

        /**
         * Launcher start destination (the library). Shown until the same
         * [KEY_EXPLAINER_GOT_IT] flag the player uses is set.
         */
        fun shouldShowOnFirstOpen(explainerDismissed: Boolean, atStartDestination: Boolean): Boolean =
            atStartDestination && !explainerDismissed

        /** Playback may start only after the explainer has been dismissed, or when the voice is not cloned. */
        fun mayStartPlayback(explainerDismissed: Boolean, voiceKind: ReadAloudVoiceKind): Boolean =
            !shouldShowExplainer(explainerDismissed, voiceKind)

        /**
         * Why Play cannot start, or null when it can.
         * A null DataStore value is not a silent no-op: the player shows this reason.
         */
        fun playbackBlockReason(explainerKnown: Boolean?, voiceKind: ReadAloudVoiceKind): String? = when {
            explainerKnown == null -> "Checking the voice notice…"
            !mayStartPlayback(explainerKnown, voiceKind) -> "Tap Got it on the narrator notice, then play."
            else -> null
        }
    }
}

private val Context.readAloudDisclosureDataStore by preferencesDataStore(
    name = ReadAloudDisclosurePreferences.DATA_STORE_NAME,
)

fun Context.readAloudDisclosurePreferences(): ReadAloudDisclosurePreferences =
    ReadAloudDisclosurePreferences(applicationContext.readAloudDisclosureDataStore)
