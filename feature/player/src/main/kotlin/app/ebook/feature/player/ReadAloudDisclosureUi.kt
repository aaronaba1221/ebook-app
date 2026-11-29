// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
package app.ebook.feature.player

/**
 * TODO (Wren's copy, 2026-11-29; DESIGN.md §14 Q14 is resolved):
 *
 * 1. Modal bottom sheet shown once before the first cloned-voice playback, using
 *    [R.string.read_aloud_explainer_headline], [R.string.read_aloud_explainer_body], and
 *    [R.string.read_aloud_explainer_got_it]. The sheet must scale to 200% font.
 *    Persist "Got it" as a DataStore flag. DataStore is not a dependency yet — do not add it
 *    until Jojo wires settings persistence (MainActivity already has a DataStore TODO).
 *
 * 2. Settings > Read aloud > Voice supporting text:
 *    [R.string.read_aloud_settings_voice_supporting]. [app.ebook.settings.SettingsScreens] is
 *    still a stub.
 *
 * 3. MediaSession MediaMetadata: title = book title; subtitle and TalkBack description from
 *    [app.ebook.tts.ReadAloudMediaCopy.labels] (cloned/Kokoro vs system TTS).
 *
 * String resources live in `feature/player/src/main/res/values/strings.xml`.
 */
object ReadAloudDisclosureUi
