// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.ebook.tts.BundledVoiceState
import app.ebook.tts.bundledVoicePreferences
import app.ebook.tts.ReadAloudVoiceKind
import app.ebook.tts.SpeechEngine
import kotlinx.coroutines.launch

/**
 * STUB. Playback starts only from a user action. When the bundled candidate voice is in use,
 * Wren's first-run "AI voice" explainer is shown once, and the visible "AI voice" label
 * (text, not art) stays on the screen and on media controls.
 */
@Composable
fun PlayerScreen(engine: SpeechEngine?, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val disclosure = remember { context.readAloudDisclosurePreferences() }
    val bundled = remember { context.bundledVoicePreferences() }
    val dismissed by disclosure.explainerDismissed.collectAsState(initial = false)
    val bundledState by bundled.state.collectAsState(initial = BundledVoiceState())
    val voiceKind = if (bundledState.useBundled) ReadAloudVoiceKind.CLONED else ReadAloudVoiceKind.SYSTEM
    val showExplainer = ReadAloudDisclosurePreferences.shouldShowExplainer(dismissed, voiceKind)
    val scope = rememberCoroutineScope()

    Column(modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Now playing", style = MaterialTheme.typography.headlineMedium)
        Text(engine?.displayName ?: "No voice available", style = MaterialTheme.typography.bodyLarge)
        if (showsAiVoiceDisclosure(voiceKind == ReadAloudVoiceKind.CLONED)) {
            AssistChip(
                onClick = {},
                label = { Text(stringResource(R.string.read_aloud_disclosure_ai_voice)) },
            )
        }
        Button(onClick = onBack) { Text("Back") }
    }

    if (showExplainer) {
        ReadAloudExplainerBottomSheet(
            onGotIt = { scope.launch { disclosure.markExplainerGotIt() } },
            onDismissRequest = { /* swiping away does not set the DataStore flag */ },
        )
    }
}
