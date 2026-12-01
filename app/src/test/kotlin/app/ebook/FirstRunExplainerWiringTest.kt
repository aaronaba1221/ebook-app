// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * The launcher activity's start destination is the library. The first-run explainer
 * is hosted there with the same predicate the player uses after Got it, so the sheet
 * is not only tied to in-app playback.
 */
class FirstRunExplainerWiringTest {

    @Test fun mainActivityStartsOnTheLibraryAndHostsTheSharedExplainer() {
        val source = moduleFile("src/main/kotlin/app/ebook/MainActivity.kt").readText()
        assertTrue(source.contains("listOf(Routes.LIBRARY)"))
        assertTrue(source.contains("ReadAloudExplainerHost"))
        assertTrue(source.contains("shouldShowOnFirstOpen"))
        assertTrue(source.contains("stack.last() == Routes.LIBRARY"))
        assertFalse(source.contains("Owner voice (candidate)"))
    }

    @Test fun playerStillHostsTheSameExplainerForClonedPlayback() {
        val source = moduleFile("../feature/player/src/main/kotlin/app/ebook/feature/player/PlayerScreen.kt").readText()
        assertTrue(source.contains("ReadAloudExplainerHost"))
        assertTrue(source.contains("shouldShowExplainer"))
    }

    private fun moduleFile(relative: String): File {
        val candidates = listOf(File(relative), File("app", relative))
        return candidates.firstOrNull { it.isFile }
            ?: error("$relative not found from ${File(".").canonicalPath}")
    }
}
