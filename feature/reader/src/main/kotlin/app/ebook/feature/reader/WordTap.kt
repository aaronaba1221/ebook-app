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
        // A short repeated word ("how") must not be searched. The caller uses the
        // viewport progression instead of the copy nearest the middle of the chapter.
        if (context.length < 12) return null
        val first = chapter.indexOf(context)
        if (first < 0) return null
        val again = chapter.indexOf(context, first + context.length)
        val at = if (again < 0) first else VisibleSpeech.indexNear(chapter, context, near) ?: return null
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
              function words(doc, root, x, y) {
                if (!root) return "";
                var walker = doc.createTreeWalker(root, NodeFilter.SHOW_TEXT, null);
                var node, best = "", bestD = 1e9, seen = 0;
                while ((node = walker.nextNode()) && seen < 120) {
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
                      var pad = 6;
                      if (x < rect.left - pad || x > rect.right + pad || y < rect.top - pad || y > rect.bottom + pad) continue;
                      var cx = (rect.left + rect.right) / 2, cy = (rect.top + rect.bottom) / 2;
                      var d = (x - cx) * (x - cx) + (y - cy) * (y - cy);
                      if (d < bestD) { bestD = d; best = pack(node, match.index); }
                    }
                  }
                }
                return best;
              }
              function countBefore(doc, node, index) {
                var walker = doc.createTreeWalker(doc.body || doc.documentElement, NodeFilter.SHOW_TEXT, null);
                var n = 0, total = 0, cur;
                while ((cur = walker.nextNode())) {
                  var len = (cur.textContent || "").length;
                  if (cur === node) n = total + Math.min(index, len);
                  total += len;
                }
                return {n: n, t: total};
              }
              function fromCaret(doc, x, y) {
                if (!doc) return "";
                var range = doc.caretRangeFromPoint && doc.caretRangeFromPoint(x, y);
                var node = range && range.startContainer;
                var index = range ? range.startOffset : 0;
                if (!node || node.nodeType !== 3) {
                  var pos = doc.caretPositionFromPoint && doc.caretPositionFromPoint(x, y);
                  if (pos && pos.offsetNode && pos.offsetNode.nodeType === 3) {
                    node = pos.offsetNode;
                    index = pos.offset;
                  } else {
                    node = null;
                  }
                }
                if (!node) return "";
                var packed = pack(node, index);
                if (!packed) return "";
                var place = countBefore(doc, node, index);
                return packed.replace(/\}$/, ',"n":' + place.n + ',"t":' + place.t + '}');
              }
              function look(doc, x, y) {
                if (!doc || !doc.elementFromPoint) return "";
                var el = doc.elementFromPoint(x, y);
                if (el && (el.tagName === "IFRAME" || el.tagName === "FRAME") && el.contentDocument) {
                  var box = el.getBoundingClientRect();
                  return look(el.contentDocument, x - box.left, y - box.top);
                }
                var caret = fromCaret(doc, x, y);
                if (caret) return caret;
                var root = el && el !== doc.body && el !== doc.documentElement ? el : (doc.body || null);
                return words(doc, root, x, y);
              }
              var x = $px, y = $py;
              var dpr = window.devicePixelRatio || 1;
              return look(document, x / dpr, y / dpr) || look(document, x, y) || "";
            })()
        """.trimIndent()
    }

    /**
     * "on" when the spoken copy of [quote] is inside the viewport, "off" when that copy is on
     * another page, "miss" when it is not in the document.
     * [at] is the quote's index in the chapter. The first copy of a repeated sentence stays on
     * page one, so a search that ignores [at] never reports that later speech has left the page.
     */
    fun inViewScript(quote: String, at: Int = -1): String {
        val needle = org.json.JSONObject.quote(quote.take(48))
        if (at >= 0) return inViewNearScript(needle, at)
        return """
            (function() {
              var needle = $needle;
              if (!needle || !document.body) return "miss";
              var walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
              var node, seen = false, on = false;
              while ((node = walker.nextNode())) {
                var at = node.data.indexOf(needle);
                if (at < 0) continue;
                var range = document.createRange();
                range.setStart(node, at);
                range.setEnd(node, Math.min(node.data.length, at + needle.length));
                var rect = range.getBoundingClientRect();
                if (!rect || (rect.width < 1 && rect.height < 1)) continue;
                seen = true;
                var w = window.innerWidth || 1;
                var h = window.innerHeight || 1;
                if (rect.right > 2 && rect.bottom > 2 && rect.left < w - 2 && rect.top < h - 2) on = true;
              }
              if (!seen) return "miss";
              return on ? "on" : "off";
            })()
        """.trimIndent()
    }

    private fun inViewNearScript(needle: String, at: Int): String = """
        (function() {
          var needle = $needle;
          var start = $at;
          if (!needle || !document.body) return "miss";
          var walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
          var node, seen = 0, best = null, bestDist = 1e15;
          while ((node = walker.nextNode())) {
            var from = 0;
            while (true) {
              var hit = node.data.indexOf(needle, from);
              if (hit < 0) break;
              var dist = Math.abs(seen + hit - start);
              if (dist < bestDist) { bestDist = dist; best = { node: node, hit: hit }; }
              from = hit + Math.max(1, needle.length);
            }
            seen += node.data.length;
          }
          if (!best) return "miss";
          var range = document.createRange();
          range.setStart(best.node, best.hit);
          range.setEnd(best.node, Math.min(best.node.data.length, best.hit + needle.length));
          var rect = range.getBoundingClientRect();
          if (!rect || (rect.width < 1 && rect.height < 1)) return "miss";
          var w = window.innerWidth || 1;
          var h = window.innerHeight || 1;
          var col = 0;
          var el = best.node.parentElement;
          while (el) {
            var c = parseFloat(getComputedStyle(el).columnWidth);
            if (c > 40) { col = c; break; }
            el = el.parentElement;
          }
          var limit = (col > 40) ? Math.min(w, col) : w;
          var on = rect.right > 2 && rect.bottom > 2 && rect.left < limit - 2 && rect.top < h - 2;
          return on ? "on" : "off";
        })()
    """.trimIndent()

    /** Character index of the tapped word in the document, and the document's text length. */
    fun docIndex(raw: String?): Pair<Int, Int>? {
        val text = parseScriptResult(raw) ?: return null
        val index = Regex(""""n"\s*:\s*(\d+)""").find(text)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        val total = Regex(""""t"\s*:\s*(\d+)""").find(text)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        return index to total
    }

    /**
     * The caret's place in the document picks which copy of a repeated word was tapped.
     * The old playhead does not.
     */
    fun resolve(chapter: String, scriptResult: String?): Pair<String, Int>? {
        val hit = parseTapHit(scriptResult) ?: return null
        if (chapter.isEmpty()) return null
        val (index, total) = docIndex(scriptResult) ?: (0 to 0)
        val near = if (total > 1) {
            (index.toDouble() / total * chapter.length).toInt().coerceIn(0, chapter.lastIndex)
        } else {
            index.coerceIn(0, chapter.lastIndex)
        }
        val fromContext = locate(chapter, hit.context, hit.indexInContext, near)
        val offset = fromContext ?: VisibleSpeech.indexNear(chapter, hit.word, near)
        return offset?.let { hit.word to it }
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

    /**
     * The first word whose box meets the top of the viewport.
     * A paragraph that starts above the screen is not reported from its first character.
     * The result is the same JSON shape as a tap, or empty.
     */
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
          if (!doc.body || h <= 0) return "";
          function pack(node, index) {
            var text = node.textContent || "";
            var s = index, e = index;
            while (s > 0 && !/\s/.test(text.charAt(s - 1))) s--;
            while (e < text.length && !/\s/.test(text.charAt(e))) e++;
            if (e <= s) return "";
            var from = Math.max(0, s - 64);
            var to = Math.min(text.length, e + 64);
            return JSON.stringify({w: text.slice(s, e), c: text.slice(from, to), i: s - from});
          }
          var probeX = Math.min(w - 8, Math.max(28, w * 0.5));
          var el = doc.elementFromPoint && doc.elementFromPoint(probeX, 8);
          var root = el && el !== doc.body && el !== doc.documentElement ? el : doc.body;
          var walker = doc.createTreeWalker(root, NodeFilter.SHOW_TEXT, null);
          var node, best = "", bestNode = null, bestIndex = 0, bestTop = 1e9, bestLeft = 1e9, seen = 0;
          while ((node = walker.nextNode()) && seen < 400) {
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
                if (rect.bottom <= 2 || rect.top >= h) continue;
                if (rect.right <= 0 || rect.left >= w) continue;
                var top = rect.top < 0 ? 0 : rect.top;
                if (top < bestTop - 1 || (top <= bestTop + 1 && rect.left < bestLeft)) {
                  bestTop = top;
                  bestLeft = rect.left;
                  bestNode = node;
                  bestIndex = match.index;
                  best = pack(node, match.index);
                }
              }
            }
          }
          if (!best) return "";
          var count = 0, docTotal = 0;
          var counter = doc.createTreeWalker(doc.body || doc.documentElement, NodeFilter.SHOW_TEXT, null);
          var cur;
          while ((cur = counter.nextNode())) {
            var len = (cur.textContent || "").length;
            if (cur === bestNode) count = docTotal + bestIndex;
            docTotal += len;
          }
          var scroller = doc.scrollingElement || doc.documentElement;
          var y = view.scrollY || scroller.scrollTop || 0;
          var total = Math.max(1, scroller.scrollHeight || doc.body.scrollHeight || 1);
          var p = Math.max(0, Math.min(1, y / total));
          return best.replace(/\}$/, ',"n":' + count + ',"t":' + docTotal + ',"p":' + p.toFixed(4) + '}');
        })()
    """.trimIndent()

    /** Capture-phase taps on the web view that is on screen. Readium's own click script is not on every resource. */
    fun tapBridgeScript(): String = """
        (function() {
          if (window.__ebookTap) return "have";
          window.__ebookTap = true;
          document.addEventListener("pointerup", function(ev) {
            if (ev.pointerType === "mouse" && ev.button !== 0) return;
            var t = window.devicePixelRatio || 1;
            var payload = JSON.stringify({defaultPrevented:false, x: ev.clientX * t, y: ev.clientY * t});
            try { if (window.Android && Android.onTap) Android.onTap(payload); } catch (e) {}
          }, true);
          return "installed";
        })()
    """.trimIndent()

    fun progressionOf(raw: String?): Double? {
        val text = parseScriptResult(raw) ?: return null
        return Regex(""""p"\s*:\s*([0-9]*\.?[0-9]+)""").find(text)?.groupValues?.get(1)?.toDoubleOrNull()
    }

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

