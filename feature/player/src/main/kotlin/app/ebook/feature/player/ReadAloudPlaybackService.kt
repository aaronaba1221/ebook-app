// SPDX-License-Identifier: GPL-3.0-or-later WITH LicenseRef-EbookReader-MLKit-exception
// Copyright (C) 2026 the Ebook Reader contributors. See LICENSE for the additional permission for Google ML Kit.
@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package app.ebook.feature.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import app.ebook.tts.BundledVoiceState
import app.ebook.tts.DeviceThermalMonitor
import app.ebook.tts.bundledVoicePreferences
import app.ebook.tts.SpeechEngine
import app.ebook.tts.ThermalInferencePolicy
import app.ebook.tts.engines.OwnerVoiceEngine
import app.ebook.tts.engines.SystemTtsEngine
import app.ebook.tts.SpeechEvent
import app.ebook.tts.SpeechRequest
import app.ebook.tts.playback.ReadAloudPlaybackController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.plus
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

/**
 * Playback is a foreground service whether or not the shade is allowed to show it.
 * [notificationsAllowed] does not change the answer; a denied permission only hides the entry.
 */
object ForegroundPlayback {
    fun promote(playbackActive: Boolean, notificationsAllowed: Boolean = true): Boolean {
        if (!playbackActive) return false
        // A denied permission hides the shade entry. It does not cancel the service.
        return true || notificationsAllowed
    }
}

/** Same words already loaded. A new chapter title string is not a new chapter. */
internal fun samePreparedSpeech(existing: List<String>, incoming: List<String>): Boolean =
    existing.size == incoming.size && existing == incoming

/**
 * Android 12 through 16 refuse a foreground start from the background, a missing
 * service type, or a start that does not call startForeground in time. Those
 * exceptions are looked up by name so minSdk 26 does not reference the newer types.
 */
fun foregroundStartBlocked(error: Throwable): Boolean {
    var current: Throwable? = error
    while (current != null) {
        val name = current.javaClass.name
        if (name == "android.app.ForegroundServiceStartNotAllowedException" ||
            name == "android.app.ServiceStartNotAllowedException" ||
            name == "android.app.ForegroundServiceDidNotStartInTimeException" ||
            name == "android.app.MissingForegroundServiceTypeException"
        ) {
            return true
        }
        current = current.cause
    }
    return false
}

/**
 * In-app read-aloud foreground service hosted as a Media3 1.11.1 [MediaSessionService]
 * (FGS type `mediaPlayback`, DESIGN.md §7).
 *
 * Signatures checked against the media3-session 1.11.1 AAR on the box:
 * [MediaSessionService.onGetSession], [MediaSession.Builder] `(Context, Player)`,
 * and [MediaSession.release]. Official guide:
 * https://developer.android.com/media/media3/session/background-playback (updated 2026-11-20).
 *
 * v1 does **not** declare [androidx.media3.session.MediaButtonReceiver] and does **not**
 * implement [MediaSession.Callback.onPlaybackResumption] (DESIGN.md default).
 *
 * Playback starts only from a user action. Everything is released in [onDestroy].
 */
@UnstableApi
class ReadAloudPlaybackService : MediaSessionService() {

    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(serviceJob + Dispatchers.Default)

    private var session: MediaSession? = null
    private var player: Media3PcmReadAloudPlayer? = null
    private var controller: ReadAloudPlaybackController? = null
    private var becomingNoisy: BecomingNoisyMonitor? = null
    private var audioFocus: AndroidAudioFocus? = null
    private var sink: AudioTrackPcmSink? = null
    private val thermalPolicy = ThermalInferencePolicy()
    private var thermalMonitor: DeviceThermalMonitor? = null
    private var thermalHandler: Handler? = null

    /**
     * Engine used until the reader attaches a real TimedSpeechEngine. Swap by assigning
     * [SwitchableSpeechEngine.delegate] before [Media3PcmReadAloudPlayer.load].
     */
    val engineHolder = SwitchableSpeechEngine()

