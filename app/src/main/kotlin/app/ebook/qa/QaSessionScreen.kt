// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.qa

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** Settings > About > Test session. The log stays on this device until it is shared as text. */
@Composable
fun QaSessionScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val running by QaRuntime.running.collectAsState()
    var summary by remember { mutableStateOf(QaRuntime.latestSummary()) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull() ?: return@rememberLauncherForActivityResult
        QaRuntime.loadSteps(text)
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextButton(onClick = onBack) { Text("Back") }
        Text("Test session", style = MaterialTheme.typography.headlineSmall)
        Text(
            if (running) "A session is running. The chip on other screens marks steps." else "No session is running.",
            style = MaterialTheme.typography.bodyMedium,
        )
        TextButton(onClick = { picker.launch(arrayOf("text/plain", "text/*", "*/*")) }) {
            Text("Load step list…")
        }
        if (!running) {
            TextButton(onClick = {
                QaRuntime.start(context)
                summary = ""
            }) { Text("Start session") }
        } else {
            TextButton(onClick = {
                QaRuntime.end()
                summary = QaRuntime.latestSummary()
            }) { Text("End session") }
        }
        if (summary.isNotBlank()) {
            TextButton(onClick = {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, summary)
                }
                runCatching { context.startActivity(Intent.createChooser(send, "QA session")) }
            }) { Text("Share") }
            Text(summary, style = MaterialTheme.typography.bodySmall)
        }
    }
}
