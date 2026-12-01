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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.ebook.tts.BundledVoiceState
import app.ebook.tts.bundledVoicePreferences
import app.ebook.tts.ReadAloudVoiceKind
import app.ebook.tts.SpeechEngine
import app.ebook.tts.engines.OwnerVoiceEngine
import app.ebook.tts.engines.SystemTtsEngine
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * STUB. Playback starts only from a user action. When the bundled candidate voice is in use,
 * Wren's first-run "AI voice" explainer is shown once (same sheet and DataStore flag as the
 * launcher start destination), and the visible "AI voice" label (text, not art) stays on
 * the screen and on media controls.
 */
@Composable
fun PlayerScreen(
    engine: SpeechEngine?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    bookText: String? = null,
    bookTitle: String? = null,
) {
    val context = LocalContext.current
    val bundled = remember { context.bundledVoicePreferences() }
    val bundledState by bundled.state.collectAsState(initial = BundledVoiceState())
    val voiceKind = if (bundledState.useBundled) ReadAloudVoiceKind.CLONED else ReadAloudVoiceKind.SYSTEM
    val disclosure = remember { context.readAloudDisclosurePreferences() }
    val dismissed by produceState<Boolean?>(initialValue = null, disclosure) {
        disclosure.explainerDismissed.collect { value = it }
    }
    val scope = rememberCoroutineScope()
    var playback by remember { mutableStateOf<Job?>(null) }
    val requests = remember(bookText) { bookText?.let { ReadAloudTextRequests.requests(it) }.orEmpty() }

    Column(modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Now playing", style = MaterialTheme.typography.headlineMedium)
        if (!bookTitle.isNullOrBlank()) {
            Text(bookTitle, style = MaterialTheme.typography.titleMedium)
        }
        Text(engine?.displayName ?: "No voice available", style = MaterialTheme.typography.bodyLarge)
        if (showsAiVoiceDisclosure(voiceKind == ReadAloudVoiceKind.CLONED)) {
            AssistChip(
                onClick = {},
                label = { Text(stringResource(R.string.read_aloud_disclosure_ai_voice)) },
            )
        }
        if (bookText != null) {
            Button(
                onClick = {
                    val known = dismissed
                    if (known == null || !ReadAloudDisclosurePreferences.mayStartPlayback(known, voiceKind)) return@Button
                    if (requests.isEmpty()) return@Button
                    playback?.cancel()
                    playback = scope.launch {
                        val active = engine ?: ReadAloudEngineResolver.resolve(
                            useBundledVoice = bundledState.useBundled,
                            ownerFactory = { OwnerVoiceEngine.fromContext(context) },
                            systemFactory = { SystemTtsEngine(context) },
                        ).engine
                        try {
                            for (request in requests) {
                                active.speak(request).collect { }
                            }
                        } finally {
                            if (engine == null) active.close()
                        }
                    }
                },
                enabled = requests.isNotEmpty(),
            ) { Text("Play") }
            if (playback != null) {
                Button(onClick = { playback?.cancel(); playback = null }) { Text("Stop") }
            }
        }
        Button(onClick = onBack) { Text("Back") }
    }

    ReadAloudExplainerHost { dismissed ->
        ReadAloudDisclosurePreferences.shouldShowExplainer(dismissed, voiceKind)
    }
}