    override fun onCreate() {
        super.onCreate()
        // MediaSessionService calls the player from the main thread in onTaskRemoved
        // and onDestroy. The player has to be built on that same looper.
        val looper = Looper.getMainLooper()
        val audioManager = applicationContext.getSystemService(AudioManager::class.java)
            ?: error("AudioManager is required for read-aloud playback")
        val pcmSink = AudioTrackPcmSink(audioManager)
        sink = pcmSink
        val focus = AndroidAudioFocus(this) { transientLoss, gained ->
            val ctrl = controller ?: return@AndroidAudioFocus
            when {
                gained -> ctrl.onAudioFocusGain()
                transientLoss == true -> ctrl.onAudioFocusLoss(transient = true)
                transientLoss == false -> ctrl.onAudioFocusLoss(transient = false)
            }
        }
        audioFocus = focus
        val noisy = BecomingNoisyMonitor(this) { controller?.onAudioBecomingNoisy() }
        becomingNoisy = noisy
        serviceScope.launch {
            applicationContext.bundledVoicePreferences().state.collect { state ->
                scheduleEngine(state)
            }
        }
        val ctrl = ReadAloudPlaybackController(
            engine = engineHolder,
            sink = pcmSink,
            focus = focus,
            scope = serviceScope,
            prefetchEnabled = { thermalPolicy.snapshot().prefetchEnabled },
            playbackDispatcher = Handler(looper).asCoroutineDispatcher(),
        )
        controller = ctrl
        // Listener updates the policy only. The engine rebuilds threads on the next clause.
        // Prefetch bookkeeping touches the controller, so it runs on the player looper.
        val handler = Handler(looper)
        thermalHandler = handler
        thermalMonitor = DeviceThermalMonitor(applicationContext, thermalPolicy) {
            handler.post { controller?.onPrefetchPolicyChanged() }
        }
        val pcmPlayer = Media3PcmReadAloudPlayer(
            looper = looper,
            controller = ctrl,
            becomingNoisy = noisy,
            scope = serviceScope,
            audioTrackSink = pcmSink,
        )
        player = pcmPlayer
        val mediaSession = MediaSession.Builder(this, pcmPlayer as Player)
            .setId(SESSION_ID)
            .build()
        session = mediaSession
        if (!isSessionAdded(mediaSession)) addSession(mediaSession)
        // Keep the media notification up while paused so it can stop playback.
        setShowNotificationForIdlePlayer(SHOW_NOTIFICATION_FOR_IDLE_PLAYER_ALWAYS)
        serviceScope.launch {
            ctrl.isPlaying.collect { playing ->
                // A denied POST_NOTIFICATIONS hides the shade entry. The foreground
                // service still has to be started or the process is killed while idle.
                if (!ForegroundPlayback.promote(playing || ctrl.session != null)) return@collect
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    if (session == null) return@withContext
                    enterForeground()
                    triggerNotificationUpdate()
                }
            }
        }
        // The playhead used to be the only thing that asked for the next sentence.
        // Once the activity is stopped that callback can stall after the first
        // window, so the service keeps the queue fed on its own scope.
        serviceScope.launch {
            while (isActive) {
                delay(1_000)
                withContext(Dispatchers.Main) {
                    val ctrlNow = controller ?: return@withContext
                    if (ctrlNow.isPlaying.value) ctrlNow.keepAhead()
                }
            }
        }
        serviceScope.launch {
            ctrl.currentSentenceIndex.collect { index ->
                val spoken = ctrl.session ?: return@collect
                val id = spoken.bookId ?: return@collect
                val sentence = spoken.sentences.firstOrNull { it.index == index } ?: return@collect
                LivePlace.remember(id, "", sentence.sourceRange.start)
            }
        }
        publish(this)
    }

    /**
     * Media playback stays in the foreground even when the user has denied notifications.
     * The notification is how the system keeps the process, and it can be hidden.
     */
    private fun enterForeground() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Read aloud",
                    NotificationManager.IMPORTANCE_LOW,
                )
                channel.setSound(null, null)
                channel.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                manager.createNotificationChannel(channel)
            }
        }
        val notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(controller?.session?.bookTitle ?: "Read aloud")
            .setContentText(controller?.session?.chapterTitle ?: "Playing")
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onStartCommand(intent: android.content.Intent?, flags: Int, startId: Int): Int {
        return try {
            super.onStartCommand(intent, flags, startId)
        } catch (error: RuntimeException) {
            if (foregroundStartBlocked(error)) {
                Log.w(TAG, "playback service could not enter the foreground", error)
                stopSelf()
                START_NOT_STICKY
            } else {
                throw error
            }
        }
    }

    override fun onTaskRemoved(rootIntent: android.content.Intent?) {
        // Swiping the app away calls player.isPlaying() on this thread.
        // The player was built on the main looper, so the callback is legal.
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        clear(this)
        thermalHandler?.removeCallbacksAndMessages(null)
        thermalHandler = null
        thermalMonitor?.close()
        thermalMonitor = null
        becomingNoisy?.setListening(false)
        releasePlayer()
        audioFocus = null
        becomingNoisy = null
        serviceScope.cancel()
        super.onDestroy()
    }

    /** The player lives on the main looper. These callbacks already run there. */
    private fun releasePlayer() {
        val heldSession = session
        session = null
        player = null
        controller = null
        sink = null
        if (heldSession == null) return
        try {
            heldSession.player.release()
            heldSession.release()
        } catch (error: RuntimeException) {
            Log.w(TAG, "player release", error)
        }
    }

    private val engineLock = Any()
    private var engineKey: String? = null
    private var engineBuild: kotlinx.coroutines.Deferred<SpeechEngine>? = null
    /** playBook bumps this so a prefetch that started earlier cannot load over the new play. */
    private val playGeneration = AtomicInteger(0)
    private val bookLock = Mutex()

    /**
     * One build per voice setting. The prefs collector and [playBook] share it,
     * so a second Play does not hash the lexicon again or close the engine that
     * is about to speak.
     */
    private fun scheduleEngine(state: BundledVoiceState): kotlinx.coroutines.Deferred<SpeechEngine> {
        val key = "${state.useBundled}|${state.copyModel}"
        synchronized(engineLock) {
            val current = engineBuild
            if (current != null && engineKey == key && !current.isCancelled) return current
            val deferred = serviceScope.async(kotlinx.coroutines.Dispatchers.IO) {
                val built = speechEngineFor(state)
                val previous = engineHolder.delegate
                engineHolder.delegate = built
                if (previous !== UnavailableSpeechEngine && previous !== built) previous.close()
                built
            }
            engineKey = key
            engineBuild = deferred
            return deferred
        }
    }

    private suspend fun speechEngineFor(state: BundledVoiceState): SpeechEngine {
        return ReadAloudEngineResolver.resolve(
            useBundledVoice = state.useBundled,
            ownerFactory = {
                OwnerVoiceEngine.fromContext(
                    applicationContext,
                    copyModel = state.copyModel,
                    thermalPolicy = thermalPolicy,
                )
            },
            systemFactory = { SystemTtsEngine(applicationContext) },
            onOwnerInitFailed = { error ->
                Log.w(TAG, "Owner voice init failed; falling back to system TTS", error)
            },
        ).engine
    }

    /**
     * Plays [requests] on the service controller. PCM is written to the AudioTrack sink.
     * The engine is the one already chosen for this process. This does not call
     * [android.speech.tts.TextToSpeech.setEngineByPackageName] or otherwise change the
     * phone's default TTS engine.
     */
    fun transport(): ReadAloudTransport? {
        val ctrl = controller ?: return null
        return ReadAloudTransport(ctrl, engineHolder)
    }

    /**
     * Plays [requests] on the service controller. PCM is written to the AudioTrack sink.
     * System TTS plays itself and is not given a second sentence until the current one ends.
     * This does not call [android.speech.tts.TextToSpeech.setEngineByPackageName].
     */
    suspend fun playBook(
        title: String,
        requests: List<app.ebook.tts.SpeechRequest>,
        voiceKind: app.ebook.tts.ReadAloudVoiceKind,
        chapterTitle: String? = null,
        bookId: String? = null,
        ranges: List<app.ebook.core.model.TextRange>? = null,
        startSentence: Int? = null,
        startChar: Int = 0,
    ): Boolean {
        val generation = playGeneration.incrementAndGet()
        val state = applicationContext.bundledVoicePreferences().state.first()
        scheduleEngine(state).await()
        return bookLock.withLock {
            if (generation != playGeneration.get()) return@withLock false
            val ctrl = controller ?: return@withLock false
            if (startSentence != null) ctrl.armWord(startSentence, startChar)
            val started = BookPlayback.start(
                ctrl,
                BookPlayback.session(title, voiceKind, requests, chapterTitle, bookId, ranges),
            )
            if (!started) Log.w(TAG, "playBook did not start (audio focus denied or empty session)")
            started
        }
    }

    /** Builds the voice engine without speaking. Safe to call when the reader opens. */
    suspend fun warmEngine() {
        val started = System.nanoTime()
        val state = applicationContext.bundledVoicePreferences().state.first()
        scheduleEngine(state).await()
        val rate = (engineHolder.delegate as? app.ebook.tts.OnDevicePcmEngine)?.sampleRateHz ?: 22_050
        sink?.configure(rate)
        Log.i("ReadAloud", "engine warm ${(System.nanoTime() - started) / 1_000_000}ms")
    }

    /**
     * Synthesizes the current chapter into the paused sink so the first Play
     * does not wait on the first clause. Does nothing while audio is already playing.
     */
    suspend fun prepareBook(
        title: String,
        requests: List<app.ebook.tts.SpeechRequest>,
        voiceKind: app.ebook.tts.ReadAloudVoiceKind,
        chapterTitle: String? = null,
        bookId: String? = null,
        ranges: List<app.ebook.core.model.TextRange>? = null,
        startSentence: Int? = null,
        startChar: Int = 0,
    ) {
        val generation = playGeneration.get()
        val state = applicationContext.bundledVoicePreferences().state.first()
        scheduleEngine(state).await()
        bookLock.withLock {
            if (generation != playGeneration.get()) return@withLock
            val ctrl = controller ?: return@withLock
            if (ctrl.isPlaying.value) return@withLock
            val existing = ctrl.session
            val sameText = existing != null &&
                existing.bookId == bookId &&
                bookId != null &&
                samePreparedSpeech(
                    existing.sentences.map { it.request.text },
                    requests.map { it.text },
                )
            if (sameText) {
                // Pausing an EPUB reports a new chapter title for the same words.
                // Reloading here speaks the opening and jumps the view to the top.
                return@withLock
            }
            if (startSentence != null) ctrl.armWord(startSentence, startChar)
            val loaded = BookPlayback.session(title, voiceKind, requests, chapterTitle, bookId, ranges)
            ctrl.load(loaded)
            Log.i("ReadAloud", "prefetch first clause book=$bookId sentences=${requests.size}")
        }
    }

    fun stopBook() {
        controller?.stop()
    }

    companion object {
        private const val TAG = "ReadAloudPlayback"
        const val SESSION_ID = "read-aloud"
        private const val CHANNEL_ID = "read-aloud"
        private const val NOTIFICATION_ID = 41

        @Volatile
        private var instance: ReadAloudPlaybackService? = null
        private val waiters = mutableListOf<kotlinx.coroutines.CompletableDeferred<ReadAloudPlaybackService>>()

        fun connected(): ReadAloudPlaybackService? = instance

        suspend fun connect(context: android.content.Context): ReadAloudPlaybackService {
            instance?.let { return it }
            val waiter = kotlinx.coroutines.CompletableDeferred<ReadAloudPlaybackService>()
            synchronized(waiters) {
                instance?.let { return it }
                waiters += waiter
            }
            return try {
                context.startService(android.content.Intent(context, ReadAloudPlaybackService::class.java))
                waiter.await()
            } catch (error: RuntimeException) {
                synchronized(waiters) { waiters.remove(waiter) }
                if (foregroundStartBlocked(error)) {
                    waiter.completeExceptionally(error)
                }
                throw error
            }
        }

        private fun publish(service: ReadAloudPlaybackService) {
            instance = service
            val pending = synchronized(waiters) { waiters.toList().also { waiters.clear() } }
            pending.forEach { it.complete(service) }
        }

        private fun clear(service: ReadAloudPlaybackService) {
            if (instance === service) instance = null
        }
    }
}

