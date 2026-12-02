// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import androidx.compose.ui.draw.drawBehind
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import kotlin.math.min
import app.ebook.core.model.TextRange
import app.ebook.ui.theme.HighlightSettings
import app.ebook.ui.theme.HighlightStyle
import app.ebook.ui.theme.ReaderColors

/**
 * Read-aloud word highlight. The fill AND the text colour come from ONE SpanStyle computed from ONE state, so they
 * swap in the same frame (no separate animateColorAsState per property, which could show light-on-light for a frame).
 */
object ReadAloudMarks {
    const val UNDERLINE_STROKE_DP = 3f
    const val UNDERLINE_BELOW_BASELINE_DP = 2f
    const val SENTENCE_TINT_ALPHA = 0.12f

    fun css(
        settings: HighlightSettings,
        colors: ReaderColors,
        density: Float,
        motionMs: Int,
    ): String {
        val stroke = UNDERLINE_STROKE_DP * density
        val offset = UNDERLINE_BELOW_BASELINE_DP * density
        val fill = hex(colors.readerHighlight)
        val on = hex(colors.onReaderHighlight)
        val text = hex(colors.text)
        val tint = rgba(colors.readerHighlight, SENTENCE_TINT_ALPHA)
        val move = "${motionMs}ms"
        val word = when (settings.style) {
            HighlightStyle.PILL -> "background:$fill;color:$on;border-radius:999px;padding:0 0.15em;"
            HighlightStyle.UNDERLINE ->
                "text-decoration:underline;text-decoration-thickness:${stroke}px;text-underline-offset:${offset}px;" +
                    "text-decoration-color:$fill;text-decoration-skip-ink:none;color:$text;"
            HighlightStyle.OFF -> ""
        }
        val sentence = if (settings.tintCurrentSentence) "background-color:$tint;" else ""
        val band = rgba(colors.readerHighlight, 0.28f)
        return """
            body{position:relative;}
            #ebook-line-band{display:none;position:absolute;left:0;right:0;pointer-events:none;z-index:0;background:$band;}
            a.ebook-word{position:relative;z-index:1;color:inherit;text-decoration:none;transition:background-color $move linear,color $move linear;}
            a.ebook-word.sent{$sentence}
            a.ebook-word.mark{$word}
        """.trimIndent()
    }

    /**
     * Fixed page script. It only toggles classes on anchors this app inserted and
     * moves a band div. It is not taken from the book. The call built by [highlightCall]
     * passes numbers and booleans only.
     */
    const val SCRIPT: String = """
function ebookHighlight(wordStart, sentenceStart, sentenceEnd, lineBand, follow) {
  var nodes = document.querySelectorAll("a.ebook-word");
  var target = null;
  var band = document.getElementById("ebook-line-band");
  var i;
  for (i = 0; i < nodes.length; i++) {
    var a = nodes[i];
    var s = parseInt(a.getAttribute("data-s"), 10);
    var e = parseInt(a.getAttribute("data-e"), 10);
    if (sentenceStart >= 0 && s < sentenceEnd && e > sentenceStart) a.classList.add("sent");
    else a.classList.remove("sent");
    if (s === wordStart) { a.classList.add("mark"); target = a; }
    else a.classList.remove("mark");
  }
  if (band) {
    if (lineBand && target && target.getClientRects) {
      var rects = target.getClientRects();
      if (rects.length) {
        var box = rects[0];
        band.style.display = "block";
        band.style.top = (box.top + window.pageYOffset) + "px";
        band.style.height = box.height + "px";
      }
    } else band.style.display = "none";
  }
  if (follow && target && target.scrollIntoView) target.scrollIntoView({block:"center", inline:"nearest"});
}
document.addEventListener("click", function(ev) {
  var node = ev.target;
  while (node && node !== document) {
    if (node.classList && node.classList.contains("ebook-word")) {
      ev.preventDefault();
      var href = node.getAttribute("href");
      if (href) window.location.href = href;
      return;
    }
    node = node.parentNode;
  }
}, true);
"""

    fun page(linked: String, css: String): String =
        "<style>$css</style><div id=\"ebook-line-band\"></div><script>$SCRIPT</script>$linked"

