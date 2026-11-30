// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class BundledVoicePreferencesTest {

    @TempDir lateinit var tmp: File

    private fun prefs(): BundledVoicePreferences =
        BundledVoicePreferences(
            PreferenceDataStoreFactory.create(produceFile = { File(tmp, "bundled.preferences_pb") }),
        )

    @Test fun defaultStateUsesTheBundledVoice() {
        val state = BundledVoiceState()
        assertTrue(state.enabled)
        assertFalse(state.deleted)
        assertTrue(state.useBundled)
        assertTrue(state.copyModel)
    }

    @Test fun disabledKeepsTheOnDeviceCopy() {
        val state = BundledVoiceState(enabled = false, deleted = false)
        assertFalse(state.useBundled)
        assertTrue(state.copyModel)
    }

    @Test fun deletedDoesNotUseOrRecopyTheModel() {
        val state = BundledVoiceState(enabled = true, deleted = true)
        assertFalse(state.useBundled)
        assertFalse(state.copyModel)
    }

    @Test fun disableAndDeletePersist() = runBlocking {
        val prefs = prefs()
        assertTrue(prefs.state.first().useBundled)

        prefs.setEnabled(false)
        assertFalse(prefs.state.first().enabled)
        assertFalse(prefs.state.first().deleted)

        val model = File(tmp, "voice-installed/candidate/model.ort")
        model.parentFile.mkdirs()
        model.writeBytes(byteArrayOf(1, 2, 3))
        prefs.deleteFromDevice(tmp)
        assertFalse(model.exists())
        val afterDelete = prefs.state.first()
        assertTrue(afterDelete.deleted)
        assertFalse(afterDelete.enabled)
        assertFalse(afterDelete.useBundled)
        assertFalse(afterDelete.copyModel)

        prefs.restoreToDevice()
        val restored = prefs.state.first()
        assertFalse(restored.deleted)
        assertTrue(restored.enabled)
        assertTrue(restored.useBundled)
    }
}
