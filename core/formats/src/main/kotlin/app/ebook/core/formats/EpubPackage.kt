// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

internal data class EpubChapter(
    val title: String,
    val xhtml: String,
    val text: String,
    val images: List<EpubBinary> = emptyList(),
)

internal data class EpubBinary(val href: String, val mediaType: String, val bytes: ByteArray)

internal data class EpubSpec(
    val title: String,
    val authors: List<String>,
    val chapters: List<EpubChapter>,
    val fixedLayout: Boolean = false,
    val language: String = "en",
)

internal data class RewrittenSpine(
    val title: String,
    val authors: List<String>,
    val fixedLayout: Boolean,
    val firstText: String,
    val epub: File,
)

internal data class ParsedEpub(
    val title: String,
    val authors: List<String>,
    val fixedLayout: Boolean,
    val chapters: List<ParsedChapter>,
    val protectedScheme: String?,
)

internal data class ParsedChapter(val title: String, val href: String, val xhtml: String, val text: String)

internal object EpubPackage {
    fun write(spec: EpubSpec): ByteArray {
        val chapters = spec.chapters.ifEmpty {
            listOf(EpubChapter(spec.title, xhtmlDocument(spec.title, "<p></p>"), ""))
        }
        val entries = linkedMapOf<String, ByteArray>()
        entries["mimetype"] = "application/epub+zip".toByteArray(Charsets.US_ASCII)
        entries["META-INF/container.xml"] = CONTAINER.toByteArray(Charsets.UTF_8)
        chapters.forEachIndexed { index, chapter ->
            entries["OEBPS/chap-${index + 1}.xhtml"] = chapter.xhtml.toByteArray(Charsets.UTF_8)
            for (image in chapter.images) {
                entries["OEBPS/${image.href}"] = image.bytes
            }
        }
        entries["OEBPS/nav.xhtml"] = nav(spec.title, chapters).toByteArray(Charsets.UTF_8)
        entries["OEBPS/content.opf"] = opf(spec, chapters).toByteArray(Charsets.UTF_8)
        return zip(entries)
    }

    fun protection(zip: ZipFile): String? {
        val entry = zip.getEntry("META-INF/encryption.xml") ?: return null
        val xml = zip.getInputStream(entry).use { it.readBytes() }.toString(Charsets.UTF_8)
        return encryptionScheme(xml)
    }

    /**
     * Adobe ADEPT and Readium LCP are reported and left untouched.
     * IDPF font obfuscation alone is not book DRM.
     */
    fun encryptionScheme(xml: String): String? {
        val lower = xml.lowercase()
        if ("encrypteddata" !in lower) return null
        val refs = Regex("cipherreference\\s+uri\\s*=\\s*\"([^\"]+)\"", RegexOption.IGNORE_CASE)
            .findAll(xml)
            .map { it.groupValues[1].substringBefore('?').substringBefore('#') }
            .toList()
        // Font-only obfuscation, including Adobe pdf/enc#RC and IDPF embedding, is not book DRM.
        if (refs.isNotEmpty() && refs.all { isFontUri(it) }) return null
        if ("http://ns.adobe.com/adept" in lower || "www.adobe.com/adept" in lower) return "Adobe ADEPT"
        if ("http://readium.org/2014/01/lcp" in lower || "http://readium.org/lcp" in lower) return "Readium LCP"
        return "EPUB encryption"
    }

    private fun isFontUri(uri: String): Boolean {
        val path = uri.lowercase()
        return path.endsWith(".otf") || path.endsWith(".ttf") || path.endsWith(".woff") || path.endsWith(".woff2")
    }

