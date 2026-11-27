// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.notices

import app.ebook.flavor.FlavorNotices

/** One entry on the open-source notices screen. */
data class Notice(val component: String, val license: String, val text: String)

/** Notices shared by both flavors. Generated from ocr/LICENSES.md section G and Echo's licence audit (section 5). */
object Notices {
    const val IJG_LINE = "This software is based in part on the work of the Independent JPEG Group."

    val common: List<Notice> = listOf(
        Notice(
            "Ebook Reader", "GPL-3.0-or-later (with a section 7 permission for Google ML Kit in the Play build; DRAFT, needs legal review)",
            "This program is free software: you can redistribute it and/or modify it under the terms of the GNU General " +
                "Public License as published by the Free Software Foundation, either version 3 of the License, or (at your " +
                "option) any later version. See LICENSE.",
        ),
        Notice("libjpeg 9f (in Tesseract4Android)", "IJG License", IJG_LINE),
        Notice(
            "libpng 1.6.48 (in Tesseract4Android)", "PNG Reference Library License version 2",
            "Copyright (c) 1995-2025 The PNG Reference Library Authors. Copyright (c) 2018-2025 Cosmin Truta. " +
                "Copyright (c) 2000-2002, 2004, 2006-2018 Glenn Randers-Pehrson. Copyright (c) 1996-1997 Andreas Dilger. " +
                "Copyright (c) 1995-1996 Guy Eric Schalnat, Group 42, Inc.",
        ),
        Notice("Tesseract4Android 4.9.0, Tesseract 5.5.1, Leptonica 1.85.0", "Apache-2.0 / BSD-2-Clause (Leptonica)", "See the NOTICE file."),
        Notice(
            "Voice model base: Piper en_US-hifi_tts_92-medium", "CC BY 4.0",
            "This voice was fine-tuned from the Piper en_US-hifi_tts_92-medium base checkpoint " +
                "(https://huggingface.co/datasets/rhasspy/piper-checkpoints), which was trained on reader 92 (Cori Samuel) " +
                "of the Hi-Fi Multi-Speaker English TTS Dataset, (c) NVIDIA Corporation, Bakhturina, Lavrukhin, Ginsburg & " +
                "Zhang, \"Hi-Fi Multi-Speaker English TTS Dataset\", Interspeech 2021 (https://www.openslr.org/109/), " +
                "licensed under CC BY 4.0 (https://creativecommons.org/licenses/by/4.0/). The recordings are from LibriVox " +
                "public-domain audiobooks and texts from Project Gutenberg. Changes: the model was further trained " +
                "(fine-tuned) on additional speech and exported to ONNX. No endorsement by the licensors is implied. " +
                "Provided \"as is\", without warranty.",
        ),
        Notice("AndroidX, Jetpack Compose, Kotlin, kotlinx", "Apache-2.0", "Copyright The Android Open Source Project / JetBrains s.r.o."),
        Notice("MaterialKolor material-color-utilities", "MIT and Apache-2.0", "Copyright Jordon de Hoog; Material Color Utilities copyright Google LLC."),
    )

    /** Everything shown on the notices screen for this build's flavor. */
    val all: List<Notice> get() = common + FlavorNotices.entries
}
