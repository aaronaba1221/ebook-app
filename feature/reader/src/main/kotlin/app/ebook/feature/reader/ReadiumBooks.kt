// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import android.content.Context
import java.io.File
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.content.Content
import org.readium.r2.shared.publication.services.content.content
import org.readium.r2.shared.publication.services.isRestricted
import org.readium.r2.shared.publication.services.protectionName
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.shared.util.toUrl
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser

/**
 * Opens one clear EPUB for the navigator spike.
 * No LCP service, no password, and no Pdfium factory are installed. A protected file is refused.
 */
object ReadiumBooks {
    sealed class Opened {
        class Ready(val publication: Publication, val http: DefaultHttpClient) : Opened()
        class Refused(val message: String, val restricted: Boolean) : Opened()
    }

    suspend fun open(context: Context, file: File): Opened {
        if (!file.isFile) return Opened.Refused("That EPUB is not in the library copy.", restricted = false)
        val http = DefaultHttpClient()
        val retriever = AssetRetriever(context.applicationContext.contentResolver, http)
        val opener = PublicationOpener(
            DefaultPublicationParser(
                context.applicationContext,
                httpClient = http,
                assetRetriever = retriever,
                pdfFactory = null,
            ),
        )
        val asset = retriever.retrieve(file.toUrl(isDirectory = false)).getOrElse { error ->
            return Opened.Refused(error.message, restricted = false)
        }
        val publication = opener.open(asset, credentials = null, allowUserInteraction = false).getOrElse { error ->
            return Opened.Refused(error.message, restricted = false)
        }
        if (publication.isRestricted) {
            val name = publication.protectionName ?: "DRM"
            publication.close()
            return Opened.Refused(
                "This EPUB is protected ($name). This app does not remove DRM.",
                restricted = true,
            )
        }
        return Opened.Ready(publication, http)
    }
}

/** One content-iterator segment. [range] addresses the concatenation of [text] values. */
data class ReadiumSpan(
    val text: String,
    val range: IntRange,
    val locator: Locator,
)

/**
 * Narration text from the publication content iterator, one spine item at a time.
 * The caller keeps only the current item and one look-ahead item.
 */
object ReadiumNarration {
    /**
     * The next speakable spine item after [href], read from the publication's
     * reading order. A forward-only content iterator that has already been
     * scanned to the end cannot do this, which is how an EPUB stopped at the
     * front matter while an FB2 with a short spine did not.
     */
    suspend fun nextSpeakable(publication: Publication, href: String, limit: Int = 8): NarrationChapter? {
        val order = publication.readingOrder
        if (order.isEmpty()) return null
        val nextHref = SpineOrder.next(order.map { it.href.toString() }, href) ?: return null
        val start = order.indexOfFirst { ResourceRef.same(it.href.toString(), nextHref) }
        if (start < 0) return null
        var index = start
        var left = limit
        while (index <= order.lastIndex && left-- > 0) {
            val chapter = chapterAt(publication, order[index].href.toString())
            if (chapter != null && chapter.text.any { it.isLetterOrDigit() }) return chapter
            index++
        }
        return null
    }

    private suspend fun chapterAt(publication: Publication, href: String): NarrationChapter? {
        val stream = SpineNarration(source(publication), lookAhead = 0)
        return stream.focus(href)
    }

    suspend fun source(publication: Publication): suspend () -> NarrationChapter? {
        val content = publication.content() ?: return { null }
        return ReadiumChapterSource(content.iterator())::nextChapter
    }

    private class ReadiumChapterSource(private val source: Content.Iterator) {
        private val buffer = NarrationBuffer()
        private val locators = ArrayList<Locator>()
        private var heldText: String? = null
        private var heldLocator: Locator? = null

        suspend fun nextChapter(): NarrationChapter? {
            val pendingText = heldText
            val pendingLocator = heldLocator
            heldText = null
            heldLocator = null
            if (pendingText != null && pendingLocator != null) {
                feed(pendingText, pendingLocator)?.let { return it }
            }
            while (source.hasNext()) {
                val element = source.next()
                if (element !is Content.TextElement) continue
                for (segment in element.segments) {
                    if (segment.text.isEmpty()) continue
                    feed(segment.text, segment.locator)?.let { return it }
                }
            }
            return seal()
        }

        private fun feed(text: String, locator: Locator): NarrationChapter? {
            val id = locator.href.toString().substringBefore('#')
            var rest = text
            while (rest.isNotEmpty()) {
                val room = buffer.roomFor(id)
                if (room == 0) {
                    heldText = rest
                    heldLocator = locator
                    return seal()
                }
                val count = minOf(rest.length, room)
                buffer.append(id, rest.substring(0, count))
                locators += locator
                rest = rest.substring(count)
            }
            return null
        }

        private fun seal(): NarrationChapter? {
            val closed = buffer.finish() ?: return null
            val used = locators.toList()
            locators.clear()
            return chapter(closed.first, closed.second, used)
        }
    }

    private fun chapter(href: String, pieces: List<String>, locators: List<Locator>): NarrationChapter {
        val assembled = DisplayText.assemble(pieces)
        val spans = assembled.ranges.mapIndexed { index, range ->
            val locator = locators.getOrNull(index) ?: locators.lastOrNull() ?: return NarrationChapter(href, assembled.text)
            ReadiumSpan(pieces[index], range, locator)
        }
        return NarrationChapter(href, assembled.text, spans)
    }

    fun text(spans: List<ReadiumSpan>): String = DisplayText.assemble(spans.map { it.text }).text
}

internal fun Locator.toOurs(): app.ebook.core.model.Locator? =
    app.ebook.core.model.Locator.parse(toJSON().toString())

internal fun app.ebook.core.model.Locator.toReadium(): Locator? =
    Locator.fromJSON(org.json.JSONObject(json()))
