// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts

import android.os.Build

/**
 * Guards access to sherpa-onnx JNI (`libsherpa-onnx-jni.so`).
 *
 * The APK only ships that library for [SHIPPED_ABIS] (arm64-v8a and x86_64).
 * `com.k2fsa.sherpa.onnx.OfflineTts` loads it in a static initializer, which
 * throws [UnsatisfiedLinkError] on 32-bit ABIs. Callers in `:tts` / `:feature:player`
 * must consult [status] (or [isAvailable]) and must not touch `OfflineTts` when
 * the status is [Status.Unavailable]. This helper also attempts a lazy
 * [System.loadLibrary] itself so a missing `.so` becomes [Status.Unavailable]
 * instead of a crash. `OfflineTts`'s static initializer also catches
 * [UnsatisfiedLinkError], so an accidental class load on an ABI without the
 * `.so` is safe; do not call its native methods unless [isAvailable] is true.
 *
 * DESIGN.md §12: if the owner-voice engine is unavailable, the in-app player
 * falls back through [SpeechEngineRegistry] (then system TTS). In-app
 * read-aloud does not go through [app.ebook.tts.service.ClonedVoiceTtsService].
 */
class SherpaJni(
    private val supportedAbis: Array<out String>,
    private val loadLibrary: (String) -> Unit,
) {
    sealed interface Status {
        data object Ready : Status
        data class Unavailable(val reason: String) : Status
    }

    private val lock = Any()
    private var cached: Status? = null

    fun status(): Status = synchronized(lock) {
        cached ?: compute().also { cached = it }
    }

    fun isAvailable(): Boolean = status() is Status.Ready

    private fun compute(): Status {
        if (supportedAbis.none { it in SHIPPED_ABIS }) {
            val listed = supportedAbis.joinToString().ifEmpty { "(none)" }
            return Status.Unavailable(
                "On-device voice is unavailable on this ABI ($listed). " +
                    "The app ships sherpa-onnx JNI only for ${SHIPPED_ABIS.joinToString()}.",
            )
        }
        return try {
            loadLibrary(LIBRARY_NAME)
            Status.Ready
        } catch (e: UnsatisfiedLinkError) {
            Status.Unavailable(
                "On-device voice is unavailable (failed to load $LIBRARY_NAME: ${e.message}).",
            )
        }
    }

    companion object {
        const val LIBRARY_NAME = "sherpa-onnx-jni"
        val SHIPPED_ABIS: Set<String> = setOf("arm64-v8a", "x86_64")

        fun system(
            supportedAbis: Array<out String> = Build.SUPPORTED_ABIS,
            loadLibrary: (String) -> Unit = { System.loadLibrary(it) },
        ): SherpaJni = SherpaJni(supportedAbis, loadLibrary)
    }
}