/**
 * One screen of a scrolled chapter. "page" means the viewport moved inside the chapter.
 * "chapter" means the edge was already on screen, so the resource itself has to change.
 */
object ViewportScroll {
    fun script(forward: Boolean): String {
        val dir = if (forward) "1" else "-1"
        return """
            (function() {
              var doc = document;
              var view = doc.defaultView || window;
              var scroller = doc.scrollingElement || doc.documentElement;
              var h = view.innerHeight || doc.documentElement.clientHeight || 0;
              var y = view.scrollY || scroller.scrollTop || 0;
              var max = Math.max(scroller.scrollHeight || 0, doc.body ? doc.body.scrollHeight : 0) - h;
              var step = Math.max(1, Math.floor(h * 0.9));
              var forward = $dir > 0;
              if (forward) {
                if (y + 4 >= max) return "chapter";
                view.scrollTo(0, Math.min(Math.max(0, max), y + step));
                return "page";
              }
              if (y <= Math.max(24, Math.floor(step * 0.25))) return "chapter";
              view.scrollTo(0, Math.max(0, y - step));
              return "page";
            })()
        """.trimIndent()
    }

    /** Bottom of the resource. Used after moving to the previous chapter. */
    fun toEndScript(): String = """
        (function() {
          var doc = document;
          var view = doc.defaultView || window;
          var scroller = doc.scrollingElement || doc.documentElement;
          var h = view.innerHeight || doc.documentElement.clientHeight || 0;
          var w = view.innerWidth || doc.documentElement.clientWidth || 0;
          var maxY = Math.max(scroller.scrollHeight || 0, doc.body ? doc.body.scrollHeight : 0) - h;
          var maxX = Math.max(scroller.scrollWidth || 0, doc.body ? doc.body.scrollWidth : 0) - w;
          view.scrollTo(Math.max(0, maxX), Math.max(0, maxY));
          return "end";
        })()
    """.trimIndent()

