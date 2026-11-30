// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts

import app.ebook.tts.engines.OwnerVoiceAssets
import app.ebook.tts.engines.OwnerVoiceEngine
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class OwnerVoiceAssetsTest {

    @TempDir lateinit var tmp: File

    @Test fun deleteInstalledModelRemovesOnlyTheOrtFile() {
        val root = OwnerVoiceAssets.installRoot(tmp)
        val model = File(root, "candidate/model.ort")
        val tokens = File(root, "candidate/tokens.txt")
        model.parentFile.mkdirs()
        model.writeBytes(ByteArray(16))
        tokens.writeText("x")
        assertTrue(OwnerVoiceEngine.deleteInstalled(tmp))
        assertFalse(model.exists())
        assertTrue(tokens.isFile)
        assertTrue(OwnerVoiceEngine.deleteInstalled(tmp))
    }
}
