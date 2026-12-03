// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

/** Time source for the highlight. Tests and the Readium spike use [ManualClock]. */
fun interface ReaderClock {
    fun nowMs(): Long
}

/** Wall clock for the session. The spike and the tests use [ManualClock] instead. */
class SystemReaderClock : ReaderClock {
    override fun nowMs(): Long = android.os.SystemClock.uptimeMillis()
}

/** A clock that moves only when [advance] is called. */
class ManualClock(startMs: Long = 0L) : ReaderClock {
    var now: Long = startMs
        private set

    override fun nowMs(): Long = now

    fun advance(ms: Long) {
        now += ms
    }
}

/**
 * Maps a fake or real clock onto a character offset in the text the navigator displayed.
 * The AudioTrack timestamp clock is a later phase; this one is driven by [ReaderClock].
 */
object HighlightClock {
    fun offset(clock: ReaderClock, startedAtMs: Long, durationMs: Long, length: Int): Int {
        if (length <= 0) return 0
        if (durationMs <= 0) return 0
        val elapsed = (clock.nowMs() - startedAtMs).coerceAtLeast(0L)
        val fraction = (elapsed.toDouble() / durationMs).coerceIn(0.0, 1.0)
        val last = length - 1
        return (length * fraction).toInt().coerceIn(0, last)
    }
}
