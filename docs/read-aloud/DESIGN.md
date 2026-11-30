# Read-aloud service and Media3 playback

- Status: **candidate voice wired** (2026-11-29, America/New_York). run-5090 is installed as
  a candidate (`OwnerVoiceEngine`); formal eval gates (S22 RTF, listening pass) are still open.
- Author: Echo (voice / audio). Reviewed and committed by Jojo (2026-11-29); see the review
  notes in the commit messages for small fixes.
- Scope: Android `TextToSpeechService` (system engine path) + in-app TTS engine path with a
  Media3 `MediaSessionService`, sentence look-ahead, and word-highlight sync.

This document cites official Android / Media3 documentation for every API claim. Versions are
pinned only when verified on the official release notes or Google Maven metadata on 2026-11-29.

## 1. Architecture

Two consumers share one on-device engine (`SpeechEngine` / `OnDevicePcmEngine` in `:tts`):

```
                     lexicon.txt + g2p_en
                              │
Book / Readium ─► :core:text ─┴► SentenceSegmenter ─► LookaheadSynthesisQueue
   (normalise, offsets)                                      │
                                                             ▼
                                              sherpa-onnx 2.0.3 Piper/VITS
                                              (phoneme codepoints, PCM)
                                                     │
                     ┌───────────────────────────────┼───────────────────────────────┐
                     ▼                               ▼                               ▼
        In-app path (default)              System engine path              Fallback path
        ReadAloudPlaybackService           ClonedVoiceTtsService           SystemTtsEngine
        (MediaSessionService)              (TextToSpeechService)           (framework TTS,
        PcmReadAloudPlayer                 SynthesisCallback.rangeStart    plays itself,
        SimpleBasePlayer + AudioTrack      + audioAvailable                onRangeStart)
        WordHighlightClock ─► reader UI
        notification / lockscreen
```

- **In-app path (v1 default).** The reader starts playback from a user action. A
  `MediaSessionService` in `:feature:player` hosts a Media3 `Player` and `MediaSession`, runs as
  a `mediaPlayback` foreground service, and feeds streamed PCM. Word highlights go to the UI as a
  Kotlin `Flow`. This is the path that must work on the S22 (SM-S901U, Android 16) with our voice.
