// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.frontend

/**
 * Text → phoneme-codepoint frontend for sherpa-onnx v2 (`GenerationConfig.phonemeCodepoints`).
 * Path: lexicon → possessive 's → g2p_en GRU → letter spell-out → PUA cluster merge
 * → drop symbols the voice never saw. Pure Kotlin/JVM; no Android types.
 *
 * [SpeechRequest] text is already normalised by `:core:text`; this class still
 * tokenizes and phonemizes, including leftover digits by spelling them out.
 */
class LexiconG2pFrontend(
    private val lexicon: PronunciationLexicon,
    private val g2p: G2pEn?,
    private val clusters: ClusterMap,
    private val known: Set<Int>,
) {
    private val tokenRe = Regex("""[\p{L}\p{M}\p{N}]+(?:['’][\p{L}\p{M}]+)*|[,;:.!?]""")
    private val cache = HashMap<String, IntArray?>()

    var words: Long = 0
        private set
    var lexiconHits: Long = 0
        private set
    var g2pCalls: Long = 0
        private set
    var spelled: Long = 0
        private set
    var skipped: Long = 0
        private set

    fun splitSentences(text: String): List<String> = SentenceSplitter.split(text)

    fun phonemize(text: String): List<IntArray> = phonemizeDetailed(text).map { it.codepoints }

    /**
     * Phonemize one sentence or clause without running [SentenceSplitter].
     * Clause synthesis calls this once per piece so a long sentence is not
     * re-cut into extra seek units.
     */
    fun phonemizeSpan(text: String): SentencePhones = sentence(text)

    data class SentencePhones(
        val text: String,
        val codepoints: IntArray,
        /** Per-word phoneme strings (PUA already merged) for [app.ebook.tts.WordTimingEstimator]. */
        val wordPhones: List<String>,
    )

    fun phonemizeDetailed(text: String): List<SentencePhones> {
        val out = ArrayList<SentencePhones>()
        for (s in SentenceSplitter.split(text)) {
            val sent = sentence(s)
            if (sent.codepoints.isNotEmpty()) out.add(sent)
        }
        return out
    }

    private fun word(w: String): IntArray? {
        words++
        val k = lexiconKey(w)
        lexicon.lookup(k)?.let { lexiconHits++; return it }
        if (cache.containsKey(k)) return cache[k]
        var r: IntArray? = null
        if (k.endsWith("'s") && k.length > 2) {
            val stem = lexicon.lookup(k.dropLast(2))
            if (stem != null && stem.isNotEmpty()) {
                val last = stem.last()
                val suffix = when {
                    last in SIBILANT -> intArrayOf('ɪ'.code, 'z'.code)
                    last in VOICELESS -> intArrayOf('s'.code)
                    else -> intArrayOf('z'.code)
                }
                r = stem + suffix
            }
        }
        if (r == null && g2p != null) {
            g2pCalls++
            r = g2p.phonemize(k)
        }
        if (r == null) {
            r = spellOut(k)
            if (r != null) spelled++
        }
        cache[k] = r
        return r
    }

    private fun sentence(s: String): SentencePhones {
        val cps = ArrayList<Int>(s.length * 2)
        val wordPhones = ArrayList<String>()
        for (m in tokenRe.findAll(s)) {
            val t = m.value
            if (t.length == 1 && t[0] in ",;:.!?") {
                cps.add(t[0].code)
                if (t[0] == ',' || t[0] == ';' || t[0] == ':') cps.add(' '.code)
            } else {
                val p = word(t)
                if (p == null || p.isEmpty()) {
                    skipped++
                    continue
                }
                if (cps.isNotEmpty() && cps.last() != ' '.code) cps.add(' '.code)
                for (c in p) cps.add(c)
                wordPhones.add(codepointsToSpacedTokens(p))
            }
        }
        val merged = clusters.merge(cps.toIntArray())
        val kept = merged.filter { it in known }
        return SentencePhones(s, kept.toIntArray(), wordPhones)
    }

    private fun spellOut(key: String): IntArray? {
        val letters = key.filter { it in 'a'..'z' }
        if (letters.isEmpty()) return null
        val cps = ArrayList<Int>()
        for (ch in letters) {
            val p = lexicon.lookup(ch.toString()) ?: LETTER[ch] ?: continue
            if (cps.isNotEmpty()) cps.add(' '.code)
            for (c in p) cps.add(c)
        }
        return if (cps.isEmpty()) null else cps.toIntArray()
    }

    companion object {
        private val SIBILANT = "sʃzʒ".map { it.code }.toSet()
        private val VOICELESS = "ptkfθ".map { it.code }.toSet()

        /** Fallback letter names as IPA (used only when the lexicon has no single-letter entry). */
        private val LETTER: Map<Char, IntArray> = mapOf(
            'a' to "ˈeɪ", 'b' to "bˈiː", 'c' to "sˈiː", 'd' to "dˈiː", 'e' to "ˈiː",
            'f' to "ˈɛf", 'g' to "dʒˈiː", 'h' to "ˈeɪtʃ", 'i' to "ˈaɪ", 'j' to "dʒˈeɪ",
            'k' to "kˈeɪ", 'l' to "ˈɛl", 'm' to "ˈɛm", 'n' to "ˈɛn", 'o' to "ˈoʊ",
            'p' to "pˈiː", 'q' to "kjˈuː", 'r' to "ˈɑːɹ", 's' to "ˈɛs", 't' to "tˈiː",
            'u' to "jˈuː", 'v' to "vˈiː", 'w' to "dˈʌbəljˈuː", 'x' to "ˈɛks", 'y' to "wˈaɪ",
            'z' to "zˈiː",
        ).mapValues { (_, ipa) -> ipa.codePoints().toArray() }

        fun codepointsToString(cps: IntArray): String {
            val sb = StringBuilder()
            for (c in cps) sb.appendCodePoint(c)
            return sb.toString()
        }

        fun codepointsToSpacedTokens(cps: IntArray): String {
            val sb = StringBuilder()
            for (i in cps.indices) {
                if (i > 0) sb.append(' ')
                sb.appendCodePoint(cps[i])
            }
            return sb.toString()
        }
    }
}
