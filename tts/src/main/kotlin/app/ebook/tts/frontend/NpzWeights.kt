// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.frontend

import java.io.ByteArrayInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipInputStream

/** A C-order little-endian float32 ndarray loaded from a `.npy` / `.npz` file. */
class FloatTensor(val shape: IntArray, val data: FloatArray) {
    val rows: Int get() = if (shape.isEmpty()) 1 else shape[0]
    val cols: Int get() = if (shape.size < 2) 1 else shape[1]

    fun row(i: Int, dest: FloatArray) {
        val c = cols
        require(dest.size == c)
        System.arraycopy(data, i * c, dest, 0, c)
    }
}

/**
 * Reads NumPy `.npz` archives (zip of `.npy` files). Only little-endian float32,
 * C-order arrays are accepted — that is the layout of g2p_en's `checkpoint20.npz`.
 */
class NpzWeights(bytes: ByteArray) {
    private val tensors = HashMap<String, FloatTensor>()

    constructor(file: File) : this(file.readBytes())

    init {
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                var name = entry.name
                if (name.endsWith(".npy")) name = name.dropLast(4)
                tensors[name] = readNpy(zip.readBytes())
            }
        }
        require(tensors.isNotEmpty()) { "npz archive contained no arrays" }
    }

    operator fun get(name: String): FloatTensor =
        tensors[name] ?: error("npz is missing array $name")

    companion object {
        private val MAGIC = byteArrayOf(0x93.toByte(), 'N'.code.toByte(), 'U'.code.toByte(), 'M'.code.toByte(), 'P'.code.toByte(), 'Y'.code.toByte())

        fun readNpy(bytes: ByteArray): FloatTensor {
            require(bytes.size >= 10) { "npy too short" }
            for (i in MAGIC.indices) require(bytes[i] == MAGIC[i]) { "not an npy file" }
            val major = bytes[6].toInt() and 0xff
            val headerLen: Int
            val headerOff: Int
            when (major) {
                1 -> {
                    headerLen = ByteBuffer.wrap(bytes, 8, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xffff
                    headerOff = 10
                }
                2, 3 -> {
                    headerLen = ByteBuffer.wrap(bytes, 8, 4).order(ByteOrder.LITTLE_ENDIAN).int
                    headerOff = 12
                }
                else -> error("unsupported npy version $major")
            }
            val header = bytes.decodeToString(headerOff, headerOff + headerLen)
            require("<f4" in header || "<f8" in header || "|f8" in header || header.contains("'<f4'")) {
                "only little-endian float arrays are supported: $header"
            }
            require("fortran_order': False" in header || "fortran_order': false" in header) {
                "fortran-order arrays are not supported: $header"
            }
            val shapeMatch = Regex("""'shape':\s*\(([^)]*)\)""").find(header)
                ?: error("npy header has no shape: $header")
            val dims = shapeMatch.groupValues[1].split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { it.toInt() }
            val shape = if (dims.isEmpty()) intArrayOf() else dims.toIntArray()
            var count = 1
            for (d in shape) count *= d
            val dataOff = headerOff + headerLen
            val data = ByteBuffer.wrap(bytes, dataOff, bytes.size - dataOff).order(ByteOrder.LITTLE_ENDIAN)
            require("<f8" !in header) { "float64 npy is not used by g2p_en" }
            val values = FloatArray(count)
            for (i in 0 until count) values[i] = data.float
            return FloatTensor(shape, values)
        }
    }
}
