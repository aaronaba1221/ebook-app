// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.frontend

/**
 * Piper diphthong clusters merged to private-use stand-ins (U+E000..U+E004 for
 * aɪ aʊ ɔɪ eɪ oʊ on en_US-hifi_tts_92-medium and its fine-tunes).
 */
class ClusterMap(val pairs: List<Triple<Int, Int, Int>>) {
    fun merge(cps: IntArray): IntArray {
        val out = IntArray(cps.size)
        var n = 0
        var i = 0
        while (i < cps.size) {
            var hit = -1
            if (i + 1 < cps.size) {
                for (p in pairs) {
                    if (cps[i] == p.first && cps[i + 1] == p.second) {
                        hit = p.third
                        break
                    }
                }
            }
            if (hit >= 0) {
                out[n++] = hit
                i += 2
            } else {
                out[n++] = cps[i]
                i++
            }
        }
        return out.copyOf(n)
    }

    companion object {
        fun defaultPiper() = ClusterMap(
            listOf(
                Triple('a'.code, 'ɪ'.code, 0xE000),
                Triple('a'.code, 'ʊ'.code, 0xE001),
                Triple('ɔ'.code, 'ɪ'.code, 0xE002),
                Triple('e'.code, 'ɪ'.code, 0xE003),
                Triple('o'.code, 'ʊ'.code, 0xE004),
            ),
        )

        /**
         * Reads `clusters.json` as either `{"aɪ":{"codepoint":"…","u":"U+E000","id":161}}`
         * or a flat `{"aɪ": 57344}` map.
         */
        fun fromJson(text: String): ClusterMap {
            val pairs = ArrayList<Triple<Int, Int, Int>>()
            val entry = Regex(""""([^"]+)"\s*:\s*(?:(\d+)|\{([^}]*)\})""")
            for (m in entry.findAll(text)) {
                val k = m.groupValues[1]
                if (k.codePointCount(0, k.length) != 2) continue
                val first = k.codePointAt(0)
                val second = k.codePointAt(k.offsetByCodePoints(0, 1))
                val pua = if (m.groupValues[2].isNotEmpty()) {
                    m.groupValues[2].toInt()
                } else {
                    val body = m.groupValues[3]
                    val u = Regex(""""u"\s*:\s*"U\+([0-9A-Fa-f]+)"""").find(body)
                    val cp = Regex(""""codepoint"\s*:\s*"([^"]*)"""").find(body)
                    when {
                        u != null -> u.groupValues[1].toInt(16)
                        cp != null -> cp.groupValues[1].codePointAt(0)
                        else -> continue
                    }
                }
                pairs.add(Triple(first, second, pua))
            }
            require(pairs.isNotEmpty()) { "clusters.json had no diphthong pairs" }
            return ClusterMap(pairs)
        }
    }
}

/** tokens.txt: `"<symbol> <id>"`; a space symbol is the line `"  3"`. */
fun readTokenCodepoints(lines: List<String>): Set<Int> {
    val s = HashSet<Int>()
    for (l in lines) {
        if (l.isBlank()) continue
        val idx = l.lastIndexOf(' ')
        if (idx < 0) continue
        val sym = if (idx == 0) " " else l.substring(0, idx)
        if (sym.codePointCount(0, sym.length) == 1) s.add(sym.codePointAt(0))
    }
    return s
}
