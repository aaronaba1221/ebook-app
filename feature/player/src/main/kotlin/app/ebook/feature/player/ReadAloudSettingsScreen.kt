// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import app.ebook.tts.BundledVoiceState
import app.ebook.tts.bundledVoicePreferences

/**
 * Settings > Read aloud. Voice supporting text is Wren's copy (2026-11-29).
 * [showsOtherAppsLine] gates the other-apps sentence. It is composed only while
 * the bundled voice is on (`enabled` and not `deleted`). The off and
 * removed lines name the system list entry and say other apps are told it is unavailable.
 * The in-app switch label is unchanged.
 *
 * Scrollable column, no fixed heights, so the row remains usable at 200% font (`fontScale` 2f).
 * Manual check (no Compose UI test on the classpath): Settings > Read aloud at font size 200%
 * — title, Voice heading, supporting text, switch and delete/restore are fully visible or
 * scrollable, nothing clipped.
 */
internal fun showsOtherAppsLine(state: BundledVoiceState): Boolean =
    !state.deleted && state.enabled

@Composable
fun ReadAloudSettingsScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val prefs = remember { context.bundledVoicePreferences() }
    val state by prefs.state.collectAsState(initial = BundledVoiceState())
    val readAloud = remember { context.readAloudDisclosurePreferences() }
    val continueWhileTurning by readAloud.continueWhileTurning.collectAsState(initial = false)
    val usePreviousReader by readAloud.usePreviousReader.collectAsState(initial = false)
    val scope = rememberCoroutineScope()
    var confirmDelete by remember { mutableStateOf(false) }

    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextButton(onClick = onBack) { Text("Back") }
        Text("Read aloud", style = MaterialTheme.typography.headlineSmall)
        Row(
            Modifier
                .fillMaxWidth()
                .toggleable(
                    value = continueWhileTurning,
                    role = Role.Switch,
                ) { checked ->
                    scope.launch { readAloud.setContinueWhileTurning(checked) }
                }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.read_aloud_continue_when_turning),
                modifier = Modifier.weight(1f).padding(end = 12.dp),
            )
            Switch(checked = continueWhileTurning, onCheckedChange = null)
        }
        Row(
            Modifier
                .fillMaxWidth()
                .toggleable(
                    value = usePreviousReader,
                    role = Role.Switch,
                ) { checked ->
                    scope.launch { readAloud.setUsePreviousReader(checked) }
                }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.readium_navigator_switch),
                modifier = Modifier.weight(1f).padding(end = 12.dp),
            )
            Switch(checked = usePreviousReader, onCheckedChange = null)
        }
        Text("Voice", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
        Text(
            text = stringResource(R.string.read_aloud_settings_voice_supporting),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.fillMaxWidth(),
        )
        if (showsOtherAppsLine(state)) {
            Text(
                text = stringResource(R.string.read_aloud_settings_other_apps),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (state.deleted) {
            Text(
                text = stringResource(R.string.read_aloud_settings_voice_removed),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = stringResource(R.string.read_aloud_settings_voice_removed_still_listed),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(onClick = { scope.launch { prefs.restoreToDevice() } }) {
                Text(stringResource(R.string.read_aloud_settings_restore_voice))
            }
        } else {
            Row(
                Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = state.enabled,
                        role = Role.Switch,
                    ) { checked ->
                        scope.launch { prefs.setEnabled(checked) }
                    }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(stringResource(R.string.read_aloud_settings_use_bundled_voice))
                    if (!state.enabled) {
                        Text(
                            text = stringResource(R.string.read_aloud_settings_use_bundled_voice_off),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                Switch(checked = state.enabled, onCheckedChange = null)
            }
            TextButton(onClick = { confirmDelete = true }) {
                Text(stringResource(R.string.read_aloud_settings_delete_voice))
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.read_aloud_settings_delete_voice)) },
            text = { Text(stringResource(R.string.read_aloud_settings_delete_voice_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        scope.launch { prefs.deleteFromDevice(context.filesDir) }
                    },
                ) { Text(stringResource(R.string.read_aloud_settings_delete_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(stringResource(R.string.read_aloud_settings_delete_cancel))
                }
            },
        )
    }
}
