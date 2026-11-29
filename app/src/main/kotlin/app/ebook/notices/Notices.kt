// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.notices

import app.ebook.flavor.FlavorNotices

/** One entry on the open-source notices screen. */
data class Notice(val component: String, val license: String, val text: String)

/** Notices shared by both flavors. Generated from ocr/LICENSES.md section G, LICENSES.md (E1), NOTICE, and Echo's licence audit. */
object Notices {
    const val IJG_LINE = "This software is based in part on the work of the Independent JPEG Group."

    val common: List<Notice> = listOf(
        Notice(
            "Ebook Reader", "GPL-3.0-or-later (with a section 7 permission for Google ML Kit in the Play build; finalized as is by the copyright holder, 2026-11-29; risk accepted without counsel review; attribution review still open)",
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
        Notice(
            "espeak-ng-generated pronunciation lexicon (data only, exception E1)",
            "GPL-3.0-or-later",
            "English pronunciation lexicon generated at build time by running espeak-ng over a word list, " +
                "using espeak-ng 1.52.0.1 as bundled in piper-tts 1.8.0 (pinned; exact upstream commit UNVERIFIED). " +
                "Treated conservatively as data derived from espeak-ng. Ships as a separate data asset in " +
                "tts/src/main/assets/voice/lexicon/ in both flavors (recorded exception E1 in LICENSES.md). " +
                "The espeak-ng runtime, espeak-ng-data, and espeak-ng code are not included. This file is NOT " +
                "covered by the section 7 ML Kit permission. See lexicon.LICENSE and voice/LICENSE_AUDIT.md section D.",
        ),
        Notice(
            "sherpa-onnx 2.0.3",
            "Apache-2.0",
            "https://github.com/k2-fsa/sherpa-onnx. Copyright is stated per source file, e.g. " +
                "\"Copyright (c) 2023 Xiaomi Corporation\" (sherpa-onnx/csrc/offline-tts.cc). The v2.0.3 tree has " +
                "no NOTICE file, so there is no NOTICE text to reproduce. Statically linked into " +
                "libsherpa-onnx-jni.so: kaldi-native-fbank 1.23.1, kaldi-decoder 0.4.0, simple-sentencepiece 0.7, " +
                "openfst/kaldifst (all Apache-2.0), nlohmann/json 3.12.0 (MIT); their copyright lines to be " +
                "generated from their LICENSE files (TODO).",
        ),
        Notice(
            "g2p_en (out-of-vocabulary pronunciation model)",
            "Apache-2.0",
            "https://github.com/Kyubyong/g2p, authors Kyubyong Park and Jongseok Kim (setup.py; its LICENSE.txt " +
                "carries no copyright line). Used as the out-of-vocabulary pronunciation model in both flavors. " +
                "Changes: the GRU inference is ported to Kotlin, only the 3.3 MB checkpoint20.npz weights are used " +
                "(no NLTK). The model is trained on CMUdict.",
        ),
        Notice("AndroidX, Jetpack Compose, Kotlin, kotlinx", "Apache-2.0", "Copyright The Android Open Source Project / JetBrains s.r.o."),
        Notice("MaterialKolor material-color-utilities", "MIT and Apache-2.0", "Copyright Jordon de Hoog; Material Color Utilities copyright Google LLC."),
    )

    /** Everything shown on the notices screen for this build's flavor. */
    val all: List<Notice> get() = common + FlavorNotices.entries
}