/**
 * Forwards to a replaceable [SpeechEngine]. The service starts with a silent placeholder
 * so the [MediaSession] can exist before the reader attaches a real engine.
 */
/**
 * App-facing entry. Callers outside `:feature:player` use this instead of
 * [ReadAloudPlaybackService], whose Media3 supertype is not on the app classpath.
 */
@OptIn(UnstableApi::class)
object ReadAloudHost {
    fun connected(): ReadAloudTransport? = ReadAloudPlaybackService.connected()?.transport()

    suspend fun connect(context: android.content.Context): ReadAloudTransport {
        val service = ReadAloudPlaybackService.connect(context)
        return service.transport() ?: error("read-aloud service has no controller")
    }

    fun stop() {
        ReadAloudPlaybackService.connected()?.stopBook()
    }

    suspend fun playBook(
        context: android.content.Context,
        title: String,
        requests: List<app.ebook.tts.SpeechRequest>,
        voiceKind: app.ebook.tts.ReadAloudVoiceKind,
        chapterTitle: String? = null,
        bookId: String? = null,
        ranges: List<app.ebook.core.model.TextRange>? = null,
        startSentence: Int? = null,
        startChar: Int = 0,
    ): ReadAloudTransport {
        val service = ReadAloudPlaybackService.connect(context)
        service.playBook(title, requests, voiceKind, chapterTitle, bookId, ranges, startSentence, startChar)
        return service.transport() ?: error("read-aloud service has no controller")
    }

