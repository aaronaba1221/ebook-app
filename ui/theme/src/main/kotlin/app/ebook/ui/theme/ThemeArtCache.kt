// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.Drawable
import android.os.Build
import java.nio.ByteBuffer
import java.util.LinkedHashMap

/**
 * Process-wide theme art. Bitmap decodes are safe off the main thread.
 * Animated WebP bytes are read off the main thread; the drawable is decoded once and reused.
 */
object ThemeArtCache {
    private const val MAX_ENTRIES = 8
    private val bitmaps = lru<Bitmap>()
    private val loopBytes = lru<ByteArray>()
    private val loops = lru<Drawable>()

    private fun <T> lru(): LinkedHashMap<String, T> = object : LinkedHashMap<String, T>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, T>?) = size > MAX_ENTRIES
    }

    fun clear() {
        synchronized(bitmaps) {
            bitmaps.values.forEach { runCatching { if (!it.isRecycled) it.recycle() } }
            bitmaps.clear()
        }
        synchronized(loopBytes) { loopBytes.clear() }
        synchronized(loops) { loops.clear() }
    }

    fun bitmap(context: Context, slug: String, file: String): Bitmap? {
        val key = "$slug/$file"
        synchronized(bitmaps) { bitmaps[key] }?.let { return it }
        val decoded = runCatching {
            context.assets.open(ArtThemes.assetPath(slug, file)).use { input ->
                val bytes = input.readBytes()
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) sample *= 2
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sample.coerceAtLeast(1)
                    inPreferredConfig = Bitmap.Config.HARDWARE
                }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                    ?: BitmapFactory.decodeByteArray(
                        bytes,
                        0,
                        bytes.size,
                        BitmapFactory.Options().apply {
                            inSampleSize = sample.coerceAtLeast(1)
                            inPreferredConfig = Bitmap.Config.RGB_565
                        },
                    )
            }
        }.getOrNull() ?: return null
        synchronized(bitmaps) {
            bitmaps[key]?.let { return it }
            bitmaps[key] = decoded
            return decoded
        }
    }

    fun loopDrawable(context: Context, assetPath: String): Drawable? {
        // ImageDecoder is API 28. The loop is not shown below that.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        synchronized(loops) { loops[assetPath] }?.let { return it }
        val bytes = synchronized(loopBytes) { loopBytes[assetPath] } ?: runCatching {
            context.assets.open(assetPath).use { it.readBytes() }
        }.getOrNull()?.also { decoded ->
            synchronized(loopBytes) { loopBytes[assetPath] = decoded }
        } ?: return null
        synchronized(loops) {
            loops[assetPath]?.let { return it }
            val drawable = runCatching {
                ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(bytes)))
            }.getOrNull() ?: return null
            loops[assetPath] = drawable
            return drawable
        }
    }
}
