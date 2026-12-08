// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import org.w3c.dom.Element
import org.w3c.dom.Node
import javax.xml.parsers.DocumentBuilderFactory

internal fun xmlEscape(text: String): String = buildString(text.length) {
    for (c in text) {
        when (c) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            '\'' -> append("&#39;")
            else -> append(c)
        }
    }
}

internal fun paragraphsToHtml(text: String): String {
    val parts = text.replace("\r\n", "\n").replace('\r', '\n')
        .split(Regex("\n{2,}"))
        .map { it.trim() }
        .filter { it.isNotEmpty() }
    if (parts.isEmpty()) return "<p></p>"
    return parts.joinToString("\n") { paragraph ->
        val lines = paragraph.split('\n').joinToString("<br/>") { xmlEscape(it.trim()) }
        "<p>$lines</p>"
    }
}

internal fun xhtmlDocument(title: String, bodyInner: String): String = """
    <?xml version="1.0" encoding="utf-8"?>
    <html xmlns="http://www.w3.org/1999/xhtml" xml:lang="en">
    <head><title>${xmlEscape(title)}</title></head>
    <body>
    ${xmlBody(bodyInner)}
    </body>
    </html>
""".alignXml()

internal fun String.alignXml(): String = lineSequence().joinToString("\n") { it.trimStart() }.trim()

/**
 * HTML is not XHTML. A strict parser stops at the first `<br>` and drops the rest
 * of a Gutenberg file. jsoup repairs the tags, then the body is written as XML.
 */
internal fun xmlBody(html: String): String {
    if (html.isBlank()) return html
    val doc = org.jsoup.Jsoup.parseBodyFragment(html)
    doc.outputSettings()
        .syntax(org.jsoup.nodes.Document.OutputSettings.Syntax.xml)
        .escapeMode(org.jsoup.nodes.Entities.EscapeMode.xhtml)
        .prettyPrint(false)
    return doc.body().html()
}

/** Joins hard-wrapped lines. A blank line stays a paragraph break. */
internal fun reflowWrappedLines(text: String): String {
    val blocks = text.replace("\r\n", "\n").replace('\r', '\n').split(Regex("\n{2,}"))
    return blocks.map { block ->
        block.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")
    }.filter { it.isNotEmpty() }.joinToString("\n\n")
}

/**
 * A temp file is named import-&lt;uuid&gt;. Prefer document metadata, then the name
 * the user picked, and never the temp file's own name.
 */
