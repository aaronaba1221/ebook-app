// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts

import android.content.Context
import android.os.Build
import android.os.PowerManager
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Feeds [ThermalInferencePolicy] from [PowerManager]'s thermal listener.
 *
 * The callback updates the policy and, only when the applied regime actually
 * changes, runs [onAppliedChange]. It does not create or destroy a speech
 * engine. [OwnerVoiceEngine] reads the snapshot on the next clause and rebuilds
 * the native session only when the thread count changed.
 *
 * Thermal status exists from API 29. On older devices the policy stays at the
 * cool defaults (2 threads, prefetch on). The listener type lives in [Api29]
 * so this class can still load on minSdk 26.
 */
class DeviceThermalMonitor(
    context: Context,
    private val policy: ThermalInferencePolicy,
    private val onAppliedChange: () -> Unit = {},
) : AutoCloseable {
    private var subscription: AutoCloseable? = null

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            subscription = try {
                Api29.subscribe(context, policy, onAppliedChange)
            } catch (_: Throwable) {
                null
            }
        }
    }

    override fun close() {
        try {
            subscription?.close()
        } catch (_: Throwable) {
            // Best-effort unregistration.
        }
        subscription = null
    }

    private object Api29 {
        @android.annotation.SuppressLint("NewApi")
        fun subscribe(
            context: Context,
            policy: ThermalInferencePolicy,
            onAppliedChange: () -> Unit,
        ): AutoCloseable {
            val powerManager = context.getSystemService(PowerManager::class.java)
                ?: return AutoCloseable { }
            policy.applyInitial(powerManager.currentThermalStatus)
            val executor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "tts-thermal").apply { isDaemon = true }
            }
            val listener = PowerManager.OnThermalStatusChangedListener { status ->
                // Policy only. Do not recreate OfflineTts / OwnerVoiceEngine here.
                if (policy.onStatus(status)) {
                    try {
                        onAppliedChange()
                    } catch (_: Throwable) {
                        // The next clause still observes [policy].
                    }
                }
            }
            return try {
                powerManager.addThermalStatusListener(executor, listener)
                AutoCloseable {
                    try {
                        powerManager.removeThermalStatusListener(listener)
                    } catch (_: Throwable) {
                        // Already unregistered, or the process is tearing down.
                    }
                    executor.shutdownNow()
                }
            } catch (t: Throwable) {
                executor.shutdownNow()
                throw t
            }
        }
    }
}
