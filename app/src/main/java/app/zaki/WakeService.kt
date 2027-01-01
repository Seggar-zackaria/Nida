package app.zaki

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Resources
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.PowerManager
import android.util.Log
import android.widget.RemoteViews
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.concurrent.thread

class WakeService : Service() {
    @Volatile private var running = true
    @Volatile private var manual = false
    @Volatile private var turnedOffBy = 0
    private var worker: Thread? = null
    private val speech by lazy { SpeechOutput(this, requests) { key(GEMINI) } }
    private val room = Room { loudness = it }
    private val requests = Executors.newCachedThreadPool()
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private val network by lazy { getSystemService(ConnectivityManager::class.java) }
    private val youtube by lazy { YouTube(this) }
    private val video = Following()
    private var pendingVideoId: String? = null
    private var remainingPlaybackChecks = 0
    private var batteryPolls = 0
    private var networkPolls = 0
    private var warnedAt = 100
    private lateinit var wakeLock: PowerManager.WakeLock

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        wakeLock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "zaki:listen").apply {
            setReferenceCounted(false)
        }
        speech.preparePrompts()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent.action == OFF) {
            turnOff(startId)
            return START_NOT_STICKY
        }
        showNotification()
        if (intent.action == TALK) manual = true
        if (worker == null || !running) startWorker()
        return START_STICKY
    }

    private fun showNotification() {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(TAG, getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW))
        val off = PendingIntent.getService(this, 0, Intent(this, WakeService::class.java).setAction(OFF),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT)
        val call = getString(R.string.waiting, wakeName)
        val card = RemoteViews(packageName, R.layout.notification).apply {
            setTextViewText(R.id.call, call)
            setTextViewText(R.id.turn_off_label, getString(R.string.turn_off))
            setOnClickPendingIntent(R.id.turn_off, off)
        }
        startForeground(1, Notification.Builder(this, TAG)
            .setSmallIcon(R.drawable.nida).setColor(getColor(R.color.blue_900)).setColorized(true)
            .setContentTitle(call).setStyle(Notification.DecoratedCustomViewStyle()).setCustomBigContentView(card).build())
    }

    private fun startWorker() {
        running = true
        turnedOffBy = 0
        wakeLock.acquire(60 * 60_000L)
        scheduleUpdates(this)
        val previous = worker
        previous?.interrupt()
        worker = thread(name = TAG) {
            previous?.join()
            runListener()
        }
    }

    private fun turnOff(startId: Int) {
        listeningDisabled = true
        turnedOffBy = startId
        running = false
        worker?.interrupt()
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun sayFarewell() {
        Thread.interrupted()
        status = R.string.inactive
        try {
            speech.say(message(R.string.turned_off))
        } catch (failure: Exception) {
            Log.w(TAG, "Farewell failed (${failure.javaClass.simpleName})")
        } finally {
            stopSelfResult(turnedOffBy)
        }
    }

    private fun runListener() {
        val wake = WakeWord(assets, room, wakePhones)
        try {
            while (running) {
                try {
                    listen(wake)
                } catch (failure: Exception) {
                    if (!running) break
                    status = R.string.mic_failed
                    Log.w(TAG, "Listening failed (${failure.javaClass.simpleName})")
                    Thread.sleep(2000)
                }
            }
        } catch (_: InterruptedException) {
        } finally {
            wake.release()
        }
        if (turnedOffBy != 0) sayFarewell()
    }

    override fun onDestroy() {
        running = false
        status = R.string.inactive
        speech.close()
        requests.shutdownNow()
        if (wakeLock.isHeld) wakeLock.release()
        super.onDestroy()
    }

    @Suppress("MissingPermission")
    private fun openMicrophone() = AudioRecord.Builder()
        .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
        .setPrivacySensitive(false)
        .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
        .setBufferSizeInBytes(RATE * 2)
        .build()

    private fun listen(wake: WakeWord) {
        val recorder = openMicrophone()
        try {
            recorder.startRecording()
            val buffer = ShortArray(CHUNK)
            var chunks = 0
            val history = Overlap()
            while (running) {
                status = R.string.waiting
                val current = wakePhones
                if (current != wake.learned) {
                    wake.learned = current
                    history.clear()
                }
                val n = recorder.fill(buffer)
                history.keep(buffer, n)
                if (manual || wake.heard(buffer, n) != null) {
                    val touched = manual
                    manual = false
                    answer(recorder, buffer, if (touched) emptyList() else history.take(), if (touched) 2 else wake.quietChunks)
                    history.clear()
                    if (running) recorder.startRecording()
                } else if (++chunks % 20 == 0) news()?.let {
                    recorder.stop()
                    history.clear()
                    tell(it)
                    if (running) recorder.startRecording()
                }
            }
        } finally {
            recorder.release()
        }
    }

    private fun news(): String? {
        if (remainingPlaybackChecks > 0) {
            if (youtube.started(pendingVideoId)) remainingPlaybackChecks = 0
            else if (--remainingPlaybackChecks == 0) return message(R.string.unverified)
        }
        when (video.look(youtube.observe(), ::online)) {
            Following.News.CUT -> return message(R.string.cut)
            Following.News.BACK -> return message(R.string.back)
            null -> {}
        }
        if (++batteryPolls % 30 != 0) return null
        if (running) wakeLock.acquire(60 * 60_000L)
        val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) * 100 / battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0) warnedAt = 100
        else if (level <= minOf(20, warnedAt - 5)) {
            warnedAt = level
            return text { getString(R.string.battery, level) }
        }
        return null
    }

    private fun online(): Boolean {
        val active = network.activeNetwork ?: return false
        val works = network.getNetworkCapabilities(active)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        if (++networkPolls % 8 == 0) network.reportNetworkConnectivity(active, !works)
        return works
    }

    private fun tell(news: String) {
        val lease = TransientFocus()
        try {
            say(news)
        } finally {
            lease.release()
        }
    }

    private fun answer(recorder: AudioRecord, buffer: ShortArray, overlap: List<ShortArray>, quietChunks: Int) {
        requests.execute(::warmUp)
        remainingPlaybackChecks = 0
        val focus = TransientFocus()
        try {
            val end = Endpointer(room, initialQuiet = 10, ignore = 3, hush = quietChunks) {
                thread { chime(523.25, 659.25, 783.99) }
            }
            val first = hear(recorder, buffer, emptyList(), Capture(end, overlap))
                ?: prompt(message(R.string.ask), recorder, buffer, emptyList())
            VoiceSession(focus).run(first) { question, choices ->
                prompt(question, recorder, buffer, choices)
            }
        } catch (failure: Exception) {
            if (running) reportFailure(failure)
        } finally {
            focus.release()
            if (running) speech.preparePrompts()
        }
    }

    private inner class TransientFocus {
        private val request = focus(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        private var held = audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED

        fun release() {
            if (held) audio.abandonAudioFocusRequest(request)
            held = false
        }
    }

    private inner class VoiceSession(private val focusLease: TransientFocus) {
        private val turns = Conversation()
        private var offered = emptyList<Video>()
        private var pendingConfirmation: String? = null

        fun run(first: Future<Answer>?, followUp: (String, List<Video>) -> Future<Answer>?) {
            var reply = first
            while (running && reply != null && turns.nextTurn()) {
                status = R.string.thinking
                val answer = reply.get()
                if (!running) return
                if (answer.action != "none") speech.language = answer.language
                val question = handle(answer) ?: return
                if (!turns.canAsk) return say(message(R.string.done))
                reply = followUp(question, offered)
            }
        }

        private fun handle(answer: Answer): String? {
            val candidate = pendingConfirmation
            pendingConfirmation = null
            when (answer.action) {
                "stop" -> pauseVideo()
                "open" -> {
                    offered = emptyList()
                    return if (openYouTube()) message(R.string.ask) else null
                }
                "continue", "restart" -> return resumeVideo(answer)
                "yes" -> {
                    if (candidate == null) return sayGoodbye()
                    focusLease.release()
                    playVideo(candidate, 0)
                }
                "play", "suggest", "choose" -> return selectVideo(answer)
                "louder", "quieter" -> adjustVolume(answer.action == "louder")
                else -> return repair(R.string.unclear)
            }
            return null
        }

        private fun repair(question: Int): String? =
            if (turns.allowRepair()) message(question) else sayGoodbye()

        private fun sayGoodbye(): String? {
            say(message(R.string.done))
            return null
        }

        private fun pauseVideo() {
            val permanent = focus(AudioManager.AUDIOFOCUS_GAIN)
            audio.requestAudioFocus(permanent)
            val sent = try {
                focusLease.release()
                youtube.pause()
            } finally {
                audio.abandonAudioFocusRequest(permanent)
            }
            if (!sent) say(message(R.string.stop_unknown))
        }

        private fun resumeVideo(answer: Answer): String? {
            val restart = answer.action == "restart"
            if (answer.openFirst && !openYouTube()) return null
            focusLease.release()
            if (youtube.resumeSession(restart)) {
                schedulePlaybackCheck(null)
                return null
            }
            val plan = youtube.fallback(restart)
            if (plan is ResumePlan.Bookmark) {
                playVideo(plan.id, plan.seconds)
                return null
            }
            if (!turns.allowRepair()) {
                say(message(R.string.no_history_end))
                return null
            }
            pendingConfirmation = (plan as? ResumePlan.Confirm)?.id
            return message(if (pendingConfirmation == null) R.string.no_history else R.string.confirm_last)
        }

        private fun selectVideo(answer: Answer): String? {
            val searchKey = key(YOUTUBE)
            if (answer.action != "choose" && searchKey.isEmpty()) {
                say(message(R.string.search_key))
                return null
            }
            val results = when (answer.action) {
                "choose" -> listOfNotNull(offered.getOrNull(answer.choice - 1))
                "suggest" -> suggestions(answer.query, searchKey)
                else -> search(answer.query, 1, searchKey)
            }
            if (!running) return null
            if (results.isEmpty()) {
                offered = emptyList()
                return repair(R.string.not_found)
            }
            if (answer.action == "suggest") {
                offered = results
                return text {
                    val choices = getStringArray(R.array.ordinals).zip(results)
                        .joinToString("\n") { (ordinal, video) -> "$ordinal: ${video.title}" }
                    getString(R.string.suggest, choices)
                }
            }
            val selected = results.first()
            val introduction = text { getStringArray(R.array.playing).random() }
            say("$introduction\n${selected.title}")
            focusLease.release()
            playVideo(selected.id, 0)
            return null
        }
    }

    private fun suggestions(subject: String, searchKey: String): List<Video> {
        val topic = subject.ifEmpty { text { getStringArray(R.array.topics).random() } }
        val found = search(topic, 15, searchKey)
        val offer = if (subject.isEmpty()) found.sortedBy { it.id in suggestedVideos } else found
        return offer.take(3).also { chosen -> suggestedVideos += chosen.map { it.id } }
    }

    private fun reportFailure(failure: Exception) {
        Log.w(TAG, "Voice request failed (${failure.javaClass.simpleName})")
        val apiError = generateSequence<Throwable>(failure) { it.cause }.filterIsInstance<ApiFailure>().firstOrNull()
        val reason = when (apiError?.status) {
            400, 401, 403, 404 -> R.string.api_rejected
            429 -> R.string.quota
            else -> R.string.failed
        }
        say(message(reason))
    }

    private fun adjustVolume(louder: Boolean) {
        val stream = AudioManager.STREAM_MUSIC
        val maximum = audio.getStreamMaxVolume(stream)
        val current = audio.getStreamVolume(stream)
        val step = maximum / 5
        val next = if (louder) minOf(current + step, maximum) else maxOf(current - step, minOf(current, step))
        audio.setStreamVolume(stream, next, 0)
        if (louder) chime(659.25, 783.99) else chime(783.99, 659.25)
    }

    private fun openYouTube(id: String? = null, seconds: Int = 0): Boolean {
        if (!running) return false
        status = R.string.opening
        val sent = youtube.launch(id, seconds)
        if (!sent) say(message(R.string.launch_failed))
        return sent
    }

    private fun playVideo(id: String, seconds: Int) {
        if (openYouTube(id, seconds)) schedulePlaybackCheck(id)
    }

    private fun schedulePlaybackCheck(id: String?) {
        pendingVideoId = id
        remainingPlaybackChecks = if (youtube.hasAccess) 8 else 0
    }

    private fun focus(gain: Int) = AudioFocusRequest.Builder(gain)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()).build()

    private fun prompt(message: String, recorder: AudioRecord, buffer: ShortArray, offered: List<Video>): Future<Answer>? {
        say(message)
        return hear(recorder, buffer, offered, Capture(Endpointer(room, ignore = 3)))
    }

    private fun hear(recorder: AudioRecord, buffer: ShortArray, offered: List<Video>, capture: Capture): Future<Answer>? {
        var early: Pair<Int, Future<Answer>>? = null
        val speech = record(recorder, buffer, capture) { early = capture.voiced to request(it, offered) } ?: return null
        thread { chime(783.99) }
        return early?.takeIf { (voiced, _) -> voiced == capture.voiced }?.second ?: request(speech, offered)
    }

    private fun request(speech: ByteArray, offered: List<Video>): Future<Answer> = requests.submit(Callable {
        requests.invokeAny(MODELS.map { Callable { understand(speech, offered, key(GEMINI), it, wakeName) } })
    })

    private fun record(recorder: AudioRecord, buffer: ShortArray, capture: Capture, pause: (ByteArray) -> Unit = {}): ByteArray? {
        if (!running) return null
        status = R.string.listening
        if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) recorder.startRecording()
        try {
            do {
                val done = capture.add(buffer, recorder.fill(buffer))
                if (capture.paused) capture.speech()?.let(pause)
            } while (running && !done)
        } finally {
            recorder.stop()
        }
        return if (running) capture.speech() else null
    }

    private fun AudioRecord.fill(buffer: ShortArray): Int =
        read(buffer, 0, buffer.size).also { check(it > 0) { "Microphone read returned $it" } }

    private fun <T> text(read: Resources.() -> T) = localizedResources(speech.language).read()

    private fun message(id: Int) = text { getString(id) }

    private fun say(message: String) {
        if (!running) return
        status = R.string.speaking
        speech.say(message)
    }

    companion object {
        private const val TAG = "zaki"
        const val TALK = "talk"
        private const val OFF = "off"

        @Volatile var status = R.string.inactive
            private set
        @Volatile var loudness = 1.0
            private set
    }
}