    /** Top of a chapter that was just opened. The previous resource's scroll must not carry over. */
    fun toStartScript(): String = """
        (function() {
          var view = document.defaultView || window;
          view.scrollTo(0, 0);
          return "start";
        })()
    """.trimIndent()
}

/** A tap on a fixed page. A word starts narration there. Empty page space does not. */
object PageTap {
    data class Frame(val left: Float, val top: Float, val width: Float, val height: Float)

    /**
     * Where the page bitmap is drawn. Fit the whole page inside the view:
     * bars on the sides or below, never a fraction of the view itself.
     * The image stays at the top, which is where the reader draws it.
     */
    fun frame(
        viewWidth: Float,
        viewHeight: Float,
        imageWidth: Int,
        imageHeight: Int,
        topInset: Float,
    ): Frame? {
        if (viewWidth <= 0f || imageWidth <= 0 || imageHeight <= 0) return null
        val availH = (viewHeight - topInset).coerceAtLeast(1f)
        val naturalH = viewWidth * imageHeight / imageWidth.toFloat()
        val height = naturalH.coerceAtMost(availH)
        val width = height * imageWidth / imageHeight.toFloat()
        val left = ((viewWidth - width) / 2f).coerceAtLeast(0f)
        return Frame(left, topInset, width, height)
    }

