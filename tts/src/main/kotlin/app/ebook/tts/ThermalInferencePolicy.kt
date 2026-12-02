// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts

/**
 * Thermal throttle for on-device TTS.
 *
 * Status codes match [android.os.PowerManager] (`THERMAL_STATUS_*`). MODERATE (2)
 * or hotter turns N+1 prefetch off. The native session stays at [COOL_THREADS]
 * (2). Rebuilding it mid-book reloads the 64 MiB model. LIGHT (1) and NONE (0)
 * restore prefetch only. Four threads is never the default.
 *
 * [android.os.PowerManager.OnThermalStatusChangedListener] runs when the status
 * changes, not while it stays put. A second listener event of the same regime
 * therefore never arrives if the phone sits at MODERATE or at LIGHT. Dropping
 * waits for no second event: the first listener report at MODERATE or hotter
 * throttles immediately. Restoring does not: a LIGHT or NONE listener event
 * only arms a restore. The confirming sample is [sampleAtClause], which
 * re-reads [currentStatus] (`PowerManager.currentThermalStatus`) on the next
 * clause. If that read is still LIGHT or NONE, threads and prefetch come back.
 * If it is hot again, the pending restore is dropped and nothing is rebuilt.
 *
 * [applyInitial] commits the status observed at listener registration
 * immediately, including an already-hot phone. Callers must not recreate the
 * speech engine from the thermal callback. [snapshot] is what the next clause
 * uses, and the native session is rebuilt only when the applied thread count
 * changed.
 *
 * When [currentStatus] is null (API 28 and below, or no monitor), listener
 * events are the only input. [sampleAtClause] then does nothing and the policy
 * stays at 2 threads with prefetch on unless [applyInitial] or a listener
 * event said otherwise. Production installs no listener below API 29.
 */
class ThermalInferencePolicy(
    private val coolThreads: Int = COOL_THREADS,
    private val hotThreads: Int = HOT_THREADS,
) {
    data class Snapshot(
        val numThreads: Int,
        val prefetchEnabled: Boolean,
        val throttled: Boolean,
        val thermalStatus: Int,
    )

    /**
     * Live `PowerManager.currentThermalStatus`, or null when the thermal API
     * is absent. [DeviceThermalMonitor] installs this on API 29+.
     */
    @Volatile var currentStatus: (() -> Int?)? = null

    /**
     * Invoked by [dispatchAppliedChange] after the applied thread count or
     * prefetch flag changes. Must not rebuild the native session, and must
     * not call back into synthesis on this stack.
     */
    @Volatile var onAppliedChange: (() -> Unit)? = null

    init {
        require(hotThreads >= 1)
    }

    private val lock = Any()
    private var appliedThrottled = false
    private var pendingRestore = false
    private var thermalStatus: Int = STATUS_NONE

    fun snapshot(): Snapshot = synchronized(lock) { currentLocked() }

    fun applyInitial(status: Int) {
        synchronized(lock) {
            thermalStatus = status
            appliedThrottled = isHot(status)
            pendingRestore = false
        }
    }

    /**
     * One [android.os.PowerManager.OnThermalStatusChangedListener] delivery.
     * Hot status throttles immediately. Cool status only arms a restore.
     *
     * @return true when the applied thread count and prefetch flag change.
     */
    fun onListenerStatus(status: Int): Boolean = synchronized(lock) {
        thermalStatus = status
        if (isHot(status)) {
            pendingRestore = false
            if (!appliedThrottled) {
                appliedThrottled = true
                return true
            }
            return false
        }
        if (!appliedThrottled) {
            pendingRestore = false
            return false
        }
        pendingRestore = true
        return false
    }

    /**
     * Re-read [currentStatus] at the start of a clause. This is the confirming
     * sample for a pending restore, not a second listener event.
     *
     * @return true when the applied regime changes.
     */
    fun sampleAtClause(): Boolean {
        val read = try {
            currentStatus?.invoke()
        } catch (_: Throwable) {
            null
        } ?: return false
        return onClauseSample(read)
    }

    /**
     * Same decision as [sampleAtClause] for a status the caller already read.
     * A cool reading restores only when a listener event has armed [pendingRestore].
     * A hot reading throttles immediately and cancels a pending restore.
     */
    fun onClauseSample(status: Int): Boolean = synchronized(lock) {
        thermalStatus = status
        if (isHot(status)) {
            pendingRestore = false
            if (!appliedThrottled) {
                appliedThrottled = true
                return true
            }
            return false
        }
        if (appliedThrottled && pendingRestore) {
            appliedThrottled = false
            pendingRestore = false
            return true
        }
        return false
    }

    fun dispatchAppliedChange() {
        try {
            onAppliedChange?.invoke()
        } catch (_: Throwable) {
            // The next clause still observes [snapshot].
        }
    }

    private fun currentLocked(): Snapshot {
        val throttled = appliedThrottled
        return Snapshot(
            // Thread count stays at the cool value so the OfflineTts session is not
            // closed and reopened when the phone warms up. Only prefetch changes.
            numThreads = coolThreads,
            prefetchEnabled = !throttled,
            throttled = throttled,
            thermalStatus = thermalStatus,
        )
    }

    companion object {
        const val COOL_THREADS = 2
        const val HOT_THREADS = 1

        /** [android.os.PowerManager.THERMAL_STATUS_NONE] */
        const val STATUS_NONE = 0

        /** [android.os.PowerManager.THERMAL_STATUS_LIGHT] */
        const val STATUS_LIGHT = 1

        /** [android.os.PowerManager.THERMAL_STATUS_MODERATE] */
        const val STATUS_MODERATE = 2

        /** [android.os.PowerManager.THERMAL_STATUS_SEVERE] */
        const val STATUS_SEVERE = 3

        fun isHot(status: Int): Boolean = status >= STATUS_MODERATE
    }
}
