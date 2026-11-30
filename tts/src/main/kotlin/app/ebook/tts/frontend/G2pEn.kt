// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.frontend

import java.io.File
import java.text.Normalizer as JNorm

/**
 * Kotlin port of the g2p_en GRU (`Kyubyong/g2p`, Apache-2.0): only the neural
 * `predict()` path. NLTK, CMUdict lookup, POS tagging and number expansion are
 * not ported — in-vocabulary words come from our espeak lexicon.
 *
 * Inference matches the numpy in g2p.py (encode → encoder GRU → decoder GRU,
 * max 20 steps, stop at `</s>`).
 */
class G2pEn(
    weights: NpzWeights,
    private val clusters: ClusterMap,
) {
    constructor(npz: File, clusters: ClusterMap = ClusterMap.defaultPiper()) :
        this(NpzWeights(npz), clusters)

    private val encEmb = weights["enc_emb"]
    private val encWih = weights["enc_w_ih"]
    private val encWhh = weights["enc_w_hh"]
    private val encBih = weights["enc_b_ih"]
    private val encBhh = weights["enc_b_hh"]
    private val decEmb = weights["dec_emb"]
    private val decWih = weights["dec_w_ih"]
    private val decWhh = weights["dec_w_hh"]
    private val decBih = weights["dec_b_ih"]
    private val decBhh = weights["dec_b_hh"]
    private val fcW = weights["fc_w"]
    private val fcB = weights["fc_b"]
    private val hidden = encWhh.cols

    fun predictArpa(word: String): List<String>? {
        val folded = fold(word)
        if (folded.isEmpty()) return null
        val enc = encode(folded)
        val steps = folded.length + 1
        val hEnc = FloatArray(hidden)
        var last = hEnc
        for (t in 0 until steps) {
            val x = FloatArray(encEmb.cols)
            System.arraycopy(enc, t * encEmb.cols, x, 0, encEmb.cols)
            last = gruCell(x, last, encWih, encWhh, encBih, encBhh)
        }
        var h = last
        var dec = rowOf(decEmb, START_ID)
        val preds = ArrayList<String>(8)
        for (i in 0 until MAX_DECODE) {
            h = gruCell(dec, h, decWih, decWhh, decBih, decBhh)
            val pred = argmaxLogits(h)
            if (pred == END_ID) break
            preds.add(PHONEMES.getOrElse(pred) { "<unk>" })
            if (pred in 0 until decEmb.rows) dec = rowOf(decEmb, pred) else break
        }
        return preds
    }

    fun phonemize(word: String): IntArray? {
        val arpa = predictArpa(word) ?: return null
        if (arpa.isEmpty() || arpa.any { it == "<unk>" || it == "<pad>" || it == "<s>" }) return null
        return ArpabetToIpa.toCodepoints(arpa, clusters)
    }

    private fun encode(word: String): FloatArray {
        val ids = IntArray(word.length + 1)
        for (i in word.indices) ids[i] = G2IDX[word[i]] ?: UNK_ID
        ids[word.length] = EOS_ID
        val width = encEmb.cols
        val out = FloatArray(ids.size * width)
        for (i in ids.indices) {
            System.arraycopy(encEmb.data, ids[i] * width, out, i * width, width)
        }
        return out
    }

    private fun gruCell(
        x: FloatArray,
        h: FloatArray,
        wIh: FloatTensor,
        wHh: FloatTensor,
        bIh: FloatTensor,
        bHh: FloatTensor,
    ): FloatArray {
        val rznIh = matvecAdd(wIh, x, bIh.data)
        val rznHh = matvecAdd(wHh, h, bHh.data)
        val split = rznIh.size * 2 / 3
        val rSize = split / 2
        val r = FloatArray(rSize)
        val z = FloatArray(rSize)
        val n = FloatArray(rznIh.size - split)
        for (i in 0 until rSize) r[i] = sigmoid(rznIh[i] + rznHh[i])
        for (i in 0 until rSize) z[i] = sigmoid(rznIh[rSize + i] + rznHh[rSize + i])
        for (i in n.indices) n[i] = kotlin.math.tanh(rznIh[split + i] + r[i] * rznHh[split + i])
        val out = FloatArray(h.size)
        for (i in out.indices) out[i] = (1f - z[i]) * n[i] + z[i] * h[i]
        return out
    }

    private fun matvecAdd(w: FloatTensor, x: FloatArray, b: FloatArray): FloatArray {
        // w is (out, in); numpy does x @ w.T + b
        val out = FloatArray(w.rows)
        val cols = w.cols
        val wd = w.data
        for (i in 0 until w.rows) {
            var s = b[i]
            val row = i * cols
            for (j in 0 until cols) s += x[j] * wd[row + j]
            out[i] = s
        }
        return out
    }

    private fun argmaxLogits(h: FloatArray): Int {
        // logits = h @ fc_w.T + fc_b ; fc_w is (74, 128)
        val classes = fcW.rows
        val width = fcW.cols
        var best = 0
        var bestV = Float.NEGATIVE_INFINITY
        val wd = fcW.data
        val bias = fcB.data
        for (i in 0 until classes) {
            var s = bias[i]
            val row = i * width
            for (j in 0 until width) s += h[j] * wd[row + j]
            if (s > bestV) {
                bestV = s
                best = i
            }
        }
        return best
    }

    companion object {
        private const val MAX_DECODE = 20
        private const val UNK_ID = 1
        private const val EOS_ID = 2
        private const val START_ID = 2 // phoneme <s>
        private const val END_ID = 3 // phoneme </s>

        private val GRAPHEMES = listOf("<pad>", "<unk>", "</s>") + ('a'..'z').map { it.toString() }
        private val G2IDX: Map<Char, Int> = buildMap {
            GRAPHEMES.forEachIndexed { idx, g -> if (g.length == 1) put(g[0], idx) }
        }
        private val PHONEMES = listOf("<pad>", "<unk>", "<s>", "</s>") + listOf(
            "AA0", "AA1", "AA2", "AE0", "AE1", "AE2", "AH0", "AH1", "AH2", "AO0",
            "AO1", "AO2", "AW0", "AW1", "AW2", "AY0", "AY1", "AY2", "B", "CH", "D", "DH",
            "EH0", "EH1", "EH2", "ER0", "ER1", "ER2", "EY0", "EY1",
            "EY2", "F", "G", "HH",
            "IH0", "IH1", "IH2", "IY0", "IY1", "IY2", "JH", "K", "L",
            "M", "N", "NG", "OW0", "OW1",
            "OW2", "OY0", "OY1", "OY2", "P", "R", "S", "SH", "T", "TH",
            "UH0", "UH1", "UH2", "UW",
            "UW0", "UW1", "UW2", "V", "W", "Y", "Z", "ZH",
        )

        fun fold(word: String): String {
            val d = JNorm.normalize(word, JNorm.Form.NFD)
            val sb = StringBuilder()
            for (c in d) {
                val cat = Character.getType(c)
                if (cat == Character.NON_SPACING_MARK.toInt()) continue
                val l = c.lowercaseChar()
                if (l in 'a'..'z') sb.append(l)
            }
            return sb.toString()
        }

        private fun sigmoid(x: Float): Float = (1.0 / (1.0 + kotlin.math.exp(-x.toDouble()))).toFloat()

        private fun rowOf(t: FloatTensor, i: Int): FloatArray {
            val row = FloatArray(t.cols)
            t.row(i, row)
            return row
        }
    }
}
