// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

/**
 * Allow-list cleaner for chapter HTML before it is shown in a WebView.
 * Drops script, iframe, and other active elements even when the end tag is missing.
 * Drops on* handlers and javascript: URLs. Keeps ordinary book markup and its text.
 */
object HtmlSanitizer {
    private val dropped = setOf(
        "script", "iframe", "object", "embed", "applet", "meta", "base",
        "form", "svg", "math", "noscript",
    )
    private val urlAttributes = setOf("href", "src", "xlink:href", "action", "formaction", "poster")

    fun sanitize(html: String): String {
        val out = StringBuilder(html.length)
        var i = 0
        while (i < html.length) {
            if (html.startsWith("<!--", i)) {
                val end = html.indexOf("-->", i + 4)
                i = if (end < 0) html.length else end + 3
                continue
            }
            if (html.startsWith("<?", i)) {
                val end = html.indexOf("?>", i + 2)
                i = if (end < 0) html.length else end + 2
                continue
            }
            if (html.startsWith("<!", i)) {
                val end = tagEnd(html, i)
                i = if (end < 0) html.length else end + 1
                continue
            }
            if (html[i] != '<') {
                out.append(html[i])
                i++
                continue
            }
            val closing = i + 1 < html.length && html[i + 1] == '/'
            val name = elementName(html, i)
            if (name != null && name in dropped && !closing) {
                i = endOfElement(html, name, i)
                continue
            }
            val end = tagEnd(html, i)
            if (end < 0 || name == null) {
                i++
                continue
            }
            if (closing) {
                if (name !in dropped) out.append(html, i, end + 1)
                i = end + 1
                continue
            }
            val tag = html.substring(i, end + 1)
            if (name == "link" && !localStylesheet(parseAttributes(tag))) {
                i = end + 1
                continue
            }
            out.append(cleanStartTag(tag, name))
            i = end + 1
        }
        return out.toString()
    }

    /** Tag close, ignoring a `>` that sits inside a quoted attribute. */
    private fun tagEnd(html: String, start: Int): Int {
        var i = start + 1
        var quote: Char? = null
        while (i < html.length) {
            val ch = html[i]
            if (quote != null) {
                if (ch == quote) quote = null
            } else when (ch) {
                '"', '\'' -> quote = ch
                '>' -> return i
            }
            i++
        }
        return -1
    }

    private fun endOfElement(html: String, name: String, start: Int): Int {
        val close = "</$name"
        var from = start + name.length + 1
        while (from < html.length) {
            val found = indexOfIgnoreCase(html, close, from)
            if (found < 0) return html.length
            val after = found + close.length
            if (after >= html.length || !html[after].isLetterOrDigit()) {
                val gt = html.indexOf('>', after)
                return if (gt < 0) html.length else gt + 1
            }
            from = after
        }
        return html.length
    }

    private fun cleanStartTag(tag: String, name: String): String {
        val selfClosing = tag.trimEnd().endsWith("/>")
        val attrs = parseAttributes(tag)
        val kept = attrs.filter { (key, value) -> keepAttribute(key, value) }
        val out = StringBuilder()
        out.append('<').append(name)
        for ((key, value) in kept) {
            out.append(' ').append(key).append("=\"")
            out.append(escape(value))
            out.append('"')
        }
        if (selfClosing) out.append(" /")
        out.append('>')
        return out.toString()
    }

    private fun keepAttribute(name: String, value: String): Boolean {
        val key = name.lowercase()
        if (key.startsWith("on")) return false
        if (key in urlAttributes && dangerousUrl(value)) return false
        return true
    }

    /** A book-local stylesheet. Remote and script URLs are dropped. */
    private fun localStylesheet(attrs: List<Pair<String, String>>): Boolean {
        val rel = attrs.firstOrNull { it.first.equals("rel", true) }?.second?.lowercase().orEmpty()
        val href = attrs.firstOrNull { it.first.equals("href", true) }?.second?.trim().orEmpty()
        if (href.isEmpty() || dangerousUrl(href) || href.contains("://")) return false
        val kinds = rel.split(Regex("\\s+"))
        return "stylesheet" in kinds || href.substringBefore('?').endsWith(".css", ignoreCase = true)
    }

    private fun dangerousUrl(value: String): Boolean {
        val trimmed = value.trim().replace("\u0000", "").lowercase()
        val compact = buildString(trimmed.length) {
            for (ch in trimmed) if (!ch.isWhitespace()) append(ch)
        }
        return compact.startsWith("javascript:") ||
            compact.startsWith("vbscript:") ||
            compact.startsWith("data:text/html")
    }

    private fun parseAttributes(tag: String): List<Pair<String, String>> {
        var i = 1
        while (i < tag.length && tag[i].isWhitespace()) i++
        if (i < tag.length && tag[i] == '/') i++
        while (i < tag.length && (tag[i].isLetterOrDigit() || tag[i] == '-' || tag[i] == ':')) i++
        val attrs = mutableListOf<Pair<String, String>>()
        while (i < tag.length) {
            val ch = tag[i]
            if (ch == '>' || (ch == '/' && i + 1 < tag.length && tag[i + 1] == '>')) break
            if (ch.isWhitespace() || ch == '/') {
                i++
                continue
            }
            val nameStart = i
            while (i < tag.length && (tag[i].isLetterOrDigit() || tag[i] == '-' || tag[i] == ':' || tag[i] == '_')) i++
            if (i == nameStart) {
                i++
                continue
            }
            val attr = tag.substring(nameStart, i)
            while (i < tag.length && (tag[i].isWhitespace() || tag[i] == '/')) i++
            if (i >= tag.length || tag[i] != '=') {
                attrs += attr to ""
                continue
            }
            i++
            while (i < tag.length && tag[i].isWhitespace()) i++
            if (i >= tag.length) break
            val value = when (tag[i]) {
                '"', '\'' -> {
                    val quote = tag[i]
                    val start = ++i
                    while (i < tag.length && tag[i] != quote) i++
                    val text = tag.substring(start, i.coerceAtMost(tag.length))
                    if (i < tag.length) i++
                    text
                }
                else -> {
                    val start = i
                    while (i < tag.length && !tag[i].isWhitespace() && tag[i] != '>' && tag[i] != '/') i++
                    tag.substring(start, i)
                }
            }
            attrs += attr to value
        }
        return attrs
    }

    private fun elementName(html: String, start: Int): String? {
        var i = start + 1
        if (i < html.length && html[i] == '/') i++
        while (i < html.length && html[i].isWhitespace()) i++
        if (i >= html.length || !html[i].isLetter()) return null
        val begin = i
        i++
        while (i < html.length && (html[i].isLetterOrDigit() || html[i] == '-' || html[i] == ':')) i++
        return html.substring(begin, i).lowercase()
    }

    private fun indexOfIgnoreCase(html: String, needle: String, from: Int): Int {
        var i = from
        val last = html.length - needle.length
        while (i <= last) {
            if (html.regionMatches(i, needle, 0, needle.length, ignoreCase = true)) return i
            i++
        }
        return -1
    }

    private fun escape(value: String): String =
        value.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;")
}
