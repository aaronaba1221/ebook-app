// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import java.io.File
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

class ZipRejected(message: String) : Exception(message)

/**
 * Refuses a zip bomb (uncompressed / compressed above [MAX_RATIO], or a total
 * above [MAX_TOTAL_BYTES]) and a zip-slip path. The check reads central-directory
 * sizes and does not inflate the entries.
 */
object ZipSafety {
    const val MAX_RATIO = 1000L
    const val MAX_ENTRY_BYTES = 64L * 1024L * 1024L
    const val MAX_TOTAL_BYTES = 256L * 1024L * 1024L

    data class EntryStat(val name: String, val compressed: Long, val uncompressed: Long)

    fun assess(entries: List<EntryStat>, totalCap: Long = MAX_TOTAL_BYTES): String? {
        var total = 0L
        for (entry in entries) {
            if (isSlip(entry.name)) return "That archive contains an unsafe path."
            val size = entry.uncompressed
            if (size >= 0L && size > MAX_ENTRY_BYTES) return "That archive expands too far."
            if (entry.compressed == 0L && size > MAX_RATIO) return "That archive expands too far."
            if (entry.compressed > 0L && size >= 0L && size / entry.compressed > MAX_RATIO) {
                return "That archive expands too far."
            }
            if (size >= 0L) {
                total += size
                if (total > totalCap) return "That archive expands too far."
            }
        }
        return null
    }

    fun check(file: File) {
        if (!file.isFile) throw ZipRejected("That archive could not be opened.")
        val entries = try {
            ZipFile(file).use { zip ->
                zip.entries().asSequence().map { stat(it) }.toList()
            }
        } catch (error: ZipRejected) {
            throw error
        } catch (error: Exception) {
            throw ZipRejected("That archive is damaged.")
        }
        val reason = assess(entries) ?: return
        throw ZipRejected(reason)
    }

    fun isSlip(name: String): Boolean {
        val cleaned = name.replace('\\', '/')
        if (cleaned.startsWith("/") || cleaned.startsWith("../") || cleaned.contains("/../")) return true
        return cleaned.split('/').any { it == ".." }
    }

    /** Copies [input] and stops once [cap] bytes have been produced. */
    fun copyCapped(input: InputStream, output: java.io.OutputStream, cap: Long): Long {
        val buf = ByteArray(16 * 1024)
        var total = 0L
        while (total < cap) {
            val n = input.read(buf)
            if (n < 0) return total
            val room = (cap - total).coerceAtMost(n.toLong()).toInt()
            output.write(buf, 0, room)
            total += room
            if (room < n) throw ZipRejected("That archive expands too far.")
        }
        if (input.read() >= 0) throw ZipRejected("That archive expands too far.")
        return total
    }

    private fun stat(entry: ZipEntry) = EntryStat(
        name = entry.name,
        compressed = entry.compressedSize,
        uncompressed = entry.size,
    )
}
