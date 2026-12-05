// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import app.ebook.tts.BundledVoiceState
import app.ebook.tts.ReadAloudVoiceKind
import app.ebook.tts.bundledVoicePreferences
import app.ebook.tts.playback.PlaybackRate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Now playing. Transport state comes from [ReadAloudPlaybackService]'s controller.
 * Speed is the rate the controller will resynthesize at; the slider does not show
 * a value the controller has not accepted.
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    bookText: String? = null,
    bookTitle: String? = null,
    chapterTitle: String? = null,
    bookId: String? = null,
) {
    val context = LocalContext.current
    val reportEmail = stringResource(R.string.voice_report_email)
    val reportSubject = stringResource(R.string.voice_report_subject)
    val bundled = remember { context.bundledVoicePreferences() }
    val bundledState by bundled.state.collectAsState(initial = BundledVoiceState())
    val voiceKind = if (bundledState.useBundled) ReadAloudVoiceKind.CLONED else ReadAloudVoiceKind.SYSTEM
    val disclosure = remember { context.readAloudDisclosurePreferences() }
    val dismissed by produceDismissed(disclosure)
    val scope = rememberCoroutineScope()
    var transport by remember { mutableStateOf(ReadAloudPlaybackService.connected()?.transport()) }
    var status by remember { mutableStateOf<String?>(null) }
    var pendingPlay by remember { mutableStateOf(false) }
    val requests by androidx.compose.runtime.produceState<app.ebook.feature.player.ReadAloudPlan?>(null, bookText) {
        val text = bookText
        value = if (text.isNullOrBlank()) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            ReadAloudTextRequests.plan(text)
        }
    }
    val idlePlaying = remember { MutableStateFlow(false) }
    val idleSpeed = remember { MutableStateFlow(PlaybackRate.TRACK) }
    val idleIndex = remember { MutableStateFlow(0) }
    val idleEnded = remember { MutableStateFlow(false) }
    val playing by (transport?.isPlaying ?: idlePlaying).collectAsState()
    val speed by (transport?.speed ?: idleSpeed).collectAsState()
    val sentenceIndex by (transport?.sentenceIndex ?: idleIndex).collectAsState()
    val ended by (transport?.ended ?: idleEnded).collectAsState()
    var dragging by remember { mutableStateOf(false) }
    var dragSpeed by remember { mutableFloatStateOf(speed) }
    val appliedSpeed = if (transport == null) null else speed
    LaunchedEffect(transport) {
        val controls = transport ?: return@LaunchedEffect
        val saved = disclosure.playbackSpeed.first()
        if (controls.speed.value != saved) controls.setSpeed(saved)
    }

    fun startPlayback() {
        val known = dismissed
        val reason = ReadAloudDisclosurePreferences.playbackBlockReason(known, voiceKind)
        if (reason != null) {
            status = reason
            pendingPlay = true
            return
        }
        val plan = requests
        if (plan == null || plan.utterances.isEmpty()) {
            status = "This book has no text to read."
            return
        }
        if (!app.ebook.core.model.NarrationGate.startsSpeech(app.ebook.core.model.NarrationSource.PLAY_BUTTON)) return
        pendingPlay = false
        status = null
        scope.launch {
            val service = ReadAloudPlaybackService.connect(context)
            val controls = service.transport()
            transport = controls
            val sameBook = controls != null &&
                bookId != null &&
                controls.session()?.bookId == bookId &&
                controls.session()?.sentences?.isNotEmpty() == true &&
                !controls.ended.value
            val started = if (controls != null && sameBook) {
                controls.play()
            } else if (controls != null) {
                service.playBook(
                    title = bookTitle ?: "Book",
                    requests = plan.utterances.map { it.request },
                    voiceKind = voiceKind,
                    chapterTitle = chapterTitle,
                    bookId = bookId,
                    ranges = plan.utterances.map { it.sourceRange },
                )
            } else {
                false
            }
            transport = service.transport()
            if (!started) status = "Couldn't start audio. Another app may be using the speaker."
        }
    }

    LaunchedEffect(dismissed, pendingPlay, voiceKind) {
        if (!pendingPlay) return@LaunchedEffect
        val known = dismissed ?: return@LaunchedEffect
        if (ReadAloudDisclosurePreferences.playbackBlockReason(known, voiceKind) != null) return@LaunchedEffect
        startPlayback()
    }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(bookTitle?.ifBlank { null } ?: "Book", style = MaterialTheme.typography.headlineMedium)
        Text(
            when {
                playing -> "Now playing"
                ended -> "Finished"
                else -> "Paused"
            },
            style = MaterialTheme.typography.titleMedium,
        )
        if (!chapterTitle.isNullOrBlank()) {
            Text(chapterTitle, style = MaterialTheme.typography.titleMedium)
        }
        Text(
            transport?.voiceLabel() ?: if (voiceKind == ReadAloudVoiceKind.CLONED) "Narrator (AI cloned voice)" else "Device voice",
            style = MaterialTheme.typography.bodyLarge,
        )
        if (showsAiVoiceDisclosure(voiceKind == ReadAloudVoiceKind.CLONED)) {
            AssistChip(
                onClick = {},
                label = { Text(stringResource(R.string.read_aloud_disclosure_ai_voice)) },
            )
        }
        val planned = requests
        if (planned != null && planned.utterances.isNotEmpty()) {
            val count = transport?.sentenceCount()?.takeIf { it > 0 } ?: planned.utterances.size
            Text("Sentence ${sentenceIndex + 1} of $count", style = MaterialTheme.typography.bodyLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = { transport?.previous() }, modifier = Modifier.weight(1f), enabled = transport != null) {
                    Text("Previous")
                }
                Button(
                    onClick = {
                        if (playing && !ended) transport?.pause() else startPlayback()
                    },
                    modifier = Modifier.weight(1f),
                ) { Text(if (playing && !ended) "Pause" else "Play") }
                Button(onClick = { transport?.next() }, modifier = Modifier.weight(1f), enabled = transport != null) {
                    Text("Next")
                }
            }
            TextButton(onClick = {
                transport?.stop()
                status = null
            }, enabled = transport != null) { Text("Stop") }
            TextButton(onClick = {
                val sentence = requests?.utterances?.getOrNull(sentenceIndex)?.request?.text
                @Suppress("DEPRECATION")
                val version = runCatching {
                    context.packageManager.getPackageInfo(context.packageName, 0).versionName
                }.getOrNull().orEmpty()
                val body = VoiceReport.message(version, bookTitle, sentence)
                val uri = android.net.Uri.parse(
                    "mailto:$reportEmail?subject=${android.net.Uri.encode(reportSubject)}&body=${android.net.Uri.encode(body)}",
                )
                runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_SENDTO, uri)) }
            }) { Text("Report voice problem") }
            if (appliedSpeed != null) {
                Text("Speed ${formatSpeed(appliedSpeed)}", style = MaterialTheme.typography.titleMedium)
                Slider(
                    value = if (dragging) dragSpeed else appliedSpeed,
                    onValueChange = {
                        dragging = true
                        dragSpeed = it
                    },
                    onValueChangeFinished = {
                        dragging = false
                        transport?.setSpeed(dragSpeed)
                        scope.launch { disclosure.setPlaybackSpeed(dragSpeed) }
                    },
                    valueRange = PlaybackRate.MIN..PlaybackRate.MAX,
                )
            }
        }
        if (!status.isNullOrBlank()) {
            Text(status!!, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error)
        }
        Button(onClick = onBack) { Text("Back") }
    }

    ReadAloudExplainerHost { known ->
        ReadAloudDisclosurePreferences.shouldShowExplainer(known, voiceKind)
    }
}

@Composable
private fun produceDismissed(disclosure: ReadAloudDisclosurePreferences): androidx.compose.runtime.State<Boolean?> {
    return androidx.compose.runtime.produceState<Boolean?>(initialValue = null, disclosure) {
        disclosure.explainerDismissed.collect { value = it }
    }
}

internal fun formatSpeed(speed: Float): String {
    val steps = (speed / 0.05f).roundToInt() * 0.05f
    val text = ((steps * 100).roundToInt() / 100f).toString()
    return if (text.endsWith(".0")) text.dropLast(2) + "×" else "${text}×"
}
