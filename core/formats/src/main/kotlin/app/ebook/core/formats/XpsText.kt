// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import kotlin.math.abs

internal data class XpsGlyph(val text: String, val x: Float, val y: Float)

/**
 * XPS pages are a list of glyph runs, not paragraphs. Runs on the same baseline
 * are one line. A larger vertical gap is a paragraph. A hyphen at the end of a
 * line is a line-break hyphen, not a space.
 */
internal object XpsText {
    private val glyphTag = Regex("(?is)<Glyphs\\b[^>]*>")

    fun glyphs(xml: String): List<XpsGlyph> = glyphTag.findAll(xml).mapNotNull { match ->
        val tag = match.value
        val text = attr(tag, "UnicodeString")?.let(::decodeXmlEntities) ?: return@mapNotNull null
        if (text.isEmpty()) return@mapNotNull null
        val x = attr(tag, "OriginX")?.toFloatOrNull() ?: 0f
        val y = attr(tag, "OriginY")?.toFloatOrNull() ?: 0f
        XpsGlyph(text, x, y)
    }.toList()

    fun assemble(glyphs: List<XpsGlyph>): String {
        if (glyphs.isEmpty()) return ""
        val lines = ArrayList<MutableList<XpsGlyph>>()
        for (glyph in glyphs) {
            val line = lines.lastOrNull()
            val anchor = line?.lastOrNull()
            if (line == null || anchor == null || abs(glyph.y - anchor.y) > SAME_LINE) {
                lines += mutableListOf(glyph)
            } else {
                line += glyph
            }
        }
        val gaps = lines.zipWithNext { a, b -> abs(baseline(b) - baseline(a)) }.filter { it > 0.5f }
        val lineGap = gaps.minOrNull() ?: 14f
        val paragraphGap = lineGap * 1.6f
        val blocks = StringBuilder()
        lines.forEachIndexed { index, line ->
            val text = joinLine(line.sortedBy { it.x })
            if (text.isEmpty()) return@forEachIndexed
            if (blocks.isNotEmpty()) {
                val gap = abs(baseline(line) - baseline(lines[index - 1]))
                // Lines inside a paragraph flow together. A hard break is only the gap between blocks.
                blocks.append(if (gap > paragraphGap) "\n\n" else " ")
            }
            blocks.append(text)
        }
        return dehyphenate(blocks.toString()).trim()
    }

    private fun baseline(line: List<XpsGlyph>): Float = line.first().y

    private fun joinLine(glyphs: List<XpsGlyph>): String {
        val sb = StringBuilder()
        for (glyph in glyphs) {
            val piece = glyph.text.trim()
            if (piece.isEmpty()) continue
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(piece)
        }
        return sb.toString()
    }

    /** A line-break hyphen keeps the hyphen: "daisy- chain" becomes "daisy-chain". */
    fun dehyphenate(text: String): String =
        Regex("([A-Za-z])-[\\s]+([a-z])").replace(text) { it.groupValues[1] + "-" + it.groupValues[2] }

    private fun attr(tag: String, name: String): String? =
        Regex("(?i)\\b$name\\s*=\\s*\"([^\"]*)\"").find(tag)?.groupValues?.get(1)

    private const val SAME_LINE = 8f
}
