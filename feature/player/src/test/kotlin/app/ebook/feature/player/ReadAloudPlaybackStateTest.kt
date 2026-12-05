// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

import androidx.media3.common.Player
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReadAloudPlaybackStateTest {

    @Test fun sessionIsIdleWithoutAQueue() {
        assertEquals(
            Player.STATE_IDLE,
            Media3PcmReadAloudPlayer.sessionPlaybackState(
                hasSession = false,
                playlistEmpty = true,
                isEnded = false,
                hasPreparedSnapshot = false,
                isPlaying = false,
            ),
        )
        assertEquals(
            Player.STATE_IDLE,
            Media3PcmReadAloudPlayer.sessionPlaybackState(
                hasSession = true,
                playlistEmpty = true,
                isEnded = false,
                hasPreparedSnapshot = false,
                isPlaying = false,
            ),
        )
    }

    @Test fun anUnchangedPlayheadIsNotPublishedAgain() {
        val sample = PlaybackSample(playing = true, index = 4, ended = false, frame = 3310)
        assertFalse(PlaybackSample.changed(sample, sample))
        assertTrue(PlaybackSample.changed(sample, sample.copy(index = 5)))
        assertTrue(PlaybackSample.changed(null, sample))
    }

    @Test fun sessionEndsAfterTheLastSentence() {
        assertEquals(
            Player.STATE_ENDED,
            Media3PcmReadAloudPlayer.sessionPlaybackState(
                hasSession = true,
                playlistEmpty = false,
                isEnded = true,
                hasPreparedSnapshot = true,
                isPlaying = false,
            ),
        )
    }

    @Test fun sessionIsReadyOncePcmIsPreparedOrAlreadyPlaying() {
        assertEquals(
            Player.STATE_READY,
            Media3PcmReadAloudPlayer.sessionPlaybackState(
                hasSession = true,
                playlistEmpty = false,
                isEnded = false,
                hasPreparedSnapshot = true,
                isPlaying = false,
            ),
        )
        assertEquals(
            Player.STATE_READY,
            Media3PcmReadAloudPlayer.sessionPlaybackState(
                hasSession = true,
                playlistEmpty = false,
                isEnded = false,
                hasPreparedSnapshot = false,
                isPlaying = true,
            ),
        )
    }

    @Test fun sessionBuffersWhileWaitingForPcm() {
        assertEquals(
            Player.STATE_BUFFERING,
            Media3PcmReadAloudPlayer.sessionPlaybackState(
                hasSession = true,
                playlistEmpty = false,
                isEnded = false,
                hasPreparedSnapshot = false,
                isPlaying = false,
            ),
        )
    }

    @Test fun stubPlayerTransitionsPlayPauseSkipAndClose() = runBlocking {
        val player = StubReadAloudPlayer()
        assertFalse(player.isPlaying.first())
        assertEquals(0, player.currentSentenceIndex.first())
        player.load(emptyList())
        player.play()
        assertTrue(player.isPlaying.first())
        player.skipToSentence(2)
        assertEquals(2, player.currentSentenceIndex.first())
        player.setSpeed(1.25f)
        player.setPitch(0.9f)
        assertEquals(1.25f, player.playbackSpeed.first())
        assertEquals(0.9f, player.playbackPitch.first())
        player.pause()
        assertFalse(player.isPlaying.first())
        player.play()
        player.close()
        assertFalse(player.isPlaying.first())
    }

    @Test fun aDeniedNotificationPermissionStillPromotesTheService() {
        assertTrue(ForegroundPlayback.promote(playbackActive = true, notificationsAllowed = false))
        assertTrue(ForegroundPlayback.promote(playbackActive = true, notificationsAllowed = true))
        assertFalse(ForegroundPlayback.promote(playbackActive = false, notificationsAllowed = true))
    }

    @Test fun aPauseDoesNotReloadTheSameChapter() {
        val chapter = listOf("Alice was beginning.", "The rabbit was late.")
        assertTrue(samePreparedSpeech(chapter, chapter))
        assertFalse(samePreparedSpeech(chapter, listOf("Next chapter.")))
        assertFalse(samePreparedSpeech(chapter, chapter + "More."))
    }
}
