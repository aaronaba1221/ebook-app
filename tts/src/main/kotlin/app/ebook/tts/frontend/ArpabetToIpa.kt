// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.frontend

/**
 * CMUdict/g2p_en ARPAbet → espeak-style IPA for the Piper en_US symbol set.
 *
 * Port of Echo's `clean_map.arpa_to_ipa2` (license-audit/tools/clean_map.py): a
 * hand-written mapping calibrated on symbol conventions (stress before the vowel,
 * flap, r-coloured vowels). No espeak dictionary text is copied.
 */
object ArpabetToIpa {
    private val BASE = mapOf(
        "AA" to "ɑː", "AE" to "æ", "AH" to "ʌ", "AO" to "ɔː", "AW" to "aʊ", "AY" to "aɪ",
        "EH" to "ɛ", "ER" to "ɜː", "EY" to "eɪ", "IH" to "ɪ", "IY" to "iː", "OW" to "oʊ",
        "OY" to "ɔɪ", "UH" to "ʊ", "UW" to "uː",
        "B" to "b", "CH" to "tʃ", "D" to "d", "DH" to "ð", "F" to "f", "G" to "ɡ", "HH" to "h",
        "JH" to "dʒ", "K" to "k", "L" to "l", "M" to "m", "N" to "n", "NG" to "ŋ", "P" to "p",
        "R" to "ɹ", "S" to "s", "SH" to "ʃ", "T" to "t", "TH" to "θ", "V" to "v", "W" to "w",
        "Y" to "j", "Z" to "z", "ZH" to "ʒ",
    )
    private val VOWELS = setOf(
        "AA", "AE", "AH", "AO", "AW", "AY", "EH", "ER", "EY", "IH", "IY", "OW", "OY", "UH", "UW",
    )

    fun convert(
        phonemes: List<String>,
        flap: Boolean = true,
        weak: Boolean = true,
        ihWeak: Boolean = true,
        dropSecondary: Boolean = true,
    ): String {
        val seq = phonemes.map { split(it) }
        val n = seq.size
        val out = StringBuilder()
        fun isVowel(i: Int) = i in 0 until n && seq[i].first in VOWELS
        for (i in 0 until n) {
            val (base, stress) = seq[i]
            val next = if (i + 1 < n) seq[i + 1].first else null
            if (base in VOWELS) {
                val mark = when (stress) {
                    "1" -> "ˈ"
                    "2" -> if (dropSecondary) "" else "ˌ"
                    else -> ""
                }
                val ipa = when {
                    base == "AH" && stress == "0" ->
                        if (weak && (i == 0 || i == n - 1)) "ɐ" else "ə"
                    base == "ER" && stress == "0" -> "ɚ"
                    base == "ER" -> "ɜː"
                    base == "IY" && stress == "0" -> "i"
                    base == "IH" && stress == "0" ->
                        if (ihWeak) {
                            if (next != "NG") "ᵻ" else "ɪ"
                        } else {
                            "ɪ"
                        }
                    base == "IY" && next == "R" -> "ɪ"
                    base == "AO" && (next == "NG" || next == "F") -> "ɔ"
                    base == "UH" && next == "R" -> "ʊ"
                    else -> BASE[base] ?: error("unknown ARPAbet $base")
                }
                out.append(mark).append(ipa)
            } else if (
                flap &&
                (base == "T" || base == "D") &&
                isVowel(i - 1) &&
                isVowel(i + 1) &&
                seq[i + 1].second == "0" &&
                seq[i - 1].second in setOf("1", "2", "0") &&
                !(i + 2 < n && seq[i + 2].first == "N" && seq[i + 1].first == "AH")
            ) {
                out.append("ɾ")
            } else {
                out.append(BASE[base] ?: error("unknown ARPAbet $base"))
            }
        }
        return out.toString()
    }

    fun toCodepoints(phonemes: List<String>, clusters: ClusterMap): IntArray {
        val ipa = convert(phonemes)
        val cps = ipa.codePoints().toArray()
        return clusters.merge(cps)
    }

    private fun split(token: String): Pair<String, String?> {
        val m = PHONEME.matchEntire(token) ?: error("not ARPAbet: $token")
        return m.groupValues[1] to m.groupValues[2].ifEmpty { null }
    }

    private val PHONEME = Regex("([A-Z]+)([012])?")
}
