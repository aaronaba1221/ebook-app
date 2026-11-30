// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import app.ebook.tts.engines.OwnerVoiceEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.File

/** On-device preference for the bundled candidate owner voice (default: on).
 *  [app.ebook.tts.service.ClonedVoiceTtsService] reads the same store so that turning
 *  the voice off or deleting it in Settings makes the system engine report the voice
 *  as unavailable.
 */
data class BundledVoiceState(
    val enabled: Boolean = true,
    val deleted: Boolean = false,
) {
    val useBundled: Boolean get() = enabled && !deleted
    val copyModel: Boolean get() = !deleted
}

class BundledVoicePreferences(private val dataStore: DataStore<Preferences>) {

    val state: Flow<BundledVoiceState> = dataStore.data.map { prefs ->
        BundledVoiceState(
            enabled = prefs[KEY_ENABLED] ?: true,
            deleted = prefs[KEY_DELETED] == true,
        )
    }

    suspend fun setEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_ENABLED] = enabled }
    }

    /** Deletes the on-device model.ort and leaves the voice off until the user restores it. */
    suspend fun deleteFromDevice(filesDir: File) {
        OwnerVoiceEngine.deleteInstalled(filesDir)
        dataStore.edit {
            it[KEY_DELETED] = true
            it[KEY_ENABLED] = false
        }
    }

    /** Clears the deleted flag so the next install can copy model.ort from the APK again. */
    suspend fun restoreToDevice() {
        dataStore.edit {
            it[KEY_DELETED] = false
            it[KEY_ENABLED] = true
        }
    }

    companion object {
        const val DATA_STORE_NAME = "bundled_voice"
        val KEY_ENABLED = booleanPreferencesKey("bundled_voice_enabled")
        val KEY_DELETED = booleanPreferencesKey("bundled_voice_deleted")
    }
}

private val Context.bundledVoiceDataStore by preferencesDataStore(
    name = BundledVoicePreferences.DATA_STORE_NAME,
)

fun Context.bundledVoicePreferences(): BundledVoicePreferences =
    BundledVoicePreferences(applicationContext.bundledVoiceDataStore)
