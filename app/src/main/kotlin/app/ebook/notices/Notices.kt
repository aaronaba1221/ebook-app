// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.notices

import app.ebook.flavor.FlavorNotices

/** One entry on the open-source notices screen. */
data class Notice(val component: String, val license: String, val text: String)

/** Notices shared by both flavors. Generated from ocr/LICENSES.md section G, LICENSES.md (E1), NOTICE, and Echo's licence audit. */
object Notices {
    const val IJG_LINE = "This software is based in part on the work of the Independent JPEG Group."

    const val APP_LICENSE = "GPL-3.0-or-later (with a section 7 permission for Google ML Kit in the Play build; finalized as is by the copyright holder, 2026-11-29; risk accepted without counsel review; attribution review still open)"

    fun appLicenseNotice(licenseText: String) = Notice("Ebook Reader", APP_LICENSE, licenseText)

    fun common(packaged: PackagedLicenses): List<Notice> = listOf(
        Notice("libjpeg 9f (in Tesseract4Android)", "IJG License", IJG_LINE + "\n\n" + packaged.libjpegIjg),
        Notice(
            "libpng 1.6.48 (in Tesseract4Android)", "PNG Reference Library License version 2",
            packaged.libpng,
        ),
        Notice("Tesseract4Android 4.9.0 and Tesseract 5.5.1", "Apache-2.0", packaged.apache20),
        Notice("Leptonica 1.85.0 (in Tesseract4Android)", "BSD-2-Clause (Leptonica licence)", packaged.leptonicaBsd2),
        Notice("NOTICE (third-party attributions)", "This product's NOTICE file", packaged.notice),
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
            "Narrator (AI cloned voice)",
            "Fine-tune of the Piper en_US-hifi_tts_92-medium base (CC BY 4.0 attribution above); speaker's own recordings",
            "This is an AI-generated synthetic voice, cloned with the speaker's consent. It is not a quality-certified release. " +
                "It was fine-tuned from en_US-hifi_tts_92-medium (see the previous notice) on the speaker's recordings. " +
                "The in-app consent record is unchanged. Shipped in both flavors as model.ort (sha256-pinned, " +
                "installed at build time by scripts/sync-voice-model.sh) plus tokens.txt and clusters.json. " +
                "Default length_scale 1.08. No UTMOS, WER or similarity figures are claimed here. " +
                "See tts/src/main/assets/voice/candidate/MODEL_CARD.md.",
        ),
        Notice(
            "Piper training code (OHF-Voice/piper1-gpl, not shipped)",
            "GPL-3.0-or-later",
            "The run-5090 fine-tune was trained with OHF-Voice/piper1-gpl " +
                "(https://github.com/OHF-Voice/piper1-gpl), commit " +
                "6aacdbc98eda4b1cb81d960bef7c7fae710b13fd, licence GPL-3.0-or-later " +
                "(setup.py and COPYING, checked 2026-11-29). This trainer is not included in the APK. " +
                "Piper's docs/LICENSING.md (read 2026-11-29) states that the project licence covers " +
                "the engine and repository code and makes no licence grant of its own over voice models.",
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
            "sherpa-onnx 2.0.3 (from source)",
            "Apache-2.0",
            "https://github.com/k2-fsa/sherpa-onnx. Built from source at tag v2.0.3 " +
                "(38016c6e0622e90bf417c35e8b47e0eb805af417) for arm64-v8a and x86_64. Copyright is stated per " +
                "source file, e.g. \"Copyright (c) 2023 Xiaomi Corporation\" (sherpa-onnx/csrc/offline-tts.cc). " +
                "The v2.0.3 tree has no NOTICE file. Statically linked into libsherpa-onnx-jni.so: " +
                "kaldi-native-fbank 1.23.1, kaldi-decoder 0.4.0, simple-sentencepiece 0.7, openfst/kaldifst " +
                "(all Apache-2.0), nlohmann/json 3.12.0 (MIT). Upstream LICENSE:\n\n" + packaged.sherpaOnnx,
        ),
        Notice(
            "ONNX Runtime 1.28.0 (from-source minimal, reduced ops)",
            "MIT",
            "Built from source (tag v1.28.0) together with sherpa-onnx, not taken from the sherpa-onnx " +
                "Android AAR. The MIT licence and ThirdPartyNotices.txt are taken from that ORT 1.28.0 source " +
                "tree and packaged as assets/licenses/LICENSE.onnxruntime and " +
                "assets/licenses/ThirdPartyNotices.onnxruntime.txt.\n\n" +
                packaged.onnxruntime + "\n\n" + packaged.onnxruntimeThirdPartyNotices,
        ),
        Notice(
            "g2p_en (out-of-vocabulary pronunciation model)",
            "Apache-2.0",
            "https://github.com/Kyubyong/g2p, authors Kyubyong Park and Jongseok Kim (setup.py; its LICENSE.txt " +
                "carries no copyright line). Used as the out-of-vocabulary pronunciation model in both flavors. " +
                "Changes: the GRU inference is ported to Kotlin in :tts; only the 3.3 MB checkpoint20.npz weights " +
                "are shipped (tts/src/main/assets/voice/g2p/; no NLTK). The model is trained on CMUdict.",
        ),
        Notice(
            "Art themes (Midnight Stacks and five other worlds)",
            "GPL-3.0-or-later",
            "Original painterly-splat diorama worlds bundled in :ui:theme (stills and 48-frame " +
                "loops at 12 fps). Midnight Stacks (amber #FFB02E) is the default. See ui/LICENSES.md.",
        ),
        Notice(
            "Launcher icon (Read by Firelight)",
            "GPL-3.0-or-later",
            "Original launcher art, 'Read by Firelight' (Midnight Stacks). The adaptive icon " +
                "ships in both flavours; the Play store 512 px asset is not packaged in the APK.",
        ),
        Notice(
            "AndroidX, Jetpack Compose, Kotlin, kotlinx",
            "Apache-2.0",
            "Copyright The Android Open Source Project / JetBrains s.r.o. This entry also covers " +
                "the transitive runtime libraries those components pull in (Guava, Okio, JSpecify, " +
                "Poko, Error Prone annotations, J2ObjC annotations, and JSR-330 / javax.inject).",
        ),
        Notice(
            "Readium Kotlin Toolkit 3.4.0",
            "BSD-3-Clause",
            "org.readium.kotlin-toolkit:readium-shared, readium-streamer and readium-navigator 3.4.0 " +
                "(https://github.com/readium/kotlin-toolkit, Copyright Readium Foundation and contributors). " +
                "The EPUB navigator is an experimental reader behind a setting that defaults to off. " +
                "readium-lcp is not included, and this app does not remove Readium LCP or Adobe ADEPT. " +
                "readium-adapter-pdfium is not included. " +
                "BSD-3-Clause: redistribution in source and binary forms is allowed when the copyright notice, " +
                "the conditions, and the disclaimer are retained. The full licence is " +
                "https://github.com/readium/kotlin-toolkit/blob/3.4.0/LICENSE.",
        ),
        Notice(
            "jsoup 1.23.2",
            "MIT",
            "org.jsoup:jsoup is pulled in by Readium to parse EPUB HTML. Copyright (c) Jonathan Hedley. MIT License.",
        ),
        Notice(
            "Timber 5.0.1",
            "Apache-2.0",
            "com.jakewharton.timber:timber is Readium's logging API. Copyright Jake Wharton. Apache License 2.0.",
        ),
        Notice(
            "Koi 0.5.5",
            "Apache-2.0",
            "com.mcxiaoke.koi:core is a small Kotlin helper pulled in by Readium's streamer. " +
                "Copyright Xiaoke Zhang. Apache License 2.0. Its deprecated Android Support library is excluded; " +
                "the app does not ship com.android.support.",
        ),
        Notice(
            "desugar_jdk_libs 2.1.5",
            "GPL-2.0-with-classpath-exception",
            "com.android.tools:desugar_jdk_libs rewrites newer Java library calls so Readium can run on minSdk 26. " +
                "The POM names the licence as the GNU General Public License, version 2, with the Classpath Exception " +
                "(https://github.com/google/desugar_jdk_libs/blob/master/LICENSE). It is a Java library, not a native binary.",
        ),
        Notice("MaterialKolor material-color-utilities", "MIT and Apache-2.0", "Copyright Jordon de Hoog; Material Color Utilities copyright Google LLC."),
        Notice(
            "junrar 8.1.2",
            "UnRAR license (owner-accepted 2026-12-01)",
            "com.github.junrar:junrar 8.1.2 extracts clear CBR comics. The UnRAR licence forbids using the code to recreate the RAR compressor. " +
                "Aaron accepted that licence on 2026-12-01. Password-protected archives are refused and no password is supplied. " +
                "https://github.com/junrar/junrar/blob/v8.1.2/LICENSE",
        ),
        Notice(
            "SLF4J 2.0.17",
            "MIT",
            "org.slf4j:slf4j-api is the logging API pulled in by junrar. Copyright (c) 2004-2023 QOS.ch. MIT License.",
        ),
        Notice(
            "libmobi 0.12",
            "LGPL-3.0-or-later (owner-accepted 2026-12-01)",
            "libmobi 0.12 (commit 85dcfe803fc2a21020ddcf15c3eb66b93d388add) reads DRM-free MOBI, AZW3, and KF8, including HUFF/CDIC. " +
                "Built from source with USE_ENCRYPTION off, so the decryption sources are not compiled. " +
                "Aaron accepted the LGPL-3.0-or-later risk on 2026-12-01. Encrypted Kindle files are refused.",
        ),
        Notice(
            "DjVuLibre 3.5.27",
            "GPL-2.0-or-later (owner-accepted 2026-12-01)",
            "DjVuLibre 3.5.27.1 (commit 4e04145b823ed77a5435fa3dd25e44165a1c7a3c) renders DjVu pages in both the Play and F-Droid builds. " +
                "Aaron accepted the GPL risk on 2026-12-01. JPEG-encoded DjVu chunks are not linked; IW44 and JB2 pages are.",
        ),
    )

    /** Everything shown on the notices screen for this build's flavor. Callers must pass the packaged texts; there is no filesystem fallback. */
    fun all(licenseText: String, packaged: PackagedLicenses): List<Notice> =
        listOf(appLicenseNotice(licenseText)) + common(packaged) + FlavorNotices.entries(licenseText, packaged)
}
