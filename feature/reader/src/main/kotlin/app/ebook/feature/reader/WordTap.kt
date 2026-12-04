// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import app.ebook.core.formats.PageSpan

/**
 * Maps a tap on a word to a character offset in the chapter the voice is speaking.
 * A blank tap is not a word.
 */
data class TapHit(val word: String, val context: String, val indexInContext: Int)

object WordTap {
    /**
     * Locates [context] in the chapter, then the word at [indexInContext] inside that context.
     * A long context is what makes a repeated word on a later page different from the copy
     * next to the old playhead.
     */
    fun locate(chapter: String, context: String, indexInContext: Int, near: Int): Int? {
        if (chapter.isEmpty() || context.isBlank()) return null
        val at = VisibleSpeech.indexNear(chapter, context, near) ?: return offsetInChapter(chapter, context, indexInContext, near)
        val local = indexInContext.coerceIn(0, (context.length - 1).coerceAtLeast(0))
        val word = DecorationPlanner.wordRange(context, local)
        if (context.substring(word).isBlank()) return null
        return (at + word.first).coerceIn(0, chapter.length)
    }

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
              function pack(node, index) {
                var text = node && node.nodeType === 3 ? (node.textContent || "") : "";
                if (!text) return "";
                var s = index, e = index;
                while (s > 0 && !/\s/.test(text.charAt(s - 1))) s--;
                while (e < text.length && !/\s/.test(text.charAt(e))) e++;
                if (e <= s) return "";
                var from = Math.max(0, s - 48);
                var to = Math.min(text.length, e + 48);
                var context = text.slice(from, to);
                var word = text.slice(s, e);
                return JSON.stringify({w: word, c: context, i: s - from});
              }
              function caret(doc, x, y) {
                var range = doc.caretRangeFromPoint && doc.caretRangeFromPoint(x, y);
                if (range && range.startContainer) {
                  var hit = pack(range.startContainer, range.startOffset);
                  if (hit) return hit;
                }
                var pos = doc.caretPositionFromPoint && doc.caretPositionFromPoint(x, y);
                if (pos && pos.offsetNode) return pack(pos.offsetNode, pos.offset);
                return "";
              }
              function inside(doc, el, x, y) {
                if (!el || el === doc.body || el === doc.documentElement) return "";
                var walker = doc.createTreeWalker(el, NodeFilter.SHOW_TEXT, null);
                var node, best = "", bestD = 1e9, seen = 0;
                while ((node = walker.nextNode()) && seen < 80) {
                  seen++;
                  var text = node.textContent || "";
                  var match, re = /\S+/g;
                  while ((match = re.exec(text))) {
                    var range = doc.createRange();
                    range.setStart(node, match.index);
                    range.setEnd(node, match.index + match[0].length);
                    var rects = range.getClientRects();
                    for (var n = 0; n < rects.length; n++) {
                      var rect = rects[n];
                      if (rect.width <= 0 || rect.height <= 0) continue;
                      var ox = x < rect.left ? rect.left - x : x > rect.right ? x - rect.right : 0;
                      var oy = y < rect.top ? rect.top - y : y > rect.bottom ? y - rect.bottom : 0;
                      var d = ox * ox + oy * oy;
                      if (d < bestD) { bestD = d; best = pack(node, match.index); }
                    }
                  }
                }
                return bestD <= 48 * 48 ? best : "";
              }
              function look(doc, x, y) {
                if (!doc) return "";
                var el = doc.elementFromPoint && doc.elementFromPoint(x, y);
                if (el && (el.tagName === "IFRAME" || el.tagName === "FRAME") && el.contentDocument) {
                  var box = el.getBoundingClientRect();
                  return look(el.contentDocument, x - box.left, y - box.top);
                }
                return caret(doc, x, y) || inside(doc, el, x, y);
              }
              var x = $px, y = $py;
              var dpr = window.devicePixelRatio || 1;
              return look(document, x, y) || look(document, x / dpr, y / dpr) || "";
            })()
        """.trimIndent()
    }

    fun parseTapHit(raw: String?): TapHit? {
        val text = parseScriptResult(raw) ?: return null
        if (!text.startsWith("{")) return TapHit(text, text, 0)
        val word = jsonString(text, "w") ?: return null
        val context = jsonString(text, "c") ?: word
        val index = Regex(""""i"\s*:\s*(\d+)""").find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        if (word.isBlank()) return null
        return TapHit(word, context, index)
    }

    private fun jsonString(json: String, key: String): String? {
        val match = Regex(""""$key"\s*:\s*"((?:\\.|[^"\\])*)"""").find(json) ?: return null
        return match.groupValues[1]
            .replace("\\n", "\n")
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
    }

    /** First text node that intersects the viewport. Empty when the page has no visible text. */
    fun firstVisibleScript(): String = """
        (function() {
          var doc = document;
          var frames = document.querySelectorAll ? document.querySelectorAll("iframe") : [];
          for (var f = 0; f < frames.length; f++) {
            try {
              if (frames[f].contentDocument && frames[f].contentDocument.body) doc = frames[f].contentDocument;
            } catch (e) {}
          }
          var view = doc.defaultView || window;
          var h = view.innerHeight || doc.documentElement.clientHeight || 0;
          var w = view.innerWidth || doc.documentElement.clientWidth || 0;
          if (!doc.body) return "";
          var walker = doc.createTreeWalker(doc.body, NodeFilter.SHOW_TEXT, null);
          var node;
          while ((node = walker.nextNode())) {
            var text = node.textContent || "";
            if (!text.trim()) continue;
            var range = doc.createRange();
            range.selectNodeContents(node);
            var rect = range.getBoundingClientRect();
            if (rect.width <= 0 || rect.height <= 0) continue;
            if (rect.bottom <= 0 || rect.top >= h) continue;
            if (rect.right <= 0 || rect.left >= w) continue;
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
