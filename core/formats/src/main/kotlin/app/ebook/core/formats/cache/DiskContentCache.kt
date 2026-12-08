// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats.cache

import app.ebook.core.formats.MiniJson
import java.io.File
import java.io.FileOutputStream

class LowStorageException(message: String) : java.io.IOException(message)

/**
 * On-disk cache keyed by a content hash, a kind, and [ConverterVersion].
 * Writes go to a temp file and replace the target only after the bytes are on disk.
 * A full disk deletes the temp file and leaves any previous target in place.
 * The index is reloaded from disk, so it survives process death.
 */
class DiskContentCache(
    val root: File,
    val converterVersion: Int = ConverterVersion.CURRENT,
    var maxBytes: Long = 64L * 1024L * 1024L,
    private val usableSpace: () -> Long = { root.usableSpace.let { if (it <= 0L) Long.MAX_VALUE else it } },
) {
    private val indexFile = File(root, "index.json")
    private val lock = Any()
    private val entries = ArrayList<Entry>()

    init {
        root.mkdirs()
        load()
    }

    fun byteSize(): Long = synchronized(lock) { entries.sumOf { it.bytes } }

    fun get(contentHash: String, kind: String, extra: String = ""): File? = synchronized(lock) {
        val hit = find(contentHash, kind, extra) ?: return null
        val file = File(root, hit.name)
        if (!file.isFile) {
            entries.remove(hit)
            saveIndex()
            return null
        }
        entries.remove(hit)
        entries.add(hit)
        file
    }

    fun put(contentHash: String, kind: String, extra: String = "", bytes: ByteArray): File = synchronized(lock) {
        putStream(contentHash, kind, extra, bytes.size.toLong()) { out -> out.write(bytes) }
    }

    fun putFile(contentHash: String, kind: String, extra: String, source: File): File = synchronized(lock) {
        putStream(contentHash, kind, extra, source.length()) { out ->
            source.inputStream().use { input -> input.copyTo(out) }
        }
    }

    fun clear() = synchronized(lock) {
        entries.clear()
        root.listFiles()?.forEach { child ->
            if (child.name != indexFile.name) child.delete()
        }
        saveIndex()
    }

    private fun putStream(contentHash: String, kind: String, extra: String, hint: Long, write: (java.io.OutputStream) -> Unit): File {
        val name = objectName(contentHash, kind, extra)
        val dest = File(root, name)
        AtomicFiles.write(dest, hint.coerceAtLeast(1L), usableSpace, write)
        entries.removeAll { it.same(contentHash, kind, extra) }
        entries.add(Entry(converterVersion, contentHash, kind, extra, dest.length(), name))
        evict()
        saveIndex()
        return dest
    }

    private fun find(contentHash: String, kind: String, extra: String): Entry? =
        entries.lastOrNull { it.version == converterVersion && it.same(contentHash, kind, extra) }

    private fun objectName(contentHash: String, kind: String, extra: String): String =
        ContentHash.sha256("$converterVersion|$contentHash|$kind|$extra") + ".bin"

    private fun evict() {
        while (entries.sumOf { it.bytes } > maxBytes && entries.isNotEmpty()) {
            val eldest = entries.removeAt(0)
            File(root, eldest.name).delete()
        }
    }

    private fun load() {
        entries.clear()
        if (!indexFile.isFile) return
        val parsed = runCatching { MiniJson.parse(indexFile.readText()) }.getOrNull() as? List<*> ?: return
        for (item in parsed) {
            val map = item as? Map<*, *> ?: continue
            val version = (map["version"] as? Long)?.toInt() ?: (map["version"] as? Int) ?: continue
            val name = map["name"] as? String ?: continue
            val bytes = map["bytes"] as? Long ?: (map["bytes"] as? Int)?.toLong() ?: 0L
            if (version != converterVersion) {
                File(root, name).delete()
                continue
            }
            val file = File(root, name)
            if (!file.isFile) continue
            entries += Entry(
                version = version,
                hash = map["hash"] as? String ?: continue,
                kind = map["kind"] as? String ?: "",
                extra = map["extra"] as? String ?: "",
                bytes = file.length().takeIf { it > 0L } ?: bytes,
                name = name,
            )
        }
        evict()
    }

    private fun saveIndex() {
        val payload = entries.map { entry ->
            mapOf(
                "version" to entry.version,
                "hash" to entry.hash,
                "kind" to entry.kind,
                "extra" to entry.extra,
                "bytes" to entry.bytes,
                "name" to entry.name,
            )
        }
        val bytes = MiniJson.encode(payload).toByteArray(Charsets.UTF_8)
        val tmp = File(root, "index.json.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(indexFile)) {
            indexFile.writeBytes(bytes)
            tmp.delete()
        }
    }

    private data class Entry(
        val version: Int,
        val hash: String,
        val kind: String,
        val extra: String,
        val bytes: Long,
        val name: String,
    ) {
        fun same(contentHash: String, kind: String, extra: String): Boolean =
            hash == contentHash && this.kind == kind && this.extra == extra
    }
}

internal object AtomicFiles {
    fun write(dest: File, hint: Long, usableSpace: () -> Long, write: (java.io.OutputStream) -> Unit) {
        val dir = dest.parentFile ?: throw LowStorageException("Not enough free space to finish saving.")
        dir.mkdirs()
        val need = hint.coerceAtLeast(1L) + 65_536L
        if (usableSpace() < need) {
            throw LowStorageException("Not enough free space to finish saving.")
        }
        val tmp = File(dir, dest.name + ".tmp")
        tmp.delete()
        try {
            FileOutputStream(tmp).use { out ->
                write(out)
                out.fd.sync()
            }
            if (usableSpace() < 4096L) {
                tmp.delete()
                throw LowStorageException("Not enough free space to finish saving.")
            }
            if (!tmp.renameTo(dest)) {
                tmp.delete()
                throw LowStorageException("Couldn't save the file.")
            }
        } catch (error: LowStorageException) {
            tmp.delete()
            throw error
        } catch (error: java.io.IOException) {
            tmp.delete()
            throw LowStorageException(error.message ?: "Not enough free space to finish saving.")
        }
    }
}