internal fun bookTitle(displayName: String?, file: java.io.File, metadata: String? = null): String {
    fun usable(raw: String?): String? {
        var leaf = raw?.trim().orEmpty()
        if (leaf.isEmpty()) return null
        leaf = leaf.substringAfterLast('/').substringAfterLast('\\')
        leaf = leaf.substringBeforeLast('.')
        leaf = Regex("^import-[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
            .replace(leaf, "")
            .trim('-', ' ', '_')
        if (leaf.isBlank() || leaf.startsWith("import-")) return null
        return leaf
    }
    return usable(metadata) ?: usable(displayName) ?: usable(file.name) ?: "Book"
}

internal fun decodeXmlEntities(text: String): String {
    val sb = StringBuilder(text.length)
    var i = 0
    while (i < text.length) {
        val amp = text.indexOf('&', i)
        if (amp < 0) {
            sb.append(text, i, text.length)
            break
        }
        sb.append(text, i, amp)
        val semi = text.indexOf(';', amp + 1)
        if (semi < 0 || semi - amp > 12) {
            sb.append('&')
            i = amp + 1
            continue
        }
        val token = text.substring(amp + 1, semi)
        val ch = when {
            token == "amp" -> "&"
            token == "lt" -> "<"
            token == "gt" -> ">"
            token == "quot" -> "\""
            token == "apos" -> "'"
            token == "nbsp" -> " "
            token.startsWith("#x") || token.startsWith("#X") -> token.drop(2).toIntOrNull(16)?.toChar()?.toString()
            token.startsWith("#") -> token.drop(1).toIntOrNull()?.toChar()?.toString()
            else -> null
        }
        if (ch == null) {
            sb.append('&')
            i = amp + 1
        } else {
            sb.append(ch)
            i = semi + 1
        }
    }
    return sb.toString()
}

internal fun htmlToText(html: String): String {
    var s = html.replace("\r\n", "\n")
    s = Regex("(?is)<head\\b[^>]*>.*?</head>").replace(s, " ")
    s = Regex("(?is)<(script|style)\\b[^>]*>.*?</\\1>").replace(s, " ")
    s = Regex("(?is)<!--.*?-->").replace(s, " ")
    s = Regex("(?i)<br\\s*/?>").replace(s, "\n")
    s = Regex("(?i)</(p|div|h[1-6]|li|tr|blockquote|section)>").replace(s, "\n")
    s = Regex("(?i)<(p|div|h[1-6]|li|tr|blockquote|section)\\b[^>]*>").replace(s, "\n")
    s = Regex("<[^>]+>").replace(s, " ")
    s = decodeXmlEntities(s)
    s = s.replace('\u00A0', ' ')
    return s.split('\n')
        .map { it.replace(Regex("[ \\t]+"), " ").trim() }
        .joinToString("\n")
        .replace(Regex("\n{3,}"), "\n\n")
        .trim()
}

internal fun markdownToHtml(markdown: String): Pair<String, String> {
    val lines = markdown.replace("\r\n", "\n").replace('\r', '\n').lines()
    val body = StringBuilder()
    val plain = StringBuilder()
    val paragraph = StringBuilder()
    fun flushParagraph() {
        if (paragraph.isBlank()) {
            paragraph.clear()
            return
        }
        val raw = paragraph.toString().trim()
        val inline = inlineMarkdown(raw)
        body.append("<p>").append(inline.html).append("</p>\n")
        if (plain.isNotEmpty()) plain.append("\n\n")
        plain.append(inline.text)
        paragraph.clear()
    }
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val fence = line.trim()
        if (fence.startsWith("```")) {
            flushParagraph()
            val code = StringBuilder()
            i++
            while (i < lines.size && !lines[i].trim().startsWith("```")) {
                if (code.isNotEmpty()) code.append('\n')
                code.append(lines[i])
                i++
            }
            body.append("<pre>").append(xmlEscape(code.toString())).append("</pre>\n")
            if (plain.isNotEmpty()) plain.append("\n\n")
            plain.append(code)
            i++
            continue
        }
        val heading = Regex("^(#{1,6})\\s+(.+)$").find(line.trim())
        if (heading != null) {
            flushParagraph()
            val level = heading.groupValues[1].length.coerceIn(1, 6)
            val inline = inlineMarkdown(heading.groupValues[2].trim())
            body.append("<h$level>").append(inline.html).append("</h$level>\n")
            if (plain.isNotEmpty()) plain.append("\n\n")
            plain.append(inline.text)
            i++
            continue
        }
        if (line.isBlank()) {
            flushParagraph()
            i++
            continue
        }
        val item = Regex("^\\s*[-*+]\\s+(.+)$").find(line) ?: Regex("^\\s*\\d+[.)]\\s+(.+)$").find(line)
        if (item != null) {
            flushParagraph()
            val items = mutableListOf<String>()
            while (i < lines.size) {
                val next = Regex("^\\s*(?:[-*+]|\\d+[.)])\\s+(.+)$").find(lines[i]) ?: break
                items += next.groupValues[1]
                i++
            }
            body.append("<ul>\n")
            for (entry in items) {
                val inline = inlineMarkdown(entry.trim())
                body.append("<li>").append(inline.html).append("</li>\n")
                if (plain.isNotEmpty()) plain.append('\n')
                plain.append(inline.text)
            }
            body.append("</ul>\n")
            continue
        }
        if (line.trim().count { it == '|' } >= 2) {
            flushParagraph()
            val rows = mutableListOf<List<String>>()
            while (i < lines.size && lines[i].trim().count { it == '|' } >= 2) {
                val cells = lines[i].trim().trim('|').split('|').map { it.trim() }
                val separator = cells.all { cell -> cell.isEmpty() || cell.matches(Regex("^:?-+:?$")) }
                if (!separator) rows += cells
                i++
            }
            if (rows.isNotEmpty()) {
                body.append("<table>\n")
                for (cells in rows) {
                    body.append("<tr>")
                    for (cell in cells) {
                        val inline = inlineMarkdown(cell)
                        body.append("<td>").append(inline.html).append("</td>")
                        if (plain.isNotEmpty() && !plain.endsWith('\n')) plain.append(' ')
                        plain.append(inline.text)
                    }
                    body.append("</tr>\n")
                    plain.append('\n')
                }
                body.append("</table>\n")
            }
            continue
        }
        if (paragraph.isNotEmpty()) paragraph.append(' ')
        paragraph.append(line.trim())
        i++
    }
    flushParagraph()
    val text = plain.toString().trim()
    val html = if (body.isEmpty()) "<p></p>" else body.toString().trim()
    return html to text
}

