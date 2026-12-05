// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.ebook.testlog.TestLog
import app.ebook.testlog.TestReportHeader
import app.ebook.testlog.TestVerdict
import java.io.File

/** Settings > About > Test log, and the reader Report a problem screen. */
@Composable
fun TestLogScreen(header: TestReportHeader, onBack: () -> Unit) {
    val context = LocalContext.current
    var note by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    val events = TestLog.events().takeLast(80).asReversed()
    fun report() = TestLog.report(header, note)
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onBack) { Text("Back") }
        Text("Test log", style = MaterialTheme.typography.headlineSmall)
        Text("On this device only. No upload.", style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(
            value = note,
            onValueChange = { note = it.take(200) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("What went wrong?") },
            singleLine = true,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = {
                val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return@TextButton
                clipboard.setPrimaryClip(ClipData.newPlainText("Test log", report()))
                status = "Copied"
            }) { Text("Copy") }
            TextButton(onClick = {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "Ebook test log")
                    putExtra(Intent.EXTRA_TEXT, report())
                }
                runCatching { context.startActivity(Intent.createChooser(send, "Test log")) }
            }) { Text("Share") }
            TextButton(onClick = {
                status = saveReport(context, report())
            }) { Text("Save") }
            TextButton(onClick = { confirmClear = true }) { Text("Clear") }
        }
        if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodyMedium)
        if (confirmClear) {
            AlertDialog(
                onDismissRequest = { confirmClear = false },
                title = { Text("Clear the test log?") },
                text = { Text("This deletes the saved events on this device.") },
                confirmButton = {
                    TextButton(onClick = {
                        confirmClear = false
                        TestLog.clear()
                        status = "Cleared"
                    }) { Text("Clear") }
                },
                dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
            )
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (events.isEmpty()) Text("No events yet.")
            for (event in events) {
                val color = if (event.verdict == TestVerdict.MISMATCH || event.verdict == TestVerdict.ERROR) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
                Text(
                    "#${event.seq} ${event.action} ${event.detail} expected=${event.expected} actual=${event.actual} ${event.verdict}",
                    color = color,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            for (crash in TestLog.crashes()) {
                Text("CRASH ${crash.thread}\n${crash.trace.take(1500)}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private fun saveReport(context: android.content.Context, report: String): String {
    val name = "ebook-test-log.txt"
    if (Build.VERSION.SDK_INT >= 29) {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: return "Could not save"
        context.contentResolver.openOutputStream(uri)?.use { it.write(report.toByteArray()) }
        values.clear()
        values.put(MediaStore.Downloads.IS_PENDING, 0)
        context.contentResolver.update(uri, values, null, null)
        return "Saved to Downloads"
    }
    val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return "Could not save"
    File(dir, name).writeText(report)
    return "Saved in app downloads"
}