    fun read(file: File): ParsedEpub {
        ZipFile(file).use { zip ->
            val scheme = protection(zip)
            if (scheme != null) {
                return ParsedEpub("", emptyList(), false, emptyList(), scheme)
            }
            val container = zip.entryText("META-INF/container.xml")
                ?: return ParsedEpub(file.nameWithoutExtension, emptyList(), false, emptyList(), null)
            val root = Regex("full-path\\s*=\\s*\"([^\"]+)\"").find(container)?.groupValues?.get(1)
                ?: return ParsedEpub(file.nameWithoutExtension, emptyList(), false, emptyList(), null)
            val opf = zip.entryText(root) ?: return ParsedEpub(file.nameWithoutExtension, emptyList(), false, emptyList(), null)
            val opfDir = root.substringBeforeLast('/', "")
            val doc = parseXml(opf.toByteArray(Charsets.UTF_8))
            val pkg = doc.documentElement
            val metadata = pkg.children("metadata").firstOrNull()
            val title = metadata?.descendants("title")?.firstOrNull()?.textDeep()?.trim().orEmpty()
                .ifEmpty { file.nameWithoutExtension }
            val authors = metadata?.descendants("creator")?.map { it.textDeep().trim() }?.filter { it.isNotEmpty() }
                ?: emptyList()
            val metas = metadata?.descendants("meta").orEmpty()
            val fixed = metas.any { meta ->
                val property = meta.attr("property").orEmpty()
                val name = meta.attr("name").orEmpty()
                val content = (meta.attr("content") ?: meta.textDeep()).trim()
                (property == "rendition:layout" || name == "rendition:layout") && content == "pre-paginated"
            }
            val manifest = pkg.children("manifest").firstOrNull()?.children("item").orEmpty()
            val hrefById = manifest.associate { item ->
                item.attr("id").orEmpty() to item.attr("href").orEmpty()
            }
            val spine = pkg.children("spine").firstOrNull()?.children("itemref").orEmpty()
            val chapters = spine.mapIndexed { index, ref ->
                val id = ref.attr("idref").orEmpty()
                val href = hrefById[id].orEmpty()
                val path = if (opfDir.isEmpty()) href else "$opfDir/$href"
                val xhtml = zip.entryText(path).orEmpty()
                val text = htmlToText(xhtml)
                val label = heading(xhtml).ifEmpty { "Chapter ${index + 1}" }
                ParsedChapter(label, path, xhtml, text)
            }
            return ParsedEpub(title, authors, fixed, chapters, null)
        }
    }

    /**
     * A spine item larger than two section caps is streamed into bounded section files and
     * written as a new EPUB. The original item is never one string. Fixed-layout books and
     * protected files are left for [read].
     */
    fun rewriteOversized(source: File): RewrittenSpine? {
        val dir = java.nio.file.Files.createTempDirectory("ebook-spine").toFile()
        ZipFile(source).use { zip ->
            if (protection(zip) != null) {
                dir.deleteRecursively()
                return null
            }
            val container = zip.entryText("META-INF/container.xml") ?: return cleanup(dir)
            val root = Regex("full-path\\s*=\\s*\"([^\"]+)\"").find(container)?.groupValues?.get(1) ?: return cleanup(dir)
            val opf = zip.entryText(root) ?: return cleanup(dir)
            val opfDir = root.substringBeforeLast('/', "")
            val doc = parseXml(opf.toByteArray(Charsets.UTF_8))
            val pkg = doc.documentElement
            val metadata = pkg.children("metadata").firstOrNull()
            val title = metadata?.descendants("title")?.firstOrNull()?.textDeep()?.trim().orEmpty()
                .ifEmpty { source.nameWithoutExtension }
            val authors = metadata?.descendants("creator")?.map { it.textDeep().trim() }?.filter { it.isNotEmpty() }
                ?: emptyList()
            val fixed = metadata?.descendants("meta").orEmpty().any { meta ->
                val property = meta.attr("property").orEmpty()
                val name = meta.attr("name").orEmpty()
                val content = (meta.attr("content") ?: meta.textDeep()).trim()
                (property == "rendition:layout" || name == "rendition:layout") && content == "pre-paginated"
            }
            if (fixed) return cleanup(dir)
            val manifest = pkg.children("manifest").firstOrNull()?.children("item").orEmpty()
            val hrefById = manifest.associate { item -> item.attr("id").orEmpty() to item.attr("href").orEmpty() }
            val spine = pkg.children("spine").firstOrNull()?.children("itemref").orEmpty()
            val paths = spine.map { ref ->
                val href = hrefById[ref.attr("idref").orEmpty()].orEmpty()
                if (opfDir.isEmpty()) href else "$opfDir/$href"
            }
            val cap = ChapterSplit.MAX_CHARS.toLong() * 2L
            val oversized = paths.any { path ->
                val entry = zip.findEntry(path)
                entry == null || entry.size < 0L || entry.size > cap
            }
            if (!oversized) return cleanup(dir)
            var count = 0
            var first = ""
            fun writeSection(label: String, text: String) {
                val body = text.trim()
                if (body.isEmpty()) return
                count++
                if (first.isEmpty()) first = body.take(ChapterSplit.MAX_CHARS)
                File(dir, "section-%04d.txt".format(count)).writeText(
                    label.ifBlank { "Chapter $count" } + "\n" + body,
                )
            }
            paths.forEachIndexed { index, path ->
                val entry = zip.findEntry(path) ?: return@forEachIndexed
                val label = "Chapter ${index + 1}"
                if (entry.size in 0..cap) {
                    val xhtml = zip.getInputStream(entry).use { it.readBytes().toString(Charsets.UTF_8) }
                    val heading = heading(xhtml).ifEmpty { label }
                    for (chapter in chaptersFromHtml(heading, xhtml)) writeSection(chapter.title, chapter.text)
                } else {
                    zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { reader ->
                        ChapterSplit.streamHtml(reader, label) { slice ->
                            writeSection(slice.title, htmlToText(slice.html))
                        }
                    }
                }
            }
            if (count == 0) return cleanup(dir)
            val epub = File(dir, "book.epub")
            writeSectionDir(epub, title, authors, dir, count)
            for (index in 1..count) File(dir, "section-%04d.txt".format(index)).delete()
            return RewrittenSpine(title, authors, false, first, epub)
        }
    }

