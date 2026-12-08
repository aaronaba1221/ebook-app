// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import app.ebook.core.model.BookFormat
import app.ebook.core.model.readsAsText

/** Logs for the tap and page-start paths. Unit tests run without an Android log. */
internal fun ebookTts(message: String) {
    try {
        android.util.Log.i("EbookTts", message)
    } catch (_: Throwable) {
    }
}

/** Where a format opens, and the speech behaviours that reader has. */
enum class ReaderSurface {
    /** [ReadiumEpub]. EPUB and every other text format that has a reading EPUB. */
    READIUM_TEXT,

    /** [PageReader]. PDF, DjVu, comics, and scans. */
    FIXED_PAGE,
}

data class FormatSpeech(
    val format: BookFormat,
    val reader: String,
    val lineHighlight: Boolean,
    val wordMark: Boolean,
    val tapWord: Boolean,
    val playFromPageStart: Boolean,
)

object ReaderRoute {
    fun surface(format: BookFormat): ReaderSurface =
        if (format.readsAsText()) ReaderSurface.READIUM_TEXT else ReaderSurface.FIXED_PAGE

    /**
     * Text formats open [ReadiumEpub] whenever the reading copy exists and Readium has not failed.
     * The previous-reader preference does not send them back to the WebView reader.
     * Fixed pages never take this path.
     */
    fun opensNewReader(format: BookFormat, readiumFailed: Boolean, hasEpubCopy: Boolean): Boolean {
        if (!hasEpubCopy || readiumFailed || !format.readsAsText()) return false
        return true
    }

    fun speech(format: BookFormat): FormatSpeech {
        val surface = surface(format)
        return FormatSpeech(
            format = format,
            reader = if (surface == ReaderSurface.READIUM_TEXT) "ReadiumEpub" else "PageReader",
            lineHighlight = true,
            wordMark = true,
            tapWord = true,
            playFromPageStart = true,
        )
    }
}

/** Chapter text and character offset the next Play should speak. */
data class VisibleAnchor(val text: String, val charOffset: Int, val href: String = "")

/**
 * A paged column's DOM index is the first word on that page, not a place in the chapter.
 * Trust the index only when the walker saw most of the resource. Otherwise use progression.
 */
object VisiblePlace {
    fun offset(chapter: String, docIndex: Int, docTotal: Int, progression: Double?, highlight: String?): Int? {
        if (chapter.isEmpty()) return null
        val wholeResource = docTotal > 80 && docTotal * 2 > chapter.length
        val near = when {
            wholeResource -> docIndex.coerceIn(0, chapter.lastIndex)
            progression != null -> (progression.coerceIn(0.0, 1.0) * chapter.length).toInt().coerceIn(0, chapter.lastIndex)
            else -> return null
        }
        val quote = highlight?.takeIf { it.isNotBlank() }?.let { VisibleSpeech.indexNear(chapter, it, near) }
        val close = quote != null && kotlin.math.abs(quote - near) < (chapter.length / 5).coerceAtLeast(80)
        return if (close) quote else VisibleSpeech.wordOffset(chapter, near)
    }
}

/**
 * Set by the open Readium navigator. Play asks it for the first visible text
 * instead of resuming the cached playhead.
 */
class ReaderAnchor {
    var captureVisible: (suspend () -> VisibleAnchor?)? = null
}

/**
 * Where Play starts on the page now on screen.
 * The word at the top of the viewport wins. A locator highlight is only the fallback:
 * on a paged column it is often the chapter opening, which would restart narration at offset 0.
 * The result is that word, not the sentence or paragraph that contains it.
 */
object VisiblePage {
    fun start(chapter: String, progression: Double?, locatorHighlight: String?, visibleSnippet: String?): Int {
        if (chapter.isEmpty()) return 0
        val near = progression?.let { fraction ->
            (fraction.coerceIn(0.0, 1.0) * chapter.length).toInt().coerceIn(0, chapter.lastIndex)
        } ?: 0
        val quote = visibleSnippet?.takeIf { it.isNotBlank() } ?: locatorHighlight?.takeIf { it.isNotBlank() }
        val at = quote?.let { VisibleSpeech.indexNear(chapter, it, near) }
        return at ?: VisibleSpeech.wordOffset(chapter, near)
    }
}

/**
 * Play resumes the cached voice only while that voice is still on the page in view.
 * A page change, including one whose first sentence starts at offset 0, starts there instead.
 */
/** The voice offset in the string that was spoken, mapped back onto the page layout text. */
object PageSpeechOffset {
    fun onPage(pageText: String, spoken: String, spokenOffset: Int): Int {
        if (pageText.isEmpty()) return spokenOffset.coerceAtLeast(0)
        val limit = pageText.lastIndex.coerceAtLeast(0)
        if (spoken.isEmpty() || pageText == spoken) return spokenOffset.coerceIn(0, limit)
        val at = pageText.indexOf(spoken)
        if (at >= 0) return (at + spokenOffset).coerceIn(0, limit)
        return spokenOffset.coerceIn(0, limit)
    }
}

object PageStart {
    /**
     * Play follows the viewport only after the reader actually turned or scrolled.
     * A visible-word reading that disagrees with the paused playhead is not a scroll.
     */
    fun restart(playhead: Int, visibleStart: Int, text: String, pageChanged: Boolean): Boolean {
        if (text.isEmpty()) return false
        return pageChanged
    }
}