- **System engine path (on, as of 2026-11-30).** `ClonedVoiceTtsService` extends
  [`TextToSpeechService`](https://developer.android.com/reference/android/speech/tts/TextToSpeechService)
  so the framework and other apps can bind with `android.intent.action.TTS_SERVICE`. It is a
  **different** entry point from the in-app player: the framework calls `onSynthesizeText` on a
  dedicated synthesis thread and plays or writes the PCM itself. Aaron decided on 2026-11-30
  that other apps may use the cloned voice this way (see §14 Q1). The service is declared
  `android:enabled="true"` so it appears in the system TTS engine list, speaks English
  (United States) only, and streams 16-bit mono PCM at the model sample rate. If the voice is
  turned off or deleted in Settings, the model is missing, or owner-voice init throws, language
  queries return `LANG_MISSING_DATA` and `onSynthesizeText` calls `callback.error(...)` then
  `done()` and never produces audio (it does not crash, and it does not fall back to another
  engine — that fallback is in-app only).
- **System TTS fallback.** `SystemTtsEngine` already exists. It plays through the phone's engine
  (no PCM) and reports words via `UtteranceProgressListener.onRangeStart` (API 26+, our minSdk).
  It does not use our Media3 session unless we later route it through file synthesis (open
  question 13).

Module split follows the repo README:

| Module | Responsibility |
|---|---|
| `:core:text` | `SpeakableTextNormalizer`, `SentenceSegmenter` / `BreakIteratorSentenceSegmenter` (pure JVM) |
| `:tts` | `SpeechEngine`, sherpa wrapper stub, `LookaheadSynthesisQueue`, `WordTimingEstimator`, `WordHighlightClock`, `ClonedVoiceTtsService` |
| `:feature:player` | `ReadAloudPlaybackService`, `ReadAloudPlayer`, player UI |
| `:feature:reader` | Consumes `WordHighlight` and paints `ReadAloudHighlight` |

Custom native libs stay in `/workspace/voice-training/echo/sherpa-android-build` (not modified
here). No GPL code (piper1-gpl, espeak-ng runtime or `espeak-ng-data`) in the APK.

## 2. Player options (Media3)

Media3's `MediaSession` accepts any implementation of
[`Player`](https://developer.android.com/media/media3/session/player) (guide last updated
2026-11-16). Official options evaluated for streamed TTS PCM:

### 2.1 ExoPlayer + `MediaSessionService`

[`ExoPlayer`](https://developer.android.com/media/media3) is the default `Player`. A
[`MediaSessionService`](https://developer.android.com/media/media3/session/background-playback)
(guide last updated 2026-11-20) holds the player and session for background / lock-screen
playback.

**Pros.** Built-in audio focus via
[`ExoPlayer.Builder.setAudioAttributes(attrs, handleAudioFocus)`](https://developer.android.com/reference/androidx/media3/exoplayer/ExoPlayer.Builder)
and becoming-noisy via `setHandleAudioBecomingNoisy(true)` (same page; also
[Create a basic media player](https://developer.android.com/media/implement/playback-app)).
Automatic `MediaStyle` notification and `startForeground` (background-playback guide,
"Notification"). Playlist of `MediaItem`s maps naturally onto "one item per sentence".

**Cons.** ExoPlayer is built for containerised / encoded media, not a live mono PCM stream.
Feeding it requires a custom `DataSource` / `MediaSource` (for example a WAV header plus a
complete sentence buffer, MIME `audio/raw` or `audio/wav`). Playback cannot start until that
sentence's PCM is fully in hand, or we have to write a custom `MediaPeriod`. Seek and duration
are awkward while synthesis is still running. This fights the "start playing sentence N while
N+1 synthesises, possibly before N has finished generating" goal.

If audio focus is handled by ExoPlayer, the usage must be `USAGE_MEDIA` or `USAGE_GAME` or
`setAudioAttributes` throws `IllegalArgumentException` (ExoPlayer.Builder docs). We would still
set [`CONTENT_TYPE_SPEECH`](https://developer.android.com/media/optimize/audio-focus) on the
same `AudioAttributes`.

### 2.2 Custom `Player` / `SimpleBasePlayer` fed by streamed PCM (recommended)

[`SimpleBasePlayer`](https://developer.android.com/reference/androidx/media3/common/SimpleBasePlayer)
is documented as "helpful when using a custom player that you want to connect to a
`MediaSession`"
([The Player Interface](https://developer.android.com/media/media3/session/player)).
Subclasses override `getState()`, declare available `Player.Commands`, and implement handlers
such as `handleSetPlayWhenReady` and `handleSeek`. Call `invalidateState()` when the playhead
moves. The class is annotated `@UnstableApi` in 1.11.1, so the implementation will need an
opt-in.

**Pros.** We write 16-bit mono PCM to an `AudioTrack` as `SpeechEvent.Audio` chunks arrive, so
playback can start before the sentence is fully synthesised. Sentence skip is `COMMAND_SEEK_TO_NEXT_MEDIA_ITEM`
(each sentence is a `MediaItem` in the timeline). The same `Player` plugs into `MediaSession` /
`MediaSessionService`, so notification and lock-screen controls work unchanged. Playhead in
frames is under our control, which is exactly what the highlight clock needs.

**Cons.** We must implement audio focus and becoming-noisy ourselves (see §5). We must keep
`getState()` consistent (position, `isPlaying`, available commands, playlist). More code than
"give ExoPlayer a URI".

`ForwardingSimpleBasePlayer` is for wrapping an existing `Player`, not for a PCM source, so it
is not a candidate.

### 2.3 Decision (default if Jojo does not object)

**`SimpleBasePlayer` + `AudioTrack`, hosted in `MediaSessionService`.** Use ExoPlayer only if a
later spike shows that a per-sentence in-memory `MediaItem` (wait for each sentence to finish
synthesising) is good enough on the S22 and we want the built-in focus / noisy handling for
free. The stub is `ReadAloudPlayer` / `StubReadAloudPlayer` in `:feature:player`; the Media3
subclass lands when `media3` is wired (see §12).

## 3. Pinned Media3 version

Checked 2026-11-29:

- Official release notes, [Media3 | Jetpack](https://developer.android.com/jetpack/androidx/releases/media3):
  table header **Latest Update November 25, 2026**, **Stable 1.11.1**, **Release Candidate
  1.12.0-rc01**.
- Google Maven,
  [`media3-session/maven-metadata.xml`](https://dl.google.com/dl/android/maven2/androidx/media3/media3-session/maven-metadata.xml):
  `1.11.1` is in `<versions>`. The metadata `<latest>` and `<release>` tags currently say
  `1.12.0-rc01` (`lastUpdated` 20261125121422). We do **not** pin an RC. This repo's catalog
  policy is newest non-alpha / non-beta / non-rc.

**Pin: `androidx.media3:media3-exoplayer`, `media3-session`, and `media3-common` at 1.11.1**
(Apache-2.0). Entered in `gradle/libs.versions.toml` and `LICENSES.md`. **Not yet a module
dependency** — adding the artifacts requires a `gradle/verification-metadata.xml` update, which
was deferred because a sherpa-onnx native build was using the shared 16 GB box. `ReadAloudPlaybackService`
therefore extends `Service` in this prep stub and documents the intended superclass. The stub's
`onStartCommand` calls `stopSelf` immediately so a `startForegroundService` cannot trip the
Android 12+ FGS timeout before Media3 is wired.

We do not need DASH / HLS / IMA / Cast / Compose-UI artifacts for v1 audio-only playback.

## 4. Sentence segmentation and look-ahead queue

### 4.1 Segmenter

`:core:text` already owns `SentenceSegmenter` and `BreakIteratorSentenceSegmenter`. It uses
[`java.text.BreakIterator.getSentenceInstance(locale)`](https://developer.android.com/reference/java/text/BreakIterator),
which the platform documents as performing "correct interpretation of periods within numbers and
abbreviations, and trailing punctuation marks". On Android, `java.text.BreakIterator` is
ICU-backed; on the JDK used for unit tests (OpenJDK 21.0.13.1, probed 2026-11-29) it:

- keeps `3.14` inside one sentence,
- **incorrectly** splits `Mr. Smith went home.` into `Mr.` + `Smith went home.`,
- does **not** break on a blank line (`Chapter heading\n\nIt was late.` stays one span).

The prep implementation therefore, on top of BreakIterator:

1. treats blank lines (LF, CRLF, or CR, plus optional horizontal space) as hard paragraph
   boundaries,
2. merges a sentence whose last token is a short honorific (`Mr.`, `Dr.`, … conservative list)
   with the following sentence (so "Hello, Mr. Smith went home." stays one utterance, not just
   a span that is exactly `Mr.`),
3. trims leading / trailing whitespace from each range (ranges remain half-open UTF-16 offsets
   into the input).

Input is already-normalised speakable text from `:core:text`. The reader maps ranges back to
book / Readium locators through `NormalizedText.toSource` (ADR 0001).

Open question 10: if S22 (ICU) measurements disagree with the JVM tests, wrap
`android.icu.text.BreakIterator` behind the same interface for device builds only.

### 4.2 Look-ahead synthesis queue

`LookaheadSynthesisQueue` in `:tts` is a producer/consumer:

- Default `lookahead = 1` (synthesise N+1 while N plays) to keep inference and memory bounded
  (battery). The queue itself enforces the cap (a semaphore of `lookahead + 1`): it will not
  start synthesising sentence N+2 while the collector still holds N and N+1 is already in
  flight. `cancelFrom` is cooperative and is checked between sentences and between engine
  events; a hang with no emissions is only interrupted if the collector (and thus the
  `speak` flow) is cancelled.
- `enqueue(sentences)` is a cold `Flow` that emits `Ready` / `Failed` in sentence order.
- `cancelFrom(index)` drops later work (used by skip / seek / stop).
- Each `Ready` item carries PCM, sample rate, and a `WordTimingEstimator.TimingMap`.

The full player starts AudioTrack playback of sentence N as soon as the first PCM chunk exists
(or, if we fall back to ExoPlayer, once that sentence is `Ready`). Prefetch of N+1 starts
immediately after N is submitted, not after N finishes playing.

## 5. Threading

| Work | Thread |
|---|---|
| Compose UI, highlight collection | Main |
| `MediaSessionService` / `SimpleBasePlayer` application looper | A dedicated playback looper (Media3 default is the app main looper; we should give the player its own looper so highlight sampling does not hitch the UI) |
| AudioTrack writes | Same playback looper, or the AudioTrack's handler thread |
| sherpa-onnx JNI / ONNX inference | `BoundedNativeDispatcher`: a dedicated single-thread executor with a per-call timeout (default 15 s). A hung native `generate`/`speak` cannot be interrupted; on timeout the sentence is marked Failed, the hung worker is abandoned (not joined), and `TimedSpeechEngine` recreates the inner engine so callers are not blocked. Not `Dispatchers.IO`. Later: thermal-aware throttle |
| `TextToSpeechService.onSynthesizeText` | Framework synthesis thread, **not** main. Must be synchronous: "the engine must NOT hold on to the callback or call any methods on it after the method returns" ([TextToSpeechService](https://developer.android.com/reference/android/speech/tts/TextToSpeechService)). [SynthesisCallback](https://developer.android.com/reference/android/speech/tts/SynthesisCallback) methods "can be only called on the synthesis thread" |
| Structured concurrency | Service-scoped `CoroutineScope`, cancelled in `onDestroy`. No `GlobalScope` |

## 6. Audio focus and becoming-noisy

Official focus guidelines ([Manage audio focus](https://developer.android.com/media/optimize/audio-focus),
last updated 2026-11-19):

- Request focus immediately before playback; abandon it when playback truly ends (not necessarily
  on pause if the user may resume).
- Use `AudioAttributes` to describe the stream; for speech, specify `CONTENT_TYPE_SPEECH`.
- Our attributes: `USAGE_MEDIA` + `CONTENT_TYPE_SPEECH` (USAGE_MEDIA is required if we ever let
  ExoPlayer handle focus — see §2.1).
- On Android 12+ (API 31) the system fades us out when we lose focus. On Android 15+ (API 35),
  `requestAudioFocus` returns `AUDIOFOCUS_REQUEST_FAILED` unless the app is the top app or is
  running a foreground service (same page). Our playback FGS satisfies that.
- Recommended responses: `AUDIOFOCUS_LOSS` → pause (do not auto-resume; wait for a user action);
  `AUDIOFOCUS_LOSS_TRANSIENT` → pause; `AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK` → for speech, **pause
  rather than duck** (ducking makes a read-aloud track unintelligible; this is our policy, not a
  platform requirement); `AUDIOFOCUS_GAIN` after a transient loss → resume if we paused for that
  reason.

If the player is ExoPlayer, call `setAudioAttributes(attrs, handleAudioFocus = true)` and do
**not** also write our own focus listener (official note on that page).

Becoming-noisy: when a headset is unplugged, the system broadcasts
`AudioManager.ACTION_AUDIO_BECOMING_NOISY`
([Handling changes in audio output](https://developer.android.com/media/platform/output)).
Apps with on-screen transport controls should pause. ExoPlayer does this with
`setHandleAudioBecomingNoisy(true)`. `SimpleBasePlayer` must register a receiver while playing
and pause on that intent, then unregister when stopped. `PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY`
exists on ExoPlayer for this case
([ExoPlayer](https://developer.android.com/reference/androidx/media3/exoplayer/ExoPlayer)).

## 7. Foreground service type `mediaPlayback` (Android 14–16)

Our `targetSdk` is 36 (Android 16). Rules, all official:

**Android 14 (API 34), types required.** Apps targeting API 34+ must declare a service type and
the matching permission or `startForeground` throws
([Foreground service types are required](https://developer.android.com/about/versions/14/changes/fgs-types-required),
[Declare FGS](https://developer.android.com/develop/background-work/services/fgs/declare),
[FGS types](https://developer.android.com/develop/background-work/services/fgs/service-types)):

```xml
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK" />
<service
    android:name=".ReadAloudPlaybackService"
    android:foregroundServiceType="mediaPlayback"
    android:exported="true">
    <intent-filter>
        <action android:name="androidx.media3.session.MediaSessionService"/>
    </intent-filter>
</service>
```

- Type in the manifest: `mediaPlayback`.
- Permission: `FOREGROUND_SERVICE_MEDIA_PLAYBACK` (normal permission, granted at install).
- Constant: `FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK`.
- Runtime prerequisites: **none**.
- Description: "Continue audio or video playback from the background."
- Media3's background-playback guide requires both permissions and this type, and
  `exported="true"` plus the `androidx.media3.session.MediaSessionService` action so system
  clients can bind.

Promote with `ServiceCompat.startForeground(..., FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)`. In
practice `MediaSessionService` does this when playback starts
([MediaSessionService](https://developer.android.com/reference/androidx/media3/session/MediaSessionService)).

**Android 12+ background start.** Starting an FGS from the background is restricted
([Restrictions on starting a foreground service from the background](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start)).
Start read-aloud only from a user action (tap Play in the reader, notification, or headset
button while we already have a session).

**Android 15 (API 35):**

- `mediaPlayback` is **not** allowed to be started from a `BOOT_COMPLETED` receiver
  (`ForegroundServiceStartNotAllowedException`)
  ([Android 15 behaviour changes](https://developer.android.com/about/versions/15/behavior-changes-15),
  also noted on the FGS types page). We will not start audio at boot.
- The 6-hour FGS timeout applies only to `dataSync` and `mediaProcessing`, **not** to
  `mediaPlayback`
  ([Foreground service timeouts](https://developer.android.com/develop/background-work/services/fgs/timeout)).
  Do not use `mediaProcessing` for live TTS (that type is for transcoding and similar).
- Media3 still transitions the service *out of the foreground* if the player is paused, stopped,
  or failed for more than **10 minutes** without user interaction (background-playback guide,
  "Notification lifecycle"). Implement playback resumption only if we opt in (open question 7).

**Android 16 (API 36).** The
[behaviour changes for apps targeting Android 16](https://developer.android.com/about/versions/16/behavior-changes-16)
(page last updated 2026-10-28) were checked on 2026-11-29. They do **not** add
`mediaPlayback`-specific FGS rules (the FGS mention on that page is about the `health` type and
`BODY_SENSORS`). Edge-to-edge and predictive-back changes affect UI, not this service.

`FOREGROUND_SERVICE` remains required for apps targeting API 28+ (MediaSessionService docs).

**Play Console declaration (Gauge, 2026-11-29).** Apps targeting Android 14+ must declare each
foreground-service type on the App content page (Monitor and improve > App content) in Play
Console
([Understanding foreground service and full-screen intent requirements](https://support.google.com/googleplay/android-developer/answer/13392821),
checked 2026-11-29). For `ReadAloudPlaybackService`:

- **Type:** `mediaPlayback` (`TYPE_MEDIA_PLAYBACK`). Play's listed use case is "Media Playback",
  described as "Continue audio or video playback from the background, including streaming."
- **User-visible purpose:** when the user starts Read aloud, book narration continues if they
  leave the reader (Home, lock screen, or another app). The MediaSession notification and
  lock-screen / shade media controls are the visible, user-initiated playback UI. We do not
  start this service at boot, and we do not play automatic soundtracks on app open.
- **A demo video is required.** Official video requirement on the same Help page: "Show a user
  starting video or audio playback. Playback must be user-initiated; any automatic soundtracks
  that play when you open an app do not qualify (for example, background game soundtracks)."
  The video should show a user opening a book, starting Read aloud from a tap, leaving the app
  or locking the screen, and confirming that narration plus media controls continue. The video
  has not been recorded yet; Gauge needs it for the Play Console declaration.

The manifest already declares `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, and
`android:foregroundServiceType="mediaPlayback"` on `ReadAloudPlaybackService`.

## 8. Notification and lock-screen controls

From the Media3 [background-playback](https://developer.android.com/media/media3/session/background-playback) guide:

- `MediaSessionService` automatically posts a `MediaStyle` `MediaNotification` that stays in
  sync with the session and can control playback. The default provider is
  [`DefaultMediaNotificationProvider`](https://developer.android.com/reference/androidx/media3/session/DefaultMediaNotificationProvider)
  (play/pause, previous, next — we will map previous/next to sentence skip).
- The notification is created as soon as the `Player` has `MediaItem`s in its playlist.
- It cannot be removed while the FGS is running; `Player.release()` or `clearMediaItems()`
  removes it.
- On API 33+, System UI media controls (lock screen, shade, headset, Assistant) are populated
  from the **session**, not from a custom `MediaNotification.Provider`. Official warning: prefer
  updating `MediaItem.MediaMetadata` and media button preferences rather than a custom provider
  (those customisations only take effect below API 33).
- Metadata: book title, chapter, optional cover `artworkUri`, and Wren's disclosure copy
  (resolved 2026-11-29, §14 Q14 / `ReadAloudMediaCopy`): title is the book title; subtitle is
  "AI voice · {Chapter title}" (or just "AI voice") for the cloned voice and Kokoro, and
  "Device voice · {Chapter title}" for system TTS; TalkBack is "AI voice, Chapter 3" (comma,
  no middle dot). Keep the disclosure first so it survives truncation.

[`POST_NOTIFICATIONS`](https://developer.android.com/develop/ui/compose/notifications/notification-permission)
(Android 13+): **media-session notifications are exempt**. Apps also do not need that permission
to *launch* an FGS, but they must still supply a notification when entering the foreground. We
declare the permission for any future non-media notices. We must **never prompt** for
`POST_NOTIFICATIONS` as a condition of starting or continuing playback, and we do **not** block
playback if the user denies it.

`MediaButtonReceiver` is documented on the same Media3 page. **If** we declare
`androidx.media3.session.MediaButtonReceiver`, we **must** implement
`MediaSession.Callback.onPlaybackResumption()`. Prep does not declare the receiver (open
question 7; Media3 default is resumption off).

## 9. Word-highlight sync contract

Sherpa-onnx 2.0.3's Kotlin API does not give word timings. MFA models are not shipped. Timing
is therefore estimated.

**Map.** After (or while) a sentence is synthesised, `WordTimingEstimator` builds a
`TimingMap`:

- Input: utterance id, normalised sentence text, sample rate, total PCM frames, and a phoneme
  token count per whitespace-delimited word (from the lexicon / g2p_en frontend; U+E000–U+E004
  clusters count as one token).
- Each word gets a half-open UTF-16 `[start, end)` into that text, plus `startFrame` /
  `endFrame`. Weight = `max(1, phonemeCount)`; frames use integer arithmetic
  `totalFrames * acc / totalWeight`. The last word's `endFrame` equals `totalFrames`.
- Character-length weighting (`length + 1`) remains only as a fallback when phones are missing.

**Clock.** `WordHighlightClock` exposes:

- `highlights: Flow<WordHighlight>` — a new event when the current word changes,
- `current: StateFlow<WordHighlight?>` — the latest event for Compose.

`WordHighlight` carries `utteranceId`, sentence index, sentence range, word range (null in the
gap before the first word or after the last), playhead frame, word start/end frames, and sample
rate. The reader maps ranges through `NormalizedText.toSource` onto the page (ADR 0001) and
applies `ReadAloudHighlight`.

**Sampling.** `Player.Listener` has no callback for ordinary playhead progress
([The Player Interface](https://developer.android.com/media/media3/session/player)): "query the
current position at proper intervals." The clock will poll the `SimpleBasePlayer` / AudioTrack
playhead every 50–100 ms on the playback looper, map `wordAtFrame`, and emit only on change
(plus an immediate emit on skip). Default 50 ms on the S22 unless it shows up in traces.

**System engine path.** Call
[`SynthesisCallback.rangeStart(markerInFrames, start, end)`](https://developer.android.com/reference/android/speech/tts/SynthesisCallback)
from `onSynthesizeText` with the same map so clients get `UtteranceProgressListener.onRangeStart`.
`start` / `end` are indices into the *input text of that request* (official callback docs).

## 10. Pause, seek, and skip by sentence

| User action | Player command | Queue | Highlight |
|---|---|---|---|
| Pause / play | `pause()` / `play()` (`setPlayWhenReady`) | Prefetch may continue for N+1 while paused, then pause inference if paused > a few seconds (battery) | Freeze on the current word |
| Skip to next / previous sentence | `seekToNext()` / `seekToPrevious()` | `cancelFrom(newIndex + lookahead + 1)` and start the new sentence | Jump to first word of that sentence |
| Tap a sentence in the reader | `skipToSentence(index)` | Same as skip | Same |
| Scrub within a sentence | `seekToFrame` / `COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM` | No re-synthesis if PCM for this sentence is retained | `wordAtFrame` |
| Stop / leave the book | `stop()`, `clearMediaItems()`, release session | Cancel all | `current = null` |

Default: **sentence is the seek unit** in the notification (prev / next). Intra-sentence seek is
supported on the in-app slider so a long sentence is not stuck.

## 11. Speed and pitch

`SpeechRequest` already has `speed` and `pitch` (floats, default 1.0). **Quality default:** apply
them on the **engine** (Piper / VITS length and pitch controls, or sherpa equivalent) for the
*next* sentence, and cancel + resynthesise the current sentence if the user changes the value
mid-utterance.

Media3 [`PlaybackParameters(speed, pitch)`](https://developer.android.com/reference/androidx/media3/common/PlaybackParameters)
and `Player.setPlaybackParameters` time-stretch / resample already-generated PCM. Official docs:
a speed-only constructor "time-stretch[es] the audio"; passing the same value for pitch
"resample[s] audio". That is a worse-sounding fallback (open question 4), useful only for a
momentary live change or for `SystemTtsEngine` (which already has `setSpeechRate` / `setPitch`).

Suggested UI range (not a platform limit): speed 0.5–2.0, pitch 0.8–1.2, until eval gates say
otherwise. Values must be `> 0` if we go through `PlaybackParameters`.

## 12. Error handling

| Failure | Behaviour (default) |
|---|---|
| Engine / model missing (`OwnerVoiceEngine` not wired, file absent) | `SpeechEvent.Failed` / `EngineUnavailableException`. UI: "Voice not ready." Do not crash. Fall back to `SpeechEngineRegistry` (Kokoro stub is also unavailable; then system TTS if the user allows it) |
| Synthesis error mid-sentence | `SynthesisQueueEvent.Failed`. Skip that sentence, continue with the next. Stop after **3 consecutive** failures and surface the last reason |
| Audio focus denied | Do not start playback; show a short error. Do not retry in a loop |
| FGS `startForeground` / `SecurityException` / `ForegroundServiceStartNotAllowedException` | Stop, log, tell the user to start from the reader UI |
| `MediaSession` / player error (`Player.Listener.onPlayerError`) | Transition to failed, leave the 10-minute Media3 timer to drop the FGS if the user does nothing |
| `TextToSpeechService` stub / not opted in | `onIsLanguageAvailable` returns `LANG_NOT_SUPPORTED`; `onSynthesizeText` calls `callback.error(ERROR_NOT_INSTALLED_YET)` and `callback.done()` (`done()` is required even after `error()`, SynthesisCallback docs) |
| Cancellation (seek / stop) | Cooperative: `cancelFrom`, `CancellationException` in the queue, `AudioTrack.pause/release`, `onStop()` for the system service |

Never swallow errors without a `Failed` event. Do not retry inference unboundedly.

## 13. Test plan

**Unit (this prep, JVM, no device, no Media3):**

- `BreakIteratorSentenceSegmenter` — simple sentences, whitespace trim, empty input, no
  terminator, decimals, honorifics, paragraph breaks, UTF-16 offsets.
- `WordTimingEstimator` — character fallback (existing), phoneme weights, U+E000 cluster = one
  token, zero-count clamp, mismatched lengths, `wordAtFrame` / `wordAtOffset`.
- `LookaheadSynthesisQueue` — order, failure continues, `cancelFrom` drops later work.
- Existing `:core:text` normaliser and `:tts` registry tests stay green.

**Unit / Robolectric (full build, needs Media3 on the classpath):**

- `SimpleBasePlayer` state transitions with `FakePlayer` guidance from the Media3 player guide
  (`media3-test-utils` is a later dependency, unverified until then).
- Audio-focus and becoming-noisy handlers with shadowed `AudioManager`.
- `ClonedVoiceTtsService` gating (not supported until opt-in; `rangeStart` once wired).

**Instrumented on the S22 (SM-S901U, One UI 8.0, Android 16), after the voice passes eval:**

- Start / pause / skip sentence / scrub, background, lock screen, notification controls,
  headset becoming-noisy, incoming-call focus, screen off for a long chapter.
- Word highlight alignment vs apparent speech (subjective; phoneme-proportional, not MFA).
- FGS type: no `MissingForegroundServiceTypeException`, notification stays while playing,
  service leaves the foreground after a long pause.
- Android 15+ boot restriction: confirm we never start from `BOOT_COMPLETED`
  (`adb shell am compat enable FGS_BOOT_COMPLETED_RESTRICTIONS` as documented on the Android 15
  behaviour page).
- Both flavors (`play`, `free`): no GPL runtime in the APK (`scripts/check-voice-licences.py`).
- 16 KB page-size check for any new native code (sherpa `.so` already has a script; Media3
  artifacts here are Java/AAR).

Do not run a full `:app:assemble*` on the shared box next to a sherpa native build.

## 14. Open questions (need Jojo / user)

Defaults in **bold** will be used if nobody answers before the full build. Q1 was resolved by Aaron on 2026-11-30; Q14 was resolved by Wren on 2026-11-29; Q2–Q13 still use the defaults below.

1. **Expose the cloned voice to other apps via `TextToSpeechService`?** Privacy / consent:
   any app could then speak as the user. **Resolved by Aaron, 2026-11-30, 3:27 PM America/New_York: yes.**
   Other apps on the phone may use the cloned voice as a system TTS engine.
   `ClonedVoiceTtsService` is declared `android:enabled="true"` and appears in the system
   engine list (both `play` and `free`). It supports English (United States) only, streams
   16-bit mono PCM, and includes `CHECK_TTS_DATA` / `GET_SAMPLE_TEXT` plus a settings
   activity that opens Settings > Read aloud. If the voice is turned off or deleted there,
   the service reports the voice as unavailable (`LANG_MISSING_DATA` / `ERROR_NOT_INSTALLED_YET`)
   and rejects synthesis with no audio. Init or synthesis failures return an error; they
   do not crash and do not fall back to another engine (the in-app player is what falls
   back to system TTS). No quality claims; the S22 bench and a listening pass are still
   pending. `ClonedVoiceTtsComponent` remains as an optional helper to hide the component
   and is not required for this opt-in.

   Official docs on whether a disabled service is excluded from engine discovery (checked
   2026-11-29):
   - [`<service> android:enabled`](https://developer.android.com/guide/topics/manifest/service-element#enabled):
     if the attribute is `"false"`, "the service is disabled and can't be instantiated."
   - [`PackageManager.MATCH_DISABLED_COMPONENTS`](https://developer.android.com/reference/android/content/pm/PackageManager#MATCH_DISABLED_COMPONENTS)
     (API 24): "PackageInfo flag: include disabled components in the returned info." Without
     this flag, disabled components are not included in PackageManager query results.
   - [`PackageManager.queryIntentServices(Intent, int)`](https://developer.android.com/reference/android/content/pm/PackageManager#queryIntentServices(android.content.Intent,%20int)):
     "Retrieve all services that can match the given intent."
   - AOSP [`TtsEngines`](https://cs.android.com/android/platform/frameworks/base/+/master:core/java/android/speech/tts/TtsEngines.java)
     (frameworks/base, retrieved 2026-11-29 from aosp-mirror `master`) is what Settings and
     `TextToSpeech` use to list engines. `getEngines()` and `getEngineInfo()` call
     `queryIntentServices(new Intent(Engine.INTENT_ACTION_TTS_SERVICE),
     PackageManager.MATCH_DEFAULT_ONLY)` and never pass `MATCH_DISABLED_COMPONENTS`. A service
     declared `android:enabled="false"` (or later set to `COMPONENT_ENABLED_STATE_DISABLED`) is
     therefore omitted from the system TTS engine list.
2. **Confirm `SimpleBasePlayer` + AudioTrack** over waiting-for-a-full-sentence ExoPlayer?
   **Default: SimpleBasePlayer**, as in §2.3.
3. **Notification prev/next = sentence skip**, plus an in-app intra-sentence scrubber?
   **Default: yes.**
4. **Speed / pitch mid-utterance:** resynthesise (quality) vs `PlaybackParameters` time-stretch
   (instant)? **Default: resynthesise the current sentence; no live PCM stretch in v1.**
5. **Synthesis failure policy:** skip and continue vs stop immediately?
   **Default: skip, stop after 3 consecutive failures.**
6. **When to run `./gradlew --write-verification-metadata sha256` and depend on Media3 1.11.1**
   in `:feature:player`? **Default: Jojo does this on a quiet box, then the service subclass
   switches from `Service` to `MediaSessionService`.** Alternatively wait for 1.12.0 stable
   (currently RC only — we will not pin the RC).
7. **Playback resumption after the process dies or the phone reboots** (Media3
   `MediaButtonReceiver` + `onPlaybackResumption`)? **Default: off in v1** (Media3's own
   default). Do not declare the receiver until the callback exists.
8. **Android Auto / Wear / Assistant deep integration** beyond standard session controls?
   **Default: v1 is phone session + notification + lock screen only.**
9. **`POST_NOTIFICATIONS` runtime prompt?** **Default: do not prompt as a playback
   prerequisite** (media-session exemption). Prompt later only if we add non-media notices.
10. **Device ICU vs JVM `BreakIterator` if S22 splits differ?** **Default: keep the JVM
    implementation and honorific / paragraph rules; add an ICU wrapper only if measurements
    disagree.**
11. **Look-ahead depth.** **Default: 1 (N+1).** Raise only if the S22 bench shows underruns.
12. **Highlight poll interval.** **Default: 50 ms, emit on word change only.**
13. **When `SystemTtsEngine` is the fallback, should lock-screen controls still work?** That
    engine plays itself, outside our `AudioTrack`. **Default: v1 shows a simpler in-app bar
    only for system TTS; MediaSession is for the owner-voice path.**
14. **Notification wording for the "AI voice" disclosure?** **Resolved by Wren, 2026-11-29.**
    Copy, recorded verbatim:

    Media notification and lock screen (`MediaMetadata`):
    - Title: the book title.
    - Subtitle when the cloned voice or Kokoro is reading: "AI voice · {Chapter title}". With no
      chapter title it's just "AI voice". Keep "AI voice" first so it survives truncation.
    - Subtitle when system TTS is reading: "Device voice · {Chapter title}".
    - TalkBack content description: "AI voice, Chapter 3", a comma and no middle dot.

    First-run explainer, shown once before the first cloned-voice playback as a modal bottom
    sheet:
    - Headline: "Read in your AI voice"
    - Body: "Books are read aloud by an AI copy of your voice. Your lock screen and media
      controls show “AI voice” so anyone listening knows it isn't a recording."
    - Button: "Got it", saved as a DataStore flag. It must scale to 200% font.

    Settings > Read aloud > Voice, permanent supporting text: "Books are read aloud by an AI
    copy of your voice."

    Implementation (round 3, uncommitted): `ReadAloudMediaCopy` (pure Kotlin, unit-tested) plus
    string resources in `:feature:player`; `ReadAloudExplainerBottomSheet` (modal, vertical
    scroll, no fixed heights; only "Got it" sets the flag); DataStore Preferences 1.3.0
    (`read_aloud_disclosure`); Settings > Read aloud (`ReadAloudSettingsScreen`). A Compose UI
    test at `fontScale` 2f was not added (no `compose-ui-test` on the classpath); layouts must
    be checked manually at 200% font.

## 15. Source list (all retrieved 2026-11-29)

- https://developer.android.com/jetpack/androidx/releases/media3
- https://dl.google.com/dl/android/maven2/androidx/media3/media3-session/maven-metadata.xml
- https://developer.android.com/media/media3
- https://developer.android.com/media/media3/session/background-playback (updated 2026-11-20)
- https://developer.android.com/media/media3/session/player (updated 2026-11-16)
- https://developer.android.com/media/implement/playback-app
- https://developer.android.com/reference/androidx/media3/common/SimpleBasePlayer
- https://developer.android.com/reference/androidx/media3/common/PlaybackParameters
- https://developer.android.com/reference/androidx/media3/exoplayer/ExoPlayer
- https://developer.android.com/reference/androidx/media3/exoplayer/ExoPlayer.Builder
- https://developer.android.com/reference/androidx/media3/session/MediaSessionService
- https://developer.android.com/reference/androidx/media3/session/DefaultMediaNotificationProvider
- https://developer.android.com/media/optimize/audio-focus (updated 2026-11-19)
- https://developer.android.com/media/platform/output
- https://developer.android.com/about/versions/14/changes/fgs-types-required
- https://developer.android.com/develop/background-work/services/fgs/service-types
- https://developer.android.com/develop/background-work/services/fgs/declare
- https://developer.android.com/develop/background-work/services/fgs/timeout
- https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start
- https://developer.android.com/about/versions/15/behavior-changes-15
- https://developer.android.com/about/versions/16/behavior-changes-16 (updated 2026-10-28)
- https://developer.android.com/develop/ui/compose/notifications/notification-permission
- https://developer.android.com/reference/android/speech/tts/TextToSpeechService
- https://developer.android.com/reference/android/speech/tts/SynthesisCallback
- https://developer.android.com/guide/topics/manifest/service-element#enabled
- https://developer.android.com/reference/android/content/pm/PackageManager#MATCH_DISABLED_COMPONENTS
- https://developer.android.com/reference/android/content/pm/PackageManager#queryIntentServices(android.content.Intent,%20int)
- https://developer.android.com/reference/android/content/pm/PackageManager#setComponentEnabledSetting(android.content.ComponentName,%20int,%20int)
- https://cs.android.com/android/platform/frameworks/base/+/master:core/java/android/speech/tts/TtsEngines.java
- https://support.google.com/googleplay/android-developer/answer/13392821 (Play Console FGS declaration; checked 2026-11-29)
- https://developer.android.com/reference/java/text/BreakIterator