    /** Loads the voice engine off the caller's thread. Does not start playback. */
    suspend fun warm(context: android.content.Context) {
        ReadAloudPlaybackService.connect(context).warmEngine()
    }

    /** Queues the first clause of [requests] while playback stays paused. */
    suspend fun prepareBook(
        context: android.content.Context,
        title: String,
        requests: List<app.ebook.tts.SpeechRequest>,
        voiceKind: app.ebook.tts.ReadAloudVoiceKind,
        chapterTitle: String? = null,
        bookId: String? = null,
        ranges: List<app.ebook.core.model.TextRange>? = null,
        startSentence: Int? = null,
        startChar: Int = 0,
    ) {
        ReadAloudPlaybackService.connect(context).prepareBook(
            title, requests, voiceKind, chapterTitle, bookId, ranges, startSentence, startChar,
        )
    }
}

/** UI-facing controls. State comes from the service controller, not a local playing flag. */
class ReadAloudTransport(
    private val controller: app.ebook.tts.playback.ReadAloudPlaybackController,
    private val engines: SwitchableSpeechEngine,
) {
    val isPlaying = controller.isPlaying
    val sentenceIndex = controller.currentSentenceIndex
    val ended = controller.isEnded
    val speed = controller.playbackSpeed
    val highlight = controller.current
    fun session() = controller.session
    fun voiceLabel(): String {
        val name = engines.delegate.displayName
        return if (name.isBlank() || name == "Unavailable") {
            if (controller.session?.voiceKind == app.ebook.tts.ReadAloudVoiceKind.CLONED) "Narrator (AI cloned voice)" else "Device voice"
        } else {
            name
        }
    }
    fun play() = controller.play()
    fun pause() = controller.pause()
    fun stop() = controller.stop()
    fun next() = controller.seekTo(app.ebook.core.model.SeekTo(controller.currentSentenceIndex.value + 1))
    fun previous() = controller.seekTo(
        app.ebook.core.model.SeekTo((controller.currentSentenceIndex.value - 1).coerceAtLeast(0)),
    )
    fun setSpeed(speed: Float) = controller.setPlaybackSpeed(speed)
    fun seekToWord(sentenceIndex: Int, charOffset: Int) =
        controller.seekTo(app.ebook.core.model.SeekTo(sentenceIndex, charOffset))

    fun seekTo(target: app.ebook.core.model.SeekTo) = controller.seekTo(target)
    fun sentenceCount(): Int = controller.session?.sentences?.size ?: 0
}

class SwitchableSpeechEngine(
    @Volatile var delegate: SpeechEngine = UnavailableSpeechEngine,
) : SpeechEngine {
    override val id get() = delegate.id
    override val displayName get() = delegate.displayName
    override val isSyntheticVoice get() = delegate.isSyntheticVoice
    override val producesPcm get() = delegate.producesPcm
    override suspend fun isAvailable() = delegate.isAvailable()
    override fun speak(request: SpeechRequest) = delegate.speak(request)
    override fun close() = delegate.close()
}

object UnavailableSpeechEngine : SpeechEngine {
    override val id = "unavailable"
    override val displayName = "Unavailable"
    override val isSyntheticVoice = true
    override val producesPcm = true
    override suspend fun isAvailable() = false
    override fun speak(request: SpeechRequest): Flow<SpeechEvent> = flow {
        emit(SpeechEvent.Failed(request.utteranceId, "no speech engine attached"))
    }
    override fun close() = Unit
}
