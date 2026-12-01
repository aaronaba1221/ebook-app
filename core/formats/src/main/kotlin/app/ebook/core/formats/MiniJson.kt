// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

/** Small JSON codec for the library index and reading-copy metadata. Strings, booleans, longs, lists, and maps. */
internal object MiniJson {
    fun encode(value: Any?): String = buildString { write(value) }

    fun parse(text: String): Any? = Parser(text).parseValue()

    private fun StringBuilder.write(value: Any?) {
        when (value) {
            null -> append("null")
            is String -> append(quote(value))
            is Boolean -> append(if (value) "true" else "false")
            is Int -> append(value)
            is Long -> append(value)
            is List<*> -> {
                append('[')
                value.forEachIndexed { i, item ->
                    if (i > 0) append(',')
                    write(item)
                }
                append(']')
            }
            is Map<*, *> -> {
                append('{')
                var first = true
                for ((key, item) in value) {
                    if (!first) append(',')
                    first = false
                    append(quote(key.toString()))
                    append(':')
                    write(item)
                }
                append('}')
            }
            else -> error("MiniJson cannot encode ${value::class.simpleName}")
        }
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
                skip()
                expect(':')
                val value = parseValue()
                map[key] = value
                skip()
                when {
                    peek('}') -> {
                        i++
                        return map
                    }
                    peek(',') -> i++
                    else -> error("expected , or } at $i")
                }
            }
            error("unterminated object")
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
                    peek(']') -> {
                        i++
                        return list
                    }
                    peek(',') -> i++
                    else -> error("expected , or ] at $i")
                }
            }
            error("unterminated array")
        }

        private fun parseString(): String {
            expect('"')
            val out = StringBuilder()
            while (i < text.length) {
                val c = text[i++]
                when (c) {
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
                                if (i + 4 > text.length) error("bad unicode escape")
                                val hex = text.substring(i, i + 4)
                                out.append(hex.toInt(16).toChar())
                                i += 4
                            }
                            else -> error("bad escape $e")
                        }
                    }
                    else -> out.append(c)
                }
            }
            error("unterminated string")
        }

        private fun parseNumber(): Long {
            val start = i
            if (peek('-')) i++
            while (i < text.length && text[i].isDigit()) i++
            return text.substring(start, i).toLong()
        }

        private fun literal(word: String, value: Any?): Any? {
            if (!text.startsWith(word, i)) error("expected $word")
            i += word.length
            return value
        }

        private fun skip() {
            while (i < text.length && text[i].isWhitespace()) i++
        }

        private fun peek(c: Char) = i < text.length && text[i] == c

        private fun expect(c: Char) {
            skip()
            if (!peek(c)) error("expected $c at $i")
            i++
        }
    }
}

internal fun Any?.jsonMap(): Map<String, Any?> = this as? Map<String, Any?> ?: error("expected object")

internal fun Any?.jsonList(): List<Any?> = this as? List<Any?> ?: emptyList()

internal fun Any?.jsonString(): String = this as? String ?: ""

internal fun Any?.jsonBool(): Boolean = this as? Boolean ?: false
