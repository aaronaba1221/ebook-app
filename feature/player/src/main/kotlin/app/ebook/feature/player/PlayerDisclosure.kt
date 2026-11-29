// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

/** Visible "AI voice" chip / label (text, not art) when the engine is a synthetic voice. */
fun showsAiVoiceDisclosure(isSyntheticVoice: Boolean?): Boolean = isSyntheticVoice == true
