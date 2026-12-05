// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.core.formats.cache

/**
 * Least-recently-used map capped by the total size of its values, not by entry count.
 * Access order matches [LinkedHashMap]. Evicted values are handed to [onEvict] so the
 * caller can recycle them. A pinned key is the page on screen and is not evicted.
 */
class ByteBudgetLru<T>(
    maxBytes: Long,
    private val sizeOf: (T) -> Long,
    private val onEvict: (String, T) -> Unit = { _, _ -> },
) {
    private val lock = Any()
    private val map = LinkedHashMap<String, T>(16, 0.75f, true)
    private val pins = HashSet<String>()

    var maxBytes: Long = maxBytes.coerceAtLeast(1L)
        set(value) {
            synchronized(lock) {
                field = value.coerceAtLeast(1L)
                evict()
            }
        }

    var bytes: Long = 0L
        private set

    fun get(key: String): T? = synchronized(lock) { map[key] }

    fun put(key: String, value: T) = synchronized(lock) {
        removeLocked(key)
        map[key] = value
        bytes += sizeOf(value).coerceAtLeast(0L)
        evict()
    }

    fun pin(key: String) = synchronized(lock) {
        if (map.containsKey(key)) pins += key
    }

    fun unpin(key: String) = synchronized(lock) {
        pins.remove(key)
        evict()
    }

    fun clear() = synchronized(lock) {
        val doomed = map.toList()
        map.clear()
        pins.clear()
        bytes = 0L
        doomed.forEach { (key, value) -> onEvict(key, value) }
    }

    private fun removeLocked(key: String) {
        val old = map.remove(key) ?: return
        pins.remove(key)
        bytes = (bytes - sizeOf(old).coerceAtLeast(0L)).coerceAtLeast(0L)
        onEvict(key, old)
    }

    private fun evict() {
        val order = map.keys.toList()
        for (key in order) {
            if (bytes <= maxBytes) return
            if (key in pins) continue
            removeLocked(key)
        }
    }
}