    private fun cleanup(dir: File): RewrittenSpine? {
        dir.deleteRecursively()
        return null
    }

    private fun ZipFile.findEntry(name: String): java.util.zip.ZipEntry? =
        getEntry(name) ?: entries().asSequence().firstOrNull {
            it.name.equals(name, ignoreCase = true) || it.name.endsWith("/$name")
        }

    private fun heading(xhtml: String): String =
        Regex("(?is)<h[1-2][^>]*>(.*?)</h[1-2]>").find(xhtml)?.let { htmlToText(it.groupValues[1]) }.orEmpty()

    private fun ZipFile.entryText(name: String): String? {
        val entry = getEntry(name) ?: entries().asSequence().firstOrNull {
            it.name.equals(name, ignoreCase = true) || it.name.endsWith("/$name")
        }
        return entry?.let { getInputStream(it).use { stream -> stream.readBytes().toString(Charsets.UTF_8) } }
    }

    private fun nav(title: String, chapters: List<EpubChapter>): String {
        val items = chapters.mapIndexed { index, chapter ->
            "<li><a href=\"chap-${index + 1}.xhtml\">${xmlEscape(chapter.title)}</a></li>"
        }.joinToString("\n")
        return xhtmlDocument(title, "<nav epub:type=\"toc\" xmlns:epub=\"http://www.idpf.org/2007/ops\"><ol>\n$items\n</ol></nav>")
    }

    private fun opf(spec: EpubSpec, chapters: List<EpubChapter>): String {
        val manifest = buildString {
            chapters.forEachIndexed { index, chapter ->
                append("""<item id="chap-${index + 1}" href="chap-${index + 1}.xhtml" media-type="application/xhtml+xml"/>""")
                append('\n')
                for (image in chapter.images) {
                    val id = image.href.replace(Regex("[^A-Za-z0-9]+"), "-")
                    append("""<item id="bin-$id" href="${xmlEscape(image.href)}" media-type="${xmlEscape(image.mediaType)}"/>""")
                    append('\n')
                }
            }
            append("""<item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>""")
        }
        val spine = chapters.indices.joinToString("") { """<itemref idref="chap-${it + 1}"/>""" }
        val creators = spec.authors.joinToString("") { "<dc:creator>${xmlEscape(it)}</dc:creator>" }
        val layout = if (spec.fixedLayout) """<meta property="rendition:layout">pre-paginated</meta>""" else ""
        return """
            <?xml version="1.0" encoding="utf-8"?>
            <package xmlns="http://www.idpf.org/2007/opf" unique-identifier="bookid" version="3.0">
              <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                <dc:identifier id="bookid">urn:uuid:${java.util.UUID.randomUUID()}</dc:identifier>
                <dc:title>${xmlEscape(spec.title)}</dc:title>
                $creators
                <dc:language>${xmlEscape(spec.language)}</dc:language>
                $layout
              </metadata>
              <manifest>
                $manifest
              </manifest>
              <spine>
                $spine
              </spine>
            </package>
        """.alignXml()
    }