    fun wordStart(words: List<PageSpan>, xFraction: Float, yFraction: Float): Int? {
        // The outer margin is not a word, even when a line box runs into it.
        if (xFraction < 0.04f || xFraction > 0.94f) return null
        if (words.isEmpty()) return null
        val heights = words.map { (it.bottom - it.top).coerceAtLeast(0.001f) }.sorted()
        val line = heights[heights.size / 2]
        val padY = line * 0.5f
        val padX = (line * 0.35f).coerceAtMost(0.015f)
        return words.filter { span ->
            span.end > span.start &&
                xFraction >= span.left - padX && xFraction <= span.right + padX &&
                yFraction >= span.top - padY && yFraction <= span.bottom + padY
        }.minByOrNull { span ->
            val dy = kotlin.math.abs(yFraction - (span.top + span.bottom) / 2f)
            val dx = kotlin.math.abs(xFraction - (span.left + span.right) / 2f)
            // Same line: the pad overlaps the next word, so the nearer glyph wins.
            dy * 8f + dx
        }?.start
    }

    /**
     * A text page whose word boxes are missing still has line rectangles.
     * The tap's horizontal position picks the word inside that line.
     */
    fun wordOnLine(text: String, lines: List<PageSpan>, xFraction: Float, yFraction: Float): Int? {
        if (text.isEmpty() || lines.isEmpty()) return null
        fun pick(y: Float): Int? {
            val line = lines.firstOrNull { span ->
                span.end > span.start &&
                    xFraction >= span.left && xFraction <= span.right &&
                    y >= span.top && y <= span.bottom
            } ?: return null
            val width = (line.right - line.left).coerceAtLeast(0.0001f)
            val fraction = ((xFraction - line.left) / width).coerceIn(0f, 0.999f)
            val at = (line.start + ((line.end - line.start) * fraction).toInt())
                .coerceIn(line.start, (line.end - 1).coerceAtLeast(line.start))
                .coerceIn(0, text.lastIndex)
            var start = at
            while (start > line.start && start > 0 && !text[start - 1].isWhitespace()) start--
            return start
        }
        return pick(yFraction) ?: pick(1f - yFraction)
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
        viewHeight: Float = 0f,
        topInset: Float = 0f,
    ): Pair<Float, Float>? {
        if (boxWidth <= 0f || imageWidth <= 0 || imageHeight <= 0 || zoom <= 0f) return null
        val fitted = frame(
            boxWidth,
            if (viewHeight > 0f) viewHeight else boxWidth * imageHeight / imageWidth.toFloat(),
            imageWidth,
            imageHeight,
            topInset,
        ) ?: return null
        val x = (tapX - panX) / zoom - fitted.left
        val y = (tapY - panY) / zoom - fitted.top
        if (x < 0f || y < 0f || x > fitted.width || y > fitted.height) return null
        return (x / fitted.width) to (y / fitted.height)
    }
}
