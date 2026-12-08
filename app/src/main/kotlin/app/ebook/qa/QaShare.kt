// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.qa

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File

/** Hands the session files to another app, or copies them into Downloads. Nothing is uploaded. */
object QaShare {
    fun share(context: Context, files: List<File>) {
        val existing = files.filter { it.isFile }
        if (existing.isEmpty()) return
        val uris = ArrayList<android.net.Uri>(existing.size)
        val authority = context.packageName + ".qa"
        for (file in existing) {
            uris += FileProvider.getUriForFile(context, authority, file)
        }
        val clip = ClipData.newUri(context.contentResolver, "QA session", uris.first())
        for (uri in uris.drop(1)) clip.addItem(ClipData.Item(uri))
        val send = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "text/plain"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = clip
        }
        val chooser = Intent.createChooser(send, "QA session").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { context.startActivity(chooser) }
    }

    /** Copies each file into the public Downloads collection. Returns false if a copy did not start. */
    fun saveToDownloads(context: Context, files: List<File>): Boolean {
        val existing = files.filter { it.isFile }
        if (existing.isEmpty()) return false
        return existing.all { saveOne(context, it) }
    }

    private fun saveOne(context: Context, file: File): Boolean {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
            put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        val collection = if (Build.VERSION.SDK_INT >= 29) {
            MediaStore.Downloads.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Files.getContentUri("external")
        }
        val uri = runCatching { resolver.insert(collection, values) }.getOrNull() ?: return false
        val wrote = runCatching {
            resolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { input -> input.copyTo(out) }
            } != null
        }.getOrDefault(false)
        if (Build.VERSION.SDK_INT >= 29) {
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            runCatching { resolver.update(uri, done, null, null) }
        }
        if (!wrote) runCatching { resolver.delete(uri, null, null) }
        return wrote
    }
}