    private fun zip(entries: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.setLevel(Deflater.DEFAULT_COMPRESSION)
            entries.entries.forEachIndexed { index, (name, bytes) ->
                val entry = ZipEntry(name)
                entry.time = 0L
                if (index == 0 && name == "mimetype") {
                    entry.method = ZipEntry.STORED
                    entry.size = bytes.size.toLong()
                    entry.compressedSize = bytes.size.toLong()
                    val crc = CRC32()
                    crc.update(bytes)
                    entry.crc = crc.value
                }
                zip.putNextEntry(entry)
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    /** One section file at a time. The whole book is not assembled as a single string or byte array. */
    fun writeSectionDir(dest: File, title: String, authors: List<String>, dir: File, count: Int) {
        val stubs = (1..count).map { index ->
            val file = File(dir, "section-%04d.txt".format(index))
            val heading = file.bufferedReader().use { it.readLine() }.orEmpty().ifBlank { "$title $index" }
            EpubChapter(heading, "", "")
        }
        val spec = EpubSpec(title, authors, stubs)
        dest.parentFile?.mkdirs()
        ZipOutputStream(java.io.BufferedOutputStream(java.io.FileOutputStream(dest))).use { zip ->
            putStored(zip, "mimetype", "application/epub+zip".toByteArray(Charsets.US_ASCII))
            putBytes(zip, "META-INF/container.xml", CONTAINER.toByteArray(Charsets.UTF_8))
            for (index in stubs.indices) {
                val file = File(dir, "section-%04d.txt".format(index + 1))
                val raw = if (file.isFile) file.readText() else ""
                val body = raw.substringAfter('\n', "")
                val xhtml = xhtmlDocument(stubs[index].title, paragraphsToHtml(body))
                putBytes(zip, "OEBPS/chap-${index + 1}.xhtml", xhtml.toByteArray(Charsets.UTF_8))
            }
            putBytes(zip, "OEBPS/nav.xhtml", nav(title, stubs).toByteArray(Charsets.UTF_8))
            putBytes(zip, "OEBPS/content.opf", opf(spec, stubs).toByteArray(Charsets.UTF_8))
        }
    }

    private fun putBytes(zip: ZipOutputStream, name: String, bytes: ByteArray) {
        val entry = ZipEntry(name)
        entry.time = 0L
        zip.putNextEntry(entry)
        zip.write(bytes)
        zip.closeEntry()
    }

    private fun putStored(zip: ZipOutputStream, name: String, bytes: ByteArray) {
        val entry = ZipEntry(name)
        entry.time = 0L
        entry.method = ZipEntry.STORED
        entry.size = bytes.size.toLong()
        entry.compressedSize = bytes.size.toLong()
        val crc = CRC32()
        crc.update(bytes)
        entry.crc = crc.value
        zip.putNextEntry(entry)
        zip.write(bytes)
        zip.closeEntry()
    }

    private val CONTAINER = """
        <?xml version="1.0" encoding="utf-8"?>
        <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
          <rootfiles>
            <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
          </rootfiles>
        </container>
    """.alignXml()
}

internal fun unzipSafely(zipFile: File, dest: File) {
    ZipSafety.check(zipFile)
    dest.mkdirs()
    val root = dest.canonicalFile
    var total = 0L
    ZipFile(zipFile).use { zip ->
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val entry = entries.nextElement()
            val cleaned = entry.name.replace('\\', '/').trimStart('/')
            if (cleaned.isEmpty()) continue
            if (ZipSafety.isSlip(entry.name)) throw ZipRejected("That archive contains an unsafe path.")
            val target = File(dest, cleaned)
            val canonical = target.canonicalFile
            if (canonical != root && !canonical.path.startsWith(root.path + File.separator)) {
                throw ZipRejected("That archive contains an unsafe path.")
            }
            if (entry.isDirectory) {
                canonical.mkdirs()
            } else {
                canonical.parentFile?.mkdirs()
                canonical.outputStream().use { output ->
                    zip.getInputStream(entry).use { input ->
                        total += ZipSafety.copyCapped(input, output, ZipSafety.MAX_ENTRY_BYTES)
                    }
                }
                if (total > ZipSafety.MAX_TOTAL_BYTES) throw ZipRejected("That archive expands too far.")
            }
        }
    }
}
