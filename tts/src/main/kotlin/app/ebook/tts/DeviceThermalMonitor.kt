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
 * The listener updates the policy and, only when the applied regime actually
 * changes, runs [ThermalInferencePolicy.onAppliedChange]. It does not create
 * or destroy a speech engine. A LIGHT or NONE callback only arms a restore.
 * The next clause re-reads `PowerManager.currentThermalStatus` through
 * [ThermalInferencePolicy.currentStatus].
 *
 * Thermal status exists from API 29. [listens] is false below that, the
 * listener is not registered, and the policy stays at 2 threads with prefetch
 * on. The listener type lives in [Api29] so this class can still load on minSdk 26.
 */
class DeviceThermalMonitor(
    context: Context,
    private val policy: ThermalInferencePolicy,
    onAppliedChange: () -> Unit = {},
) : AutoCloseable {
    private var subscription: AutoCloseable? = null

    init {
        policy.onAppliedChange = onAppliedChange
        if (listens(Build.VERSION.SDK_INT)) {
            subscription = try {
                Api29.subscribe(context, policy)
            } catch (_: Throwable) {
                null
            }
        }
    }

    override fun close() {
        policy.currentStatus = null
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
        ): AutoCloseable {
            val powerManager = context.getSystemService(PowerManager::class.java)
                ?: return AutoCloseable { }
            policy.currentStatus = { powerManager.currentThermalStatus }
            policy.applyInitial(powerManager.currentThermalStatus)
            val executor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "tts-thermal").apply { isDaemon = true }
            }
            val listener = PowerManager.OnThermalStatusChangedListener { status ->
                // Policy only. Do not recreate OfflineTts / OwnerVoiceEngine here.
                if (policy.onListenerStatus(status)) {
                    policy.dispatchAppliedChange()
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

    companion object {
        /** Thermal status and its listener exist from API 29. Below that, stay cool. */
        fun listens(sdkInt: Int): Boolean = sdkInt >= Build.VERSION_CODES.Q
    }
}
