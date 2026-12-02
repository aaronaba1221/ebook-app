// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.frontend

import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.text.Normalizer as JNorm
import java.util.Locale

fun lexiconKey(s: String): String {
    val a = JNorm.normalize(s, JNorm.Form.NFC).lowercase(Locale.ROOT)
    return JNorm.normalize(a, JNorm.Form.NFC)
}

interface PronunciationLexicon {
    val size: Int
    fun lookup(key: String): IntArray?
}

/**
 * Heap lexicon from `lexicon.txt` (`word || p h o n e s`, later duplicates win).
 * Same parse as sherpa's lexicon file and the build-time bundle.
 */
class TxtLexicon(private val map: Map<String, IntArray>) : PronunciationLexicon {
    override val size: Int get() = map.size
    override fun lookup(key: String): IntArray? = map[key]

    companion object {
        fun load(stream: InputStream): TxtLexicon =
            stream.bufferedReader(StandardCharsets.UTF_8).use { reader ->
                build(generateSequence { reader.readLine() })
            }

        fun load(lines: Iterable<String>): TxtLexicon = build(lines.asSequence())

        private fun build(lines: Sequence<String>): TxtLexicon {
            val map = HashMap<String, IntArray>(1 shl 18)
            for (line0 in lines) {
                if (line0.isEmpty() || line0[0] == '#') continue
                val sep = line0.indexOf("||")
                val key: String
                val ph: String
                if (sep >= 0) {
                    key = lexiconKey(line0.substring(0, sep).trim())
                    ph = line0.substring(sep + 2)
                } else {
                    val sp = line0.indexOf(' ')
                    if (sp < 0) continue
                    key = lexiconKey(line0.substring(0, sp))
                    ph = line0.substring(sp + 1)
                }
                if (key.isEmpty()) continue
                val sb = StringBuilder()
                var any = false
                for (tok in ph.trim().split(Regex("\\s+"))) {
                    if (tok.isNotEmpty()) {
                        sb.append(tok)
                        any = true
                    }
                }
                if (!any) continue
                map[key] = sb.toString().codePoints().toArray()
            }
            return TxtLexicon(map)
        }
    }
}
