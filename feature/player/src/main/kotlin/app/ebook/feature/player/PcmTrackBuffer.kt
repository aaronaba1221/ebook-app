// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

/**
 * PCM the controller has handed over, split into samples a track has accepted
 * and samples still waiting. A short write (a paused track returning 0, or a
 * partial count) commits only the accepted prefix.
 */
internal class PcmTrackBuffer {
    private var committed = ShortArray(0)
    private var pending = ShortArray(0)

    val committedFrames: Int get() = committed.size
    val pendingFrames: Int get() = pending.size
    val hasUnwritten: Boolean get() = pending.isNotEmpty()

    fun copyCommitted(): ShortArray = committed.copyOf()

    fun copyPending(): ShortArray = pending.copyOf()

    /** At most [limit] pending samples, the slice a blocking write should take. */
    fun copyPending(limit: Int): ShortArray {
        if (pending.isEmpty() || limit <= 0) return ShortArray(0)
        return if (pending.size <= limit) pending.copyOf() else pending.copyOf(limit)
    }

    /** Moves the first [count] pending samples into the committed buffer. */
    fun commitPrefix(count: Int) {
        if (count <= 0 || pending.isEmpty()) return
        val take = count.coerceAtMost(pending.size)
        committed = concat(committed, pending.copyOfRange(0, take))
        pending = if (take >= pending.size) ShortArray(0) else pending.copyOfRange(take, pending.size)
    }

    fun enqueue(samples: ShortArray) {
        if (samples.isEmpty()) return
        pending = concat(pending, samples)
    }

    /** Drops both queues and stages [samples] as not yet written. */
    fun replace(samples: ShortArray) {
        committed = ShortArray(0)
        pending = samples.copyOf()
    }

    fun clear() {
        committed = ShortArray(0)
        pending = ShortArray(0)
    }

    /**
     * Pushes [pending] through [write]. [write] is `write(buffer, offset, count)`
     * and returns how many samples were accepted, or a non-positive count to stop.
     * Returns when pending is empty or the track stops accepting.
     */
    fun drain(write: (ShortArray, Int, Int) -> Int) {
        while (pending.isNotEmpty()) {
            val n = write(pending, 0, pending.size)
            if (n <= 0) return
            val take = n.coerceAtMost(pending.size)
            committed = concat(committed, pending.copyOfRange(0, take))
            pending = if (take >= pending.size) ShortArray(0) else pending.copyOfRange(take, pending.size)
        }
    }

    private fun concat(head: ShortArray, tail: ShortArray): ShortArray {
        if (head.isEmpty()) return tail.copyOf()
        if (tail.isEmpty()) return head
        val out = ShortArray(head.size + tail.size)
        head.copyInto(out)
        tail.copyInto(out, head.size)
        return out
    }
}
