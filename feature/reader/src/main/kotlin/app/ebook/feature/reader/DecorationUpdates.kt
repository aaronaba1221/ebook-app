// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.reader

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.isActive
import org.readium.r2.navigator.Decoration
import kotlin.coroutines.coroutineContext

/**
 * Readium 3.4.0 `DecorableNavigator.changesByHref` indexes the *new* decoration list from
 * `DiffUtil`'s `onChanged` (`DecorableNavigator.kt:220`). `BatchingListUpdateCallback` can flush
 * that callback with a range wider than the new list, so a highlight that shrinks to one span
 * throws `IndexOutOfBoundsException: Index: 1, Size: 1` on `Collections.SingletonList.get`.
 * Clearing first makes the update a removal of the old list, then an insertion of the new one.
 */
internal object DecorationUpdates {
    enum class Step { CLEAR, APPLY }

    fun steps(previousCount: Int, nextCount: Int): List<Step> =
        if (previousCount > nextCount && nextCount > 0) {
            listOf(Step.CLEAR, Step.APPLY)
        } else {
            listOf(Step.APPLY)
        }
}

/**
 * Applies one decoration group. A cancelled caller stops between steps, so a stale list is not
 * submitted after the effect has been replaced.
 */
internal class DecorationApplicator {
    private val applied = HashMap<String, Int>()

    suspend fun apply(
        group: String,
        next: List<Decoration>,
        submit: suspend (List<Decoration>) -> Unit,
    ) {
        val previous = applied[group] ?: 0
        for (step in DecorationUpdates.steps(previous, next.size)) {
            if (!coroutineContext.isActive) return
            val list = if (step == DecorationUpdates.Step.CLEAR) emptyList() else next
            try {
                submit(list)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IndexOutOfBoundsException) {
                if (!coroutineContext.isActive) {
                    applied[group] = 0
                    return
                }
                submit(emptyList())
                if (list.isNotEmpty() && coroutineContext.isActive) submit(next)
                applied[group] = if (list.isEmpty() || !coroutineContext.isActive) 0 else next.size
                return
            }
            applied[group] = list.size
        }
    }
}