private data class Inline(val html: String, val text: String)

private fun inlineMarkdown(source: String): Inline {
    var s = source
    s = Regex("!\\[([^\\]]*)\\]\\([^)]*\\)").replace(s) { it.groupValues[1] }
    s = Regex("\\[([^\\]]+)\\]\\([^)]*\\)").replace(s) { it.groupValues[1] }
    s = s.replace("`", "")
    val text = s.replace(Regex("[*_]{1,3}"), "").trim()
    var html = xmlEscape(s)
    html = Regex("\\*\\*([^*]+)\\*\\*").replace(html) { "<strong>${it.groupValues[1]}</strong>" }
    html = Regex("(?<!\\*)\\*([^*]+)\\*(?!\\*)").replace(html) { "<em>${it.groupValues[1]}</em>" }
    return Inline(html, text)
}

internal fun markdownSignals(text: String): Int {
    var n = 0
    if (Regex("(?m)^#{1,6}\\s+\\S").containsMatchIn(text)) n++
    if (text.contains("**") || text.contains("__")) n++
    if (text.contains("```")) n++
    if (Regex("\\[[^\\]]+\\]\\([^)]+\\)").containsMatchIn(text)) n++
    val items = Regex("(?m)^\\s*[-*+]\\s+\\S").findAll(text).count()
    if (items >= 2) n++
    return n
}

internal fun rtfToText(rtf: String): String {
    val out = StringBuilder()
    var i = 0
    var skipDepth = 0
    var group = 0
    fun skipDestination(at: Int): Boolean {
        if (at >= rtf.length || rtf[at] != '\\') return false
        val name = controlName(rtf, at + 1).first
        return name == "*" || name in SKIP_DESTINATIONS
    }
    while (i < rtf.length) {
        val c = rtf[i]
        when {
            c == '{' -> {
                group++
                if (skipDepth == 0 && skipDestination(i + 1)) skipDepth = group
                i++
            }
            c == '}' -> {
                if (skipDepth == group) skipDepth = 0
                group--
                i++
            }
            c == '\\' -> {
                if (i + 1 >= rtf.length) break
                val next = rtf[i + 1]
                if (next == '\\' || next == '{' || next == '}') {
                    if (skipDepth == 0) out.append(next)
                    i += 2
                    continue
                }
                if (next == '\'') {
                    if (i + 3 < rtf.length) {
                        val hex = rtf.substring(i + 2, i + 4)
                        val byte = hex.toIntOrNull(16)
                        if (byte != null && skipDepth == 0) out.append(byte.toChar())
                        i += 4
                    } else {
                        i += 2
                    }
                    continue
                }
                if (next == '\n' || next == '\r') {
                    i++
                    continue
                }
                val (name, afterName) = controlName(rtf, i + 1)
                var p = afterName
                var sign = 1
                if (p < rtf.length && (rtf[p] == '-' || rtf[p].isDigit())) {
                    if (rtf[p] == '-') {
                        sign = -1
                        p++
                    }
                    val numStart = p
                    while (p < rtf.length && rtf[p].isDigit()) p++
                    val number = rtf.substring(numStart, p).toIntOrNull()?.times(sign)
                    if (p < rtf.length && rtf[p] == ' ') p++
                    if (skipDepth == 0) {
                        when (name) {
                            "u" -> if (number != null) {
                                val code = if (number < 0) number + 65536 else number
                                out.append(code.toChar())
                                if (p < rtf.length && rtf[p] != '\\' && rtf[p] != '{' && rtf[p] != '}') p++
                            }
                            "par", "line", "page" -> out.append('\n')
                            "tab" -> out.append('\t')
                        }
                    }
                    i = p
                    continue
                }
                if (p < rtf.length && rtf[p] == ' ') p++
                if (skipDepth == 0 && (name == "par" || name == "line" || name == "page")) out.append('\n')
                if (skipDepth == 0 && name == "tab") out.append('\t')
                i = p
            }
            c == '\n' || c == '\r' -> i++
            else -> {
                if (skipDepth == 0) out.append(c)
                i++
            }
        }
    }
    return out.toString().replace(Regex("[ \\t]+\n"), "\n").replace(Regex("\n{3,}"), "\n\n").trim()
}

