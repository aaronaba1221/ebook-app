// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.engines

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class OwnerVoiceAssetsTest {
    @TempDir lateinit var tmp: File

    @Test fun stampSkipsARehashWhenSizeAndMtimeMatch() {
        val file = File(tmp, "lexicon.txt")
        file.writeText("hello")
        assertFalse(OwnerVoiceAssets.copyIsCurrent(file))
        OwnerVoiceAssets.rememberCopy(file)
        assertTrue(OwnerVoiceAssets.copyIsCurrent(file))
        file.writeText("hello!")
        assertFalse(OwnerVoiceAssets.copyIsCurrent(file))
    }
}
