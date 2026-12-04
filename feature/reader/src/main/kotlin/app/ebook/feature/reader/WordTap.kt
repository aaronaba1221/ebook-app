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
              function frameAt(doc, x, y) {
                var frames = doc.querySelectorAll ? doc.querySelectorAll("iframe") : [];
                for (var i = 0; i < frames.length; i++) {
                  try {
                    var box = frames[i].getBoundingClientRect();
                    if (x < box.left || x > box.right || y < box.top || y > box.bottom) continue;
                    if (!frames[i].contentDocument) continue;
                    return { doc: frames[i].contentDocument, x: x - box.left, y: y - box.top };
                  } catch (e) {}
                }
                return { doc: doc, x: x, y: y };
              }
              function nearestWord(doc, x, y) {
                var root = doc.body || doc;
                if (!root) return { word: "", d: 1e9 };
                var walker = doc.createTreeWalker(root, NodeFilter.SHOW_TEXT, null);
                var node, best = "", bestD = 1e9;
                while ((node = walker.nextNode())) {
                  var text = node.textContent || "";
                  var match, re = /\S+/g;
                  while ((match = re.exec(text))) {
                    var range = doc.createRange();
                    range.setStart(node, match.index);
                    range.setEnd(node, match.index + match[0].length);
                    var rects = range.getClientRects();
                    for (var i = 0; i < rects.length; i++) {
                      var rect = rects[i];
                      if (rect.width <= 0 || rect.height <= 0) continue;
                      var ox = x < rect.left ? rect.left - x : x > rect.right ? x - rect.right : 0;
                      var oy = y < rect.top ? rect.top - y : y > rect.bottom ? y - rect.bottom : 0;
                      var d = ox * ox + oy * oy;
                      if (d < bestD) { bestD = d; best = match[0]; }
                    }
                  }
                }
                return { word: best, d: bestD };
              }
              var x = $px, y = $py;
              var here = frameAt(document, x, y);
              var dpr = window.devicePixelRatio || 1;
              var raw = nearestWord(here.doc, here.x, here.y);
              var scaled = nearestWord(here.doc, here.x / dpr, here.y / dpr);
              var pick = raw.d <= scaled.d ? raw : scaled;
              if (pick.word && pick.d <= 36 * 36) return pick.word;
              var range = document.caretRangeFromPoint && document.caretRangeFromPoint(here.x, here.y);
              if (range && range.startContainer) return wordAt(range.startContainer, range.startOffset);
              var caret = document.caretPositionFromPoint && document.caretPositionFromPoint(here.x, here.y);
              if (caret && caret.offsetNode) return wordAt(caret.offsetNode, caret.offset);
              return "";
            })()
        """.trimIndent()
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