    /** Numbers and booleans only, so the chapter text cannot change what runs. */
    fun highlightCall(wordStart: Int?, sentence: TextRange?, lineBand: Boolean, follow: Boolean): String {
        val word = wordStart ?: -1
        val start = sentence?.start ?: -1
        val end = sentence?.end ?: -1
        return "ebookHighlight($word,$start,$end,$lineBand,$follow);"
    }

    private fun hex(argb: Int): String = "#%06X".format(argb and 0xFFFFFF)

    private fun rgba(argb: Int, alpha: Float): String {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return "rgba($r,$g,$b,$alpha)"
    }
}

object ReadAloudHighlight {
    /** Span for the current word, or null for [HighlightStyle.OFF]. */
    fun wordSpan(style: HighlightStyle, colors: ReaderColors): SpanStyle? = when (style) {
        // STUB: rectangular background; the rounded pill (drawBehind from TextLayoutResult) comes with the Readium overlay.
        HighlightStyle.PILL -> SpanStyle(background = Color(colors.readerHighlight), color = Color(colors.onReaderHighlight))
        // The stroke is drawn from layout (3 dp, 2 dp below the baseline), not TextDecoration.
        HighlightStyle.UNDERLINE -> SpanStyle(color = Color(colors.text))
        HighlightStyle.OFF -> null
    }

    /** Optional faint tint behind the current sentence (setting "Tint current sentence", off by default). */
    fun sentenceSpan(settings: HighlightSettings, colors: ReaderColors): SpanStyle? =
        if (settings.tintCurrentSentence) SpanStyle(background = Color(colors.readerHighlight).copy(alpha = 0.12f)) else null

    fun annotate(text: String, sentence: TextRange?, word: TextRange?, settings: HighlightSettings, colors: ReaderColors): AnnotatedString =
        buildAnnotatedString {
            append(text)
            sentenceSpan(settings, colors)?.let { s -> sentence?.let { addStyle(s, it.start, it.end) } }
            wordSpan(settings.style, colors)?.let { s -> word?.let { addStyle(s, it.start, it.end) } }
        }
}

/** STUB preview surface for the highlight (the real one is an overlay on the Readium navigator). */
@Composable
fun ReadAloudText(text: String, sentence: TextRange?, word: TextRange?, settings: HighlightSettings, colors: ReaderColors, modifier: Modifier = Modifier) {
    val annotated = remember(text, sentence, word, settings, colors) { ReadAloudHighlight.annotate(text, sentence, word, settings, colors) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        annotated,
        color = Color(colors.text),
        onTextLayout = { layout = it },
        modifier = modifier.drawBehind {
            val result = layout ?: return@drawBehind
            val mark = word
            if (settings.highlightLine && mark != null && mark.end > mark.start && mark.start < result.layoutInput.text.length) {
                val line = result.getLineForOffset(mark.start)
                val top = result.getLineTop(line)
                val bottom = result.getLineBottom(line)
                drawRect(
                    Color(colors.readerHighlight).copy(alpha = 0.28f),
                    topLeft = Offset(0f, top),
                    size = androidx.compose.ui.geometry.Size(size.width, (bottom - top).coerceAtLeast(0f)),
                )
            }
            if (mark == null) return@drawBehind
            if (settings.style != HighlightStyle.UNDERLINE || mark.end <= mark.start) return@drawBehind
            val stroke = ReadAloudMarks.UNDERLINE_STROKE_DP.dp.toPx()
            val gap = ReadAloudMarks.UNDERLINE_BELOW_BASELINE_DP.dp.toPx()
            var offset = mark.start
            while (offset < mark.end && offset < result.layoutInput.text.length) {
                val line = result.getLineForOffset(offset)
                val lineEnd = min(mark.end, result.getLineEnd(line, visibleEnd = true))
                if (lineEnd <= offset) break
                val left = result.getBoundingBox(offset).left
                val right = result.getBoundingBox(lineEnd - 1).right
                val y = result.getLineBaseline(line) + gap
                drawLine(Color(colors.readerHighlight), Offset(left, y), Offset(right, y), strokeWidth = stroke)
                offset = lineEnd
            }
        },
    )
}
