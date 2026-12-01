// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * First-run cloned-voice explainer (Wren, 2026-11-29; DESIGN.md §14 Q14).
 *
 * Layout is wrap-content and [verticalScroll], with no fixed heights, so it remains usable
 * at 200% font (`fontScale` 2f). Manual check (Compose UI test / Robolectric not on the
 * classpath, so not added here): open the sheet at Settings font size 200% and confirm the
 * headline, body, and "Got it" button are fully reachable by scrolling, with no clipped text.
 * The headline is a TalkBack heading; the body and button keep their visible text.
 *
 * Swiping the sheet away does **not** set the DataStore flag; only [onGotIt] does.
 *
 * [ReadAloudExplainerHost] is the shared host. MainActivity shows it on the launcher
 * start destination. [PlayerScreen] shows it before cloned-voice playback. Both read
 * the same DataStore flag and wait until that flag is known, so a returning user
 * does not see a second flash of the sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReadAloudExplainerBottomSheet(
    onGotIt: () -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = stringResource(R.string.read_aloud_explainer_headline),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = stringResource(R.string.read_aloud_explainer_body),
                style = MaterialTheme.typography.bodyLarge,
            )
            Button(
                onClick = onGotIt,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.read_aloud_explainer_got_it))
            }
        }
    }
}

/**
 * Shows [ReadAloudExplainerBottomSheet] when [showWhen] is true for the stored flag.
 *
 * The flag is collected before the sheet is composed. A missing value (DataStore
 * still loading) does not show the sheet, so a user who already tapped Got it is
 * not asked again for a frame. [showWhen] is [ReadAloudDisclosurePreferences.shouldShowOnFirstOpen]
 * or [ReadAloudDisclosurePreferences.shouldShowExplainer].
 */
@Composable
fun ReadAloudExplainerHost(
    showWhen: (explainerDismissed: Boolean) -> Boolean,
) {
    val context = LocalContext.current
    val disclosure = remember { context.readAloudDisclosurePreferences() }
    val dismissed by produceState<Boolean?>(initialValue = null, disclosure) {
        disclosure.explainerDismissed.collect { value = it }
    }
    val known = dismissed
    if (known == null || !showWhen(known)) return
    val scope = rememberCoroutineScope()
    ReadAloudExplainerBottomSheet(
        onGotIt = { scope.launch { disclosure.markExplainerGotIt() } },
        onDismissRequest = { /* swiping away does not set the DataStore flag */ },
    )
}
