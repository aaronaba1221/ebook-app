// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import app.ebook.tts.ReadAloudVoiceKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * DataStore flag for Wren's first-run cloned-voice explainer (DESIGN.md §14 Q14, 2026-11-29).
 * "Got it" is stored under [KEY_EXPLAINER_GOT_IT]. The sheet is shown only before the first
 * cloned-voice playback and only while this flag is false.
 */
class ReadAloudDisclosurePreferences(private val dataStore: DataStore<Preferences>) {

    val explainerDismissed: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_EXPLAINER_GOT_IT] == true
    }

    suspend fun markExplainerGotIt() {
        dataStore.edit { it[KEY_EXPLAINER_GOT_IT] = true }
    }

    companion object {
        const val DATA_STORE_NAME = "read_aloud_disclosure"
        val KEY_EXPLAINER_GOT_IT = booleanPreferencesKey("cloned_voice_explainer_got_it")

        fun shouldShowExplainer(explainerDismissed: Boolean, voiceKind: ReadAloudVoiceKind): Boolean =
            voiceKind == ReadAloudVoiceKind.CLONED && !explainerDismissed

        /** Playback may start only after the explainer has been dismissed, or when the voice is not cloned. */
        fun mayStartPlayback(explainerDismissed: Boolean, voiceKind: ReadAloudVoiceKind): Boolean =
            !shouldShowExplainer(explainerDismissed, voiceKind)
    }
}

private val Context.readAloudDisclosureDataStore by preferencesDataStore(
    name = ReadAloudDisclosurePreferences.DATA_STORE_NAME,
)

fun Context.readAloudDisclosurePreferences(): ReadAloudDisclosurePreferences =
    ReadAloudDisclosurePreferences(applicationContext.readAloudDisclosureDataStore)
