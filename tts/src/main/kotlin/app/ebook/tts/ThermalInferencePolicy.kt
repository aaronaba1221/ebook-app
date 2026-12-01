// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts

/**
 * Thermal throttle for on-device TTS.
 *
 * Status codes match [android.os.PowerManager] (`THERMAL_STATUS_*`). At
 * MODERATE (2) or hotter the applied regime drops inference from
 * [COOL_THREADS] (2) to [HOT_THREADS] (1) and turns N+1 prefetch off.
 * LIGHT (1) and NONE (0) restore both. Four threads is never the default.
 *
 * One-sample hysteresis: the first status that disagrees with the applied
 * regime is remembered and not applied. A second consecutive sample of that
 * same regime commits it. A sample that returns to the applied regime clears
 * the pending change, so LIGHT/MODERATE flapping does not rebuild inference
 * or toggle prefetch.
 *
 * [applyInitial] commits the current reading immediately. The platform listener
 * only fires on later changes, so a phone that is already MODERATE at startup
 * would otherwise wait forever for a confirming sample.
 *
 * This object only stores the decision. Callers must not recreate the speech
 * engine from the thermal callback; they read [snapshot] on the next clause.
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

    private val lock = Any()
    private var appliedThrottled = false
    private var pendingThrottled: Boolean? = null
    private var thermalStatus: Int = STATUS_NONE

    fun snapshot(): Snapshot = synchronized(lock) { currentLocked() }

    fun applyInitial(status: Int) {
        synchronized(lock) {
            thermalStatus = status
            appliedThrottled = isHot(status)
            pendingThrottled = null
        }
    }

    /**
     * @return true when the applied thread count and prefetch flag change.
     * A pending sample that does not commit returns false.
     */
    fun onStatus(status: Int): Boolean = synchronized(lock) {
        thermalStatus = status
        val wantThrottle = isHot(status)
        if (wantThrottle == appliedThrottled) {
            pendingThrottled = null
            return false
        }
        if (pendingThrottled == wantThrottle) {
            appliedThrottled = wantThrottle
            pendingThrottled = null
            return true
        }
        pendingThrottled = wantThrottle
        return false
    }

    private fun currentLocked(): Snapshot {
        val throttled = appliedThrottled
        return Snapshot(
            numThreads = if (throttled) hotThreads else coolThreads,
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
