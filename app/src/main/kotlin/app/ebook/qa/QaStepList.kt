// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.qa

data class QaStep(val id: String, val description: String)

enum class QaStepAction { NONE, START, FINALIZE_CRASH, END_AND_SHARE }

/**
 * One step per line: an ID token, a space, then a description.
 * T00 starts a session, T98 finalizes a crash, T99 ends and shares.
 */
object QaStepList {
    const val START = "T00"
    const val FINALIZE_CRASH = "T98"
    const val END_AND_SHARE = "T99"

    fun parse(text: String): List<QaStep> = text.lineSequence().mapNotNull { line ->
        val trimmed = line.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("#")) return@mapNotNull null
        val split = trimmed.indexOf(' ')
        if (split <= 0) QaStep(trimmed.take(40), "")
        else QaStep(trimmed.substring(0, split).take(40), trimmed.substring(split + 1).trim().take(200))
    }.toList()

    fun action(id: String): QaStepAction = when (id.trim()) {
        START -> QaStepAction.START
        FINALIZE_CRASH -> QaStepAction.FINALIZE_CRASH
        END_AND_SHARE -> QaStepAction.END_AND_SHARE
        else -> QaStepAction.NONE
    }

    /** Index of the next step whose id is not in [marked], searching from [from] and then wrapping. */
    fun nextUnmarked(steps: List<QaStep>, marked: Set<String>, from: Int): Int {
        if (steps.isEmpty()) return 0
        val start = from.coerceIn(0, steps.lastIndex)
        for (index in start..steps.lastIndex) {
            if (steps[index].id !in marked) return index
        }
        for (index in 0 until start) {
            if (steps[index].id !in marked) return index
        }
        return start
    }
}
