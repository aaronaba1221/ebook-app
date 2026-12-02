// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.engines

/**
 * Maps the UI playback rate onto sherpa-onnx `GenerationConfig.speed`.
 *
 * sherpa 2.0.3 uses `length_scale = 1/speed` whenever speed is not 1, which
 * replaces the VITS length_scale (1.08). Passing the UI rate straight through
 * makes 1.05× about 13% faster than the neighbouring 1.0× setting. Speed 1
 * stays 1 so the model keeps 1.08. Any other rate is `ui / lengthScale`, nudged
 * off 1.0 if the division lands there.
 */
object SherpaSpeed {
    fun engineSpeed(uiRate: Float, lengthScale: Float): Float {
        if (uiRate == 1f) return 1f
        val scale = lengthScale.takeIf { it > 0f } ?: 1f
        val mapped = uiRate / scale
        return if (mapped == 1f) 1.001f else mapped
    }
}
