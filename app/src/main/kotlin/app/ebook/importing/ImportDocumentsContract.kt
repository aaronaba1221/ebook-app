// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.importing

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContract
import app.ebook.core.formats.ImportPickerSpec

/**
 * Storage Access Framework picker.
 *
 * [allowMultiple] false is ACTION_OPEN_DOCUMENT (one document). True adds
 * EXTRA_ALLOW_MULTIPLE, which is OpenMultipleDocuments; a single selection is still one URI.
 * The type is star-slash-star and the MIME list also contains star-slash-star and
 * application/octet-stream so a provider that labels .mobi, .azw3, .fb2, .cbr, or .djvu as
 * octet-stream does not open an empty picker. No storage permission is requested.
 */
class ImportDocumentsContract : ActivityResultContract<Boolean, List<Uri>>() {
    override fun createIntent(context: Context, input: Boolean): Intent {
        val fields = ImportPickerSpec.fields(input)
        return Intent(fields.action).apply {
            fields.categories.forEach { addCategory(it) }
            type = fields.type
            putExtra(Intent.EXTRA_MIME_TYPES, fields.mimeTypes.toTypedArray())
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, fields.allowMultiple)
            putExtra(fields.extensionExtraKey, fields.extensions.toTypedArray())
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
    }

    override fun parseResult(resultCode: Int, intent: Intent?): List<Uri> {
        if (resultCode != Activity.RESULT_OK || intent == null) return emptyList()
        val clip = intent.clipData
        if (clip != null && clip.itemCount > 0) {
            return List(clip.itemCount) { index -> clip.getItemAt(index).uri }
        }
        return listOfNotNull(intent.data)
    }
}
