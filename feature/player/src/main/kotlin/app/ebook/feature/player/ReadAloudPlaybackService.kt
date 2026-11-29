// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

import android.app.Service
import android.content.Intent
import android.os.IBinder

/**
 * STUB in-app read-aloud foreground service.
 *
 * Intended superclass once Media3 1.11.1 is on the classpath and
 * `gradle/verification-metadata.xml` has been updated:
 * `androidx.media3.session.MediaSessionService`
 * ([guide](https://developer.android.com/media/media3/session/background-playback),
 * last updated 2026-11-20).
 *
 * The full build will:
 * - construct the [PcmReadAloudPlayer] (a [androidx.media3.common.SimpleBasePlayer]) and a
 *   [androidx.media3.session.MediaSession] in [onCreate], release both in [onDestroy]
 * - return the session from `onGetSession`
 * - let MediaSessionService post the MediaStyle notification and call `startForeground` with
 *   `FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK`
 * - start playback only from a user action (never from `BOOT_COMPLETED`; Android 15+ forbids
 *   launching a mediaPlayback FGS from that receiver)
 *
 * This stub extends [Service] so `:feature:player` compiles without resolving Media3 (the box
 * is mid-sherpa build; adding androidx.media3 would require a verification-metadata rewrite).
 * The manifest already declares the Media3 intent filter and `foregroundServiceType`.
 */
class ReadAloudPlaybackService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // This stub is not yet a real MediaSessionService and never calls startForeground.
        // Stop immediately so a startForegroundService / startService from a system or
        // test client cannot trip the Android 12+ FGS timeout. The full build will
        // let MediaSessionService promote the FGS when playback actually starts.
        stopSelf(startId)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
    }
}
