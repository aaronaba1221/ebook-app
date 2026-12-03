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
 * Narration text from the publication content iterator. Offsets are indexes into the
 * concatenation of the segment texts the iterator returned, which are the display strings.
 */
object ReadiumNarration {
    /** Narration stays a window of text. The navigator still pages the rest of the book. */
    const val MAX_CHARS = 400_000
    suspend fun spans(publication: Publication): List<ReadiumSpan> {
        val content = publication.content() ?: return emptyList()
        val pieces = ArrayList<String>()
        val locators = ArrayList<Locator>()
        val iterator = content.iterator()
        var chars = 0
        while (iterator.hasNext()) {
            if (chars >= MAX_CHARS) break
            val element = iterator.next()
            if (element !is Content.TextElement) continue
            for (segment in element.segments) {
                if (segment.text.isEmpty()) continue
                if (chars >= MAX_CHARS) break
                pieces += segment.text
                locators += segment.locator
                chars += segment.text.length
            }
        }
        val assembled = DisplayText.assemble(pieces)
        return assembled.ranges.mapIndexed { index, range ->
            ReadiumSpan(pieces[index], range, locators[index])
        }
    }

    fun text(spans: List<ReadiumSpan>): String = DisplayText.assemble(spans.map { it.text }).text
}

internal fun Locator.toOurs(): app.ebook.core.model.Locator? =
    app.ebook.core.model.Locator.parse(toJSON().toString())

internal fun app.ebook.core.model.Locator.toReadium(): Locator? =
    Locator.fromJSON(org.json.JSONObject(json()))