private val SKIP_DESTINATIONS = setOf(
    "fonttbl", "colortbl", "stylesheet", "info", "pict", "object", "datastore",
    "themedata", "xmlnstbl", "listtable", "listoverridetable", "header", "footer",
    "headerl", "headerr", "footerl", "footerr",
)

private fun controlName(text: String, start: Int): Pair<String, Int> {
    var p = start
    while (p < text.length && text[p].isLetter()) p++
    return text.substring(start, p) to p
}

internal fun parseXml(bytes: ByteArray): org.w3c.dom.Document {
    var data = bytes
    if (data.size >= 3 && data[0] == 0xEF.toByte() && data[1] == 0xBB.toByte() && data[2] == 0xBF.toByte()) {
        data = data.copyOfRange(3, data.size)
    }
    var start = 0
    while (start < data.size && data[start].toInt().toChar().isWhitespace()) start++
    if (start > 0) data = data.copyOfRange(start, data.size)
    val factory = DocumentBuilderFactory.newInstance()
    factory.isNamespaceAware = true
    factory.isExpandEntityReferences = false
    runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
    runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
    runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
    val builder = factory.newDocumentBuilder()
    builder.setEntityResolver { _, _ -> org.xml.sax.InputSource(java.io.StringReader("")) }
    return builder.parse(java.io.ByteArrayInputStream(bytes))
}

internal fun Node.local(): String {
    val name = localName
    return if (!name.isNullOrEmpty()) name else nodeName.substringAfter(':')
}

internal fun Element.children(localName: String): List<Element> {
    val out = mutableListOf<Element>()
    val nodes = childNodes
    for (i in 0 until nodes.length) {
        val node = nodes.item(i)
        if (node is Element && node.local() == localName) out += node
    }
    return out
}

internal fun Element.descendants(localName: String): List<Element> {
    val out = mutableListOf<Element>()
    fun walk(node: Node) {
        val children = node.childNodes
        for (i in 0 until children.length) {
            val child = children.item(i)
            if (child is Element) {
                if (child.local() == localName) out += child
                walk(child)
            }
        }
    }
    walk(this)
    return out
}

internal fun Element.textDeep(): String {
    val sb = StringBuilder()
    fun walk(node: Node) {
        when (node.nodeType) {
            Node.TEXT_NODE, Node.CDATA_SECTION_NODE -> sb.append(node.nodeValue)
            else -> {
                val children = node.childNodes
                for (i in 0 until children.length) walk(children.item(i))
            }
        }
    }
    walk(this)
    return sb.toString()
}

internal fun Element.attr(localName: String): String? {
    val named = attributes ?: return null
    for (i in 0 until named.length) {
        val item = named.item(i)
        val name = if (!item.localName.isNullOrEmpty()) item.localName else item.nodeName.substringAfter(':')
        if (name == localName) return item.nodeValue
    }
    return null
}
