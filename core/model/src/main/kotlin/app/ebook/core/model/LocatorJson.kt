// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.model

/**
 * Readium Locator JSON. Extension locations are siblings of `progression`, not a nested object,
 * matching `Locator.Locations.toJSON` in kotlin-toolkit 3.4.0.
 */
internal object LocatorJson {
    fun write(locator: Locator): String = buildString {
        append('{')
        field("href", locator.href)
        comma(); field("type", locator.type)
        locator.title?.let { comma(); field("title", it) }
        comma(); append("\"locations\":{")
        var wrote = false
        if (locator.fragments.isNotEmpty()) {
            append("\"fragments\":[")
            locator.fragments.forEachIndexed { index, fragment ->
                if (index > 0) append(',')
                append(quote(fragment))
            }
            append(']')
            wrote = true
        }
        locator.progression?.let {
            if (wrote) append(',')
            append("\"progression\":"); append(number(it))
            wrote = true
        }
        locator.position?.takeIf { it > 0 }?.let {
            if (wrote) append(',')
            append("\"position\":"); append(it)
            wrote = true
        }
        locator.totalProgression?.let {
            if (wrote) append(',')
            append("\"totalProgression\":"); append(number(it))
            wrote = true
        }
        for ((key, value) in locator.extras.toSortedMap()) {
            if (key in reserved) continue
            if (wrote) append(',')
            append(quote(key)); append(':'); append(quote(value))
            wrote = true
        }
        append('}')
        if (locator.before != null || locator.highlight != null || locator.after != null) {
            comma()
            append("\"text\":{")
            var textWrote = false
            locator.before?.let { append("\"before\":"); append(quote(it)); textWrote = true }
            locator.highlight?.let {
                if (textWrote) append(',')
                append("\"highlight\":"); append(quote(it)); textWrote = true
            }
            locator.after?.let {
                if (textWrote) append(',')
                append("\"after\":"); append(quote(it))
            }
            append('}')
        }
        append('}')
    }

    fun read(raw: String): Locator? {
        val value = runCatching { Json.parse(raw) }.getOrNull() as? Map<*, *> ?: return null
        val href = value["href"] as? String ?: return null
        val type = value["type"] as? String ?: return null
        val locations = value["locations"] as? Map<*, *>
        val fragments = (locations?.get("fragments") as? List<*>)?.mapNotNull { it as? String }.orEmpty()
        val progression = doubleInUnit(locations?.get("progression"))
        val position = (locations?.get("position") as? Number)?.toInt()?.takeIf { it > 0 }
        val total = doubleInUnit(locations?.get("totalProgression"))
        val extras = linkedMapOf<String, String>()
        locations?.forEach { (key, item) ->
            val name = key as? String ?: return@forEach
            if (name in reserved) return@forEach
            val text = scalar(item) ?: return@forEach
            extras[name] = text
        }
        val text = value["text"] as? Map<*, *>
        return Locator(
            href = href,
            type = type,
            title = value["title"] as? String,
            fragments = fragments,
            progression = progression,
            position = position,
            totalProgression = total,
            extras = extras,
            before = text?.get("before") as? String,
            highlight = text?.get("highlight") as? String,
            after = text?.get("after") as? String,
        )
    }

    private val reserved = setOf("fragments", "fragment", "progression", "position", "totalProgression")

    private fun StringBuilder.field(name: String, value: String) {
        append(quote(name)); append(':'); append(quote(value))
    }

    private fun StringBuilder.comma() = append(',')

    private fun number(value: Double): String {
        if (value.isNaN() || value.isInfinite()) return "0.0"
        val plain = java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
        return if ('.' in plain) plain else "$plain.0"
    }

    private fun doubleInUnit(value: Any?): Double? {
        val number = value as? Number ?: return null
        val double = number.toDouble()
        return double.takeIf { it in 0.0..1.0 }
    }

    private fun scalar(value: Any?): String? = when (value) {
        null -> null
        is String -> value
        is Number -> {
            val double = value.toDouble()
            if (double % 1.0 == 0.0) value.toLong().toString() else number(double)
        }
        is Boolean -> value.toString()
        else -> null
    }

    private fun quote(text: String): String = buildString {
        append('"')
        for (c in text) {
            when (c) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (c.code < 0x20) append("\\u%04x".format(c.code)) else append(c)
            }
        }
        append('"')
    }
}

/** Minimal JSON for locator documents. Objects, arrays, strings, numbers, booleans, and null. */
private object Json {
    fun parse(text: String): Any? = Parser(text).parseValue()

    private class Parser(val text: String) {
        var i = 0

        fun parseValue(): Any? {
            skip()
            if (i >= text.length) error("empty json")
            return when (val c = text[i]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> if (c == '-' || c.isDigit()) parseNumber() else error("bad json at $i")
            }
        }

        private fun parseObject(): Map<String, Any?> {
            expect('{')
            val map = linkedMapOf<String, Any?>()
            skip()
            if (peek('}')) {
                i++
                return map
            }
            while (i < text.length) {
                skip()
                val key = parseString()
                skip(); expect(':')
                map[key] = parseValue()
                skip()
                when {
                    peek('}') -> { i++; return map }
                    peek(',') -> i++
                    else -> error("bad object at $i")
                }
            }
            error("unclosed object")
        }

        private fun parseArray(): List<Any?> {
            expect('[')
            val list = mutableListOf<Any?>()
            skip()
            if (peek(']')) {
                i++
                return list
            }
            while (i < text.length) {
                list += parseValue()
                skip()
                when {
                    peek(']') -> { i++; return list }
                    peek(',') -> i++
                    else -> error("bad array at $i")
                }
            }
            error("unclosed array")
        }

        private fun parseString(): String {
            expect('"')
            val out = StringBuilder()
            while (i < text.length) {
                when (val c = text[i++]) {
                    '"' -> return out.toString()
                    '\\' -> {
                        if (i >= text.length) error("bad escape")
                        when (val e = text[i++]) {
                            '"', '\\', '/' -> out.append(e)
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000c')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                val hex = text.substring(i, (i + 4).coerceAtMost(text.length))
                                if (hex.length < 4) error("bad unicode")
                                out.append(hex.toInt(16).toChar())
                                i += 4
                            }
                            else -> error("bad escape")
                        }
                    }
                    else -> out.append(c)
                }
            }
            error("unclosed string")
        }

        private fun parseNumber(): Number {
            val start = i
            if (peek('-')) i++
            while (i < text.length && text[i].isDigit()) i++
            var dot = false
            if (peek('.')) {
                dot = true
                i++
                while (i < text.length && text[i].isDigit()) i++
            }
            val token = text.substring(start, i)
            return if (dot) token.toDouble() else token.toLong()
        }

        private fun literal(word: String, value: Any?): Any? {
            if (!text.startsWith(word, i)) error("bad literal")
            i += word.length
            return value
        }

        private fun expect(c: Char) {
            skip()
            if (i >= text.length || text[i] != c) error("expected $c at $i")
            i++
        }

        private fun peek(c: Char): Boolean = i < text.length && text[i] == c

        private fun skip() {
            while (i < text.length && text[i].isWhitespace()) i++
        }
    }
}
