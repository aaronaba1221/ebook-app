// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import app.ebook.core.model.BookFormat
import com.github.junrar.Archive
import com.github.junrar.Junrar
import java.io.File
import java.io.FileOutputStream

/** Extracts a clear CBR with junrar. No password is ever supplied. */
internal object CbrConvert {
    /** Image names in reading order. The archive bytes stay put until one page is shown. */
    fun pageNames(file: File): List<String> {
        val archive = Archive(file)
        try {
            return archive.fileHeaders
                .filter { header -> !header.isDirectory }
                .map { it.fileName.replace('\\', '/') }
                .filter { isImageName(it) }
                .sortedWith { left, right -> naturalCompare(left, right) }
        } finally {
            archive.close()
        }
    }

    /** Writes one page image. Returns false when [index] is past the end. */
    fun copyPage(file: File, index: Int, dest: File): Boolean {
        val archive = Archive(file)
        try {
            val headers = archive.fileHeaders
                .filter { header -> !header.isDirectory && isImageName(header.fileName) }
                .sortedWith { left, right -> naturalCompare(left.fileName, right.fileName) }
            val header = headers.getOrNull(index) ?: return false
            dest.parentFile?.mkdirs()
            FileOutputStream(dest).use { archive.extractFile(header, it) }
            return dest.isFile && dest.length() > 0L
        } finally {
            archive.close()
        }
    }

    private fun isImageName(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in setOf("jpg", "jpeg", "png", "gif", "webp")
    }

    /** Writes page images to [dest]. Callers show one file at a time. */
    fun extract(file: File, dest: File): List<File> {
        dest.mkdirs()
        Junrar.extract(file, dest)
        return imageFiles(dest)
    }

    private fun imageFiles(dest: File): List<File> {
        val root = dest.canonicalFile
        return dest.walkTopDown()
            .filter { it.isFile }
            .mapNotNull { image ->
                val canonical = image.canonicalFile
                val inside = canonical == root || canonical.path.startsWith(root.path + File.separator)
                if (!inside) return@mapNotNull null
                val ext = image.extension.lowercase()
                if (ext !in setOf("jpg", "jpeg", "png", "gif", "webp")) null else image
            }
            .sortedWith { a, b -> naturalCompare(a.invariantSeparatorsPath, b.invariantSeparatorsPath) }
            .toList()
    }

    fun convert(file: File, displayName: String? = null): ImportResult {
        val head = file.inputStream().use { input ->
            val buffer = ByteArray(1024 * 1024)
            val read = input.read(buffer)
            if (read <= 0) ByteArray(0) else buffer.copyOf(read)
        }
        if (RarProbe.scan(head) == RarProbe.Status.PASSWORD) {
            return ImportResult.Rejected(Messages.rarPassword, drm = true)
        }
        return try {
            val names = pageNames(file)
            if (names.isEmpty()) {
                ImportResult.Rejected("That CBR archive has no page images.", drm = false)
            } else {
                ImportResult.Ok(
                    ImportedDocument(
                        format = BookFormat.CBR,
                        title = bookTitle(displayName, file),
                        authors = emptyList(),
                        fixedLayout = true,
                        mode = ReadMode.PAGES,
                        speakableText = "",
                        epubBytes = null,
                        pageCount = names.size,
                    ),
                )
            }
        } catch (error: Exception) {
            val message = error.message?.lowercase().orEmpty()
            if ("password" in message || "encrypt" in message) {
                ImportResult.Rejected(Messages.rarPassword, drm = true)
            } else {
                ImportResult.Rejected(error.message ?: "Could not read that CBR archive.", drm = false)
            }
        }
    }
}

internal fun pageImagesDocument(
    format: BookFormat,
    title: String,
    speakable: String,
    images: List<Pair<ByteArray, String>>,
    needsImageOcr: Boolean = false,
): ImportedDocument {
    val chapters = images.mapIndexed { index, (bytes, ext) ->
        val suffix = ext.lowercase().ifBlank { "png" }
        val href = "images/page-${index + 1}.$suffix"
        val pageTitle = "Page ${index + 1}"
        val html = """<h1>${xmlEscape(pageTitle)}</h1><p><img src="$href" alt="${xmlEscape(pageTitle)}"/></p>"""
        EpubChapter(
            pageTitle,
            xhtmlDocument(pageTitle, html),
            "",
            listOf(EpubBinary(href, mediaTypeFor(suffix), bytes)),
        )
    }
    return document(
        format,
        title,
        emptyList(),
        speakable,
        chapters,
        fixedLayout = true,
        mode = ReadMode.PAGES,
        needsImageOcr = needsImageOcr,
    )
}

private fun mediaTypeFor(ext: String) = when (ext) {
    "jpg", "jpeg" -> "image/jpeg"
    "gif" -> "image/gif"
    "webp" -> "image/webp"
    else -> "image/png"
}
