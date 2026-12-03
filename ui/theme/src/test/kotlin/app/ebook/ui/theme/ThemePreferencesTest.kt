// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.ui.theme

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class ThemePreferencesTest {
    @TempDir lateinit var tmp: File

    private fun prefs() = ThemePreferences(
        PreferenceDataStoreFactory.create(produceFile = { File(tmp, "display_theme.preferences_pb") }),
    )

    @Test fun defaultsAreMidnightStacksSystemAppearanceAndStillHeader() = runBlocking {
        val settings = prefs().settings.first()
        assertEquals(ArtThemes.DEFAULT_SLUG, settings.resolvedArtThemeId())
        assertEquals(AppearanceMode.SYSTEM, settings.appearance)
        assertFalse(settings.animatedLibraryHeader)
        assertEquals(70, settings.readerBackgroundStrength)
        assertEquals(HighlightStyle.PILL, settings.highlightStyle)
        assertFalse(settings.tintCurrentSentence)
        assertFalse(settings.highlightLine)
        assertEquals(ReaderTextSize.DEFAULT, settings.readerTextPercent)
        assertEquals(null, settings.readerPageChoice)
        assertTrue(settings.showArtThroughPages)
        assertFalse(ReaderBackgroundMath.readerArtVisible(0, 1f, fixedPage = true, artThemeChosen = true))
        assertTrue(ReaderBackgroundMath.readerArtVisible(70, 1f, fixedPage = true, artThemeChosen = false))
        assertFalse(ReaderBackgroundMath.showThroughPages(artVisible = false, enabled = true))
        assertTrue(ReaderBackgroundMath.showThroughPages(artVisible = true, enabled = true))
    }

    @Test fun selectionAndAppearancePersist() = runBlocking {
        val p = prefs()
        p.setArtTheme("ice-crypt")
        p.setAppearance(AppearanceMode.DARK)
        p.setAnimatedLibraryHeader(true)
        val settings = p.settings.first()
        assertEquals("ice-crypt", settings.artThemeId)
        assertEquals(AppearanceMode.DARK, settings.appearance)
        assertTrue(settings.animatedLibraryHeader)
        assertTrue(settings.appearance.isDark(systemInDarkTheme = false))
        p.setHighlight(HighlightSettings(style = HighlightStyle.UNDERLINE, tintCurrentSentence = true, highlightLine = true))
        val highlight = p.settings.first().highlight()
        assertEquals(HighlightStyle.UNDERLINE, highlight.style)
        assertTrue(highlight.tintCurrentSentence)
        assertTrue(highlight.highlightLine)
        p.setReaderTextPercent(40)
        assertEquals(ReaderTextSize.MIN, p.settings.first().readerTextPercent)
        p.setReaderTextPercent(140)
        p.setReaderPageChoice(ReaderPageChoice.SEPIA)
        val display = p.settings.first()
        assertEquals(140, display.readerTextPercent)
        assertEquals(ReaderPageChoice.SEPIA, display.readerPageChoice)
        assertEquals(1.4, ReaderTextSize.readiumFactor(140))
    }

    @Test fun unknownSlugFallsBackToMidnightStacks() {
        assertEquals(ArtThemes.DEFAULT_SLUG, ThemeSettings(artThemeId = "not-a-theme").resolvedArtThemeId())
    }
}

class MotionPolicyTest {
    @Test fun loopStaysOffWhenTheUserHasNotOptedInOrMotionIsDisabled() {
        assertFalse(
            MotionPolicy.shouldPlayLibraryLoop(
                animatedOptIn = false,
                animatorDurationScale = 1f,
                sdkInt = 33,
                isIdle = true,
            ),
        )
        assertFalse(
            MotionPolicy.shouldPlayLibraryLoop(
                animatedOptIn = true,
                animatorDurationScale = 0f,
                sdkInt = 33,
                isIdle = true,
            ),
        )
        assertFalse(
            MotionPolicy.shouldPlayLibraryLoop(
                animatedOptIn = true,
                animatorDurationScale = 1f,
                sdkInt = 26,
                isIdle = true,
            ),
        )
        assertFalse(
            MotionPolicy.shouldPlayLibraryLoop(
                animatedOptIn = true,
                animatorDurationScale = 1f,
                sdkInt = 33,
                isIdle = false,
            ),
        )
        assertTrue(
            MotionPolicy.shouldPlayLibraryLoop(
                animatedOptIn = true,
                animatorDurationScale = 1f,
                sdkInt = 28,
                isIdle = true,
            ),
        )
    }

    @Test fun reduceMotionDisablesTheLoopAndUsesAPlainCrossfade() {
        assertTrue(MotionPolicy.isReduceMotion(0f))
        assertFalse(MotionPolicy.isReduceMotion(1f))
        assertFalse(MotionPolicy.animationsEnabled(0f))
        assertEquals(MotionPolicy.PLAIN_CROSSFADE_MS, MotionPolicy.transitionDurationMs(0f))
        assertEquals(MotionPolicy.DISSOLVE_MS, MotionPolicy.transitionDurationMs(1f))
        assertEquals(MotionPolicy.MAX_TRANSITION_MS, MotionPolicy.DISSOLVE_MS)
        assertTrue(MotionPolicy.PLAIN_CROSSFADE_MS > 0)
        assertTrue(MotionPolicy.PLAIN_CROSSFADE_MS < MotionPolicy.DISSOLVE_MS)
        assertFalse(
            MotionPolicy.shouldPlayLibraryLoop(
                animatedOptIn = true,
                animatorDurationScale = 0f,
                sdkInt = 33,
                isIdle = true,
            ),
        )
    }

    @Test fun headerAndOnboardingArtHideFromFontScale150() {
        assertTrue(MotionPolicy.showHeaderArt(1.0f, libraryIsPopulated = true))
        assertFalse(MotionPolicy.showHeaderArt(1.5f, libraryIsPopulated = true))
        assertFalse(MotionPolicy.showHeaderArt(1.0f, libraryIsPopulated = false))
        assertTrue(MotionPolicy.showOnboardingArt(1.49f))
        assertFalse(MotionPolicy.showOnboardingArt(1.5f))
    }
}
