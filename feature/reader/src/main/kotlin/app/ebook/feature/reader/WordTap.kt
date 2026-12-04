// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import app.ebook.core.formats.PageSpan

/**
 * Maps a tap on a word to a character offset in the chapter the voice is speaking.
 * A blank tap is not a word.
 */
object WordTap {
    fun offsetInChapter(chapter: String, snippet: String, offsetInSnippet: Int, near: Int): Int? {
        if (chapter.isEmpty() || snippet.isBlank()) return null
        val local = offsetInSnippet.coerceIn(0, snippet.length)
        val probe = if (local >= snippet.length) (snippet.length - 1).coerceAtLeast(0) else local
        if (snippet[probe].isWhitespace() && snippet.none { !it.isWhitespace() }) return null
        val word = DecorationPlanner.wordRange(snippet, probe)
        val wordText = snippet.substring(word)
        if (wordText.isBlank()) return null
        val at = VisibleSpeech.indexNear(chapter, snippet, near) ?: return null
        return (at + word.first).coerceIn(0, chapter.length)
    }

    /**
     * Caret word at a viewport point. The result is a JSON string, or empty when the point is not text.
     * Readium often leaves the tap target empty, so this does not depend on a content element.
     */
    fun caretScript(x: Float, y: Float): String {
        val px = x.toInt()
        val py = y.toInt()
        return """
            (function() {
              function wordAt(node, i) {
                if (!node || node.nodeType !== 3) return "";
                var text = node.textContent || "";
                var s = i, e = i;
                while (s > 0 && !/\s/.test(text.charAt(s - 1))) s--;
                while (e < text.length && !/\s/.test(text.charAt(e))) e++;
                return text.slice(s, e);
              }
              var x = $px, y = $py;
              var range = document.caretRangeFromPoint && document.caretRangeFromPoint(x, y);
              if (range && range.startContainer) return wordAt(range.startContainer, range.startOffset);
              var caret = document.caretPositionFromPoint && document.caretPositionFromPoint(x, y);
              if (caret && caret.offsetNode) return wordAt(caret.offsetNode, caret.offset);
              return "";
            })()
        """.trimIndent()
    }

    /** First text node that intersects the viewport. Empty when the page has no visible text. */
    fun firstVisibleScript(): String = """
        (function() {
          var h = window.innerHeight || document.documentElement.clientHeight || 0;
          if (!document.body) return "";
          var walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null);
          var node;
          while ((node = walker.nextNode())) {
            var text = node.textContent || "";
            if (!text.trim()) continue;
            var range = document.createRange();
            range.selectNodeContents(node);
            var rect = range.getBoundingClientRect();
            if (rect.width <= 0 || rect.height <= 0) continue;
            if (rect.bottom <= 0 || rect.top >= h) continue;
            return text.trim().slice(0, 80);
          }
          return "";
        })()
    """.trimIndent()

    fun parseScriptResult(raw: String?): String? {
        if (raw.isNullOrBlank() || raw == "null" || raw == "\"\"") return null
        val text = if (raw.length >= 2 && raw.first() == '"' && raw.last() == '"') {
            raw.substring(1, raw.length - 1)
                .replace("\\n", "\n")
                .replace("\\\"", "\"")
                .replace("\\\\", "\\")
        } else {
            raw
        }
        return text.takeIf { it.isNotBlank() }
    }
}

/** A tap on a fixed page. A word starts narration there. Empty page space does not. */
object PageTap {
    fun wordStart(words: List<PageSpan>, xFraction: Float, yFraction: Float): Int? {
        val hit = words.firstOrNull { span ->
            span.end > span.start &&
                xFraction >= span.left && xFraction <= span.right &&
                yFraction >= span.top && yFraction <= span.bottom
        } ?: return null
        return hit.start
    }

    /**
     * Page fractions for a tap in the reader box. The page image is scaled about the top left.
     * A point outside the image is not a word.
     */
    fun fractions(
        tapX: Float,
        tapY: Float,
        boxWidth: Float,
        imageWidth: Int,
        imageHeight: Int,
        zoom: Float,
        panX: Float,
        panY: Float,
    ): Pair<Float, Float>? {
        if (boxWidth <= 0f || imageWidth <= 0 || imageHeight <= 0 || zoom <= 0f) return null
        val x = (tapX - panX) / zoom
        val y = (tapY - panY) / zoom
        val contentHeight = boxWidth * imageHeight.toFloat() / imageWidth
        if (x < 0f || y < 0f || x > boxWidth || y > contentHeight) return null
        return (x / boxWidth) to (y / contentHeight)
    }
}
