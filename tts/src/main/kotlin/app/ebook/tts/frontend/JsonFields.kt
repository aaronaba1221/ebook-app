// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.tts.frontend

/** Tiny field extractors for our pinned, hand-written JSON files. Not a general parser. */
internal object JsonFields {
    fun string(json: String, key: String): String? {
        val m = Regex("\"" + Regex.escape(key) + "\"\\s*:\\s*\"([^\"]*)\"").find(json)
        return m?.groupValues?.get(1)
    }

    fun boolean(json: String, key: String): Boolean? {
        val m = Regex("\"" + Regex.escape(key) + "\"\\s*:\\s*(true|false)").find(json)
        return m?.groupValues?.get(1)?.toBooleanStrict()
    }

    fun int(json: String, key: String): Int? {
        val m = Regex("\"" + Regex.escape(key) + "\"\\s*:\\s*(-?\\d+)").find(json)
        return m?.groupValues?.get(1)?.toInt()
    }

    fun double(json: String, key: String): Double? {
        val m = Regex("\"" + Regex.escape(key) + "\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?)").find(json)
        return m?.groupValues?.get(1)?.toDouble()
    }

    fun requireString(json: String, key: String): String =
        string(json, key) ?: error("manifest is missing string field $key")
}
