// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts

/**
 * Media notification / lock-screen disclosure copy, finalized by Wren on 2026-11-29
 * (DESIGN.md §14 Q14). Keep "AI voice" / "Device voice" first so a truncated System UI
 * subtitle still discloses the voice. TalkBack uses a comma, never the middle dot.
 *
 * String resources with the same wording live in `:feature:player`
 * (`feature/player/src/main/res/values/strings.xml`). This helper is pure Kotlin so unit
 * tests do not need the Android resources classpath. Keep the two in sync.
 */
enum class ReadAloudVoiceKind {
    /** Owner's cloned Piper/VITS voice ([app.ebook.tts.engines.OwnerVoiceEngine]). */
    CLONED,
    /** Kokoro stock voice. */
    KOKORO,
    /** On-device system [android.speech.tts.TextToSpeech] fallback. */
    SYSTEM,
}

data class ReadAloudMediaLabels(
    /** [androidx.media3.common.MediaMetadata.subtitle] / lock-screen secondary line. */
    val subtitle: String,
    /** TalkBack content description for the same line. */
    val contentDescription: String,
)

object ReadAloudMediaCopy {
    const val AI_VOICE = "Narrator (AI cloned voice)"
    const val DEVICE_VOICE = "Device voice"

    /** U+00B7 MIDDLE DOT, with a space on each side, as in Wren's subtitle copy. */
    const val SUBTITLE_SEPARATOR = " \u00B7 "

    /** TalkBack separator: comma + space, no middle dot. */
    const val CONTENT_DESCRIPTION_SEPARATOR = ", "

    /**
     * Builds the subtitle and TalkBack description from the voice kind and an optional chapter
     * title. Blank or whitespace-only [chapterTitle] is treated as absent. The book title is the
     * MediaMetadata *title* and is not part of this helper.
     */
    fun labels(kind: ReadAloudVoiceKind, chapterTitle: String?): ReadAloudMediaLabels {
        val disclosure = when (kind) {
            ReadAloudVoiceKind.CLONED, ReadAloudVoiceKind.KOKORO -> AI_VOICE
            ReadAloudVoiceKind.SYSTEM -> DEVICE_VOICE
        }
        val chapter = chapterTitle?.trim().orEmpty()
        return if (chapter.isEmpty()) {
            ReadAloudMediaLabels(subtitle = disclosure, contentDescription = disclosure)
        } else {
            ReadAloudMediaLabels(
                subtitle = disclosure + SUBTITLE_SEPARATOR + chapter,
                contentDescription = disclosure + CONTENT_DESCRIPTION_SEPARATOR + chapter,
            )
        }
    }
}
