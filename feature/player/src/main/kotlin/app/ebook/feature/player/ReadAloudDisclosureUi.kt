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
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

/**
 * First-run cloned-voice explainer (Wren, 2026-11-29; DESIGN.md §14 Q14).
 *
 * Layout is wrap-content and [verticalScroll], with no fixed heights, so it remains usable
 * at 200% font (`fontScale` 2f). Manual check (Compose UI test / Robolectric not on the
 * classpath, so not added here): open the sheet at Settings font size 200% and confirm the
 * headline, body, and "Got it" button are fully reachable by scrolling, with no clipped text.
 *
 * Swiping the sheet away does **not** set the DataStore flag; only [onGotIt] does.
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
