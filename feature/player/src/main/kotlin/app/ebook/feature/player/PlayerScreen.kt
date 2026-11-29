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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.ebook.tts.SpeechEngine

/**
 * STUB. Playback starts only from a user action; the Media3 MediaSessionService (foregroundServiceType=mediaPlayback)
 * is not added yet. Synthetic voices always carry the visible "AI voice" label (text, not art).
 */
@Composable
fun PlayerScreen(engine: SpeechEngine?, onBack: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Now playing", style = MaterialTheme.typography.headlineMedium)
        Text(engine?.displayName ?: "No voice available", style = MaterialTheme.typography.bodyLarge)
        if (showsAiVoiceDisclosure(engine?.isSyntheticVoice)) AssistChip(onClick = {}, label = { Text("AI voice") })
        Button(onClick = onBack) { Text("Back") }
    }
}
