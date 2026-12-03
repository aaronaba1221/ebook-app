// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.qa

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Small overlay so a tester can walk a step list or type an ID without leaving the screen. */
@Composable
fun QaMarkChip(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val steps by QaRuntime.steps.collectAsState()
    val cursor by QaRuntime.cursor.collectAsState()
    var typed by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var drag by remember { mutableStateOf(IntOffset.Zero) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull() ?: return@rememberLauncherForActivityResult
        QaRuntime.loadSteps(context, text)
    }
    val current = steps.getOrNull(cursor)
    Column(
        modifier
            .offset { drag }
            .widthIn(max = 300.dp)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.94f))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            "QA",
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.pointerInput(Unit) {
                detectDragGestures { change, amount ->
                    change.consume()
                    drag = IntOffset(drag.x + amount.x.roundToInt(), drag.y + amount.y.roundToInt())
                }
            },
        )
        TextButton(onClick = { picker.launch(arrayOf("text/plain", "text/*", "*/*")) }) {
            Text("Load step list…")
        }
        if (current != null) {
            Text(current.id, style = MaterialTheme.typography.titleSmall)
            if (current.description.isNotBlank()) {
                Text(current.description, style = MaterialTheme.typography.bodySmall)
            }
            Row {
                TextButton(onClick = { QaRuntime.moveStep(-1) }, enabled = cursor > 0) { Text("Previous") }
                TextButton(onClick = { QaRuntime.moveStep(1) }, enabled = cursor < steps.lastIndex) { Text("Next") }
            }
        }
        TextField(
            value = typed,
            onValueChange = { typed = it.take(40) },
            label = { Text(if (current == null) "Step" else "Or type an ID") },
            singleLine = true,
        )
        TextField(value = note, onValueChange = { note = it.take(200) }, label = { Text("Note") }, singleLine = true)
        Row {
            TextButton(onClick = { mark(context, typed, current, QaMark.PASS, note) }) { Text("PASS") }
            TextButton(onClick = { mark(context, typed, current, QaMark.FAIL, note) }) { Text("FAIL") }
            TextButton(onClick = { mark(context, typed, current, QaMark.SKIP, note) }) { Text("SKIP") }
        }
    }
}

private fun mark(context: android.content.Context, typed: String, current: QaStep?, result: QaMark, note: String) {
    val id = typed.trim().ifBlank { current?.id }.orEmpty()
    QaRuntime.markStep(id, result, note, context)
}
