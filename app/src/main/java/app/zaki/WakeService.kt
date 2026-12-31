package app.zaki

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.res.Configuration
import android.content.res.Resources
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Waits for the wake name, talks with the listener, opens the video. Everything happens on one worker thread. */
class WakeService : Service() {
    @Volatile private var running = true
    @Volatile private var manual = false
    @Volatile private var renaming = false
    private var worker: Thread? = null
    private var language = if (Locale.getDefault().language == "fr") "fr" else "ar" // then follows the listener
    private val room = Room()
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private val network by lazy { getSystemService(ConnectivityManager::class.java) }
    private val spoken = Semaphore(0)
    @Volatile private var utteranceFailed = false
    private val youtube by lazy { YouTube(this) }
    private val video = Following()
    private var looks = 0
    private var checks = 0
    private var warnedAt = 100
    private lateinit var tts: TextToSpeech
    private lateinit var wakeLock: PowerManager.WakeLock

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        wakeLock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "zaki:listen").apply {
            setReferenceCounted(false)
        }
        tts = voice {}
    }

    private fun voice(ready: () -> Unit) = TextToSpeech(this) { ready() }.apply {
        setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) = spoken.release()
            @Suppress("OVERRIDE_DEPRECATION")
            override fun onError(id: String?) { utteranceFailed = true; spoken.release() }
        })
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) { // Restarted by the system: only a visible activity may start the microphone.
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            stopSelf()
            return START_NOT_STICKY
        }
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(TAG, getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW))
        startForeground(1, Notification.Builder(this, TAG)
            .setSmallIcon(R.drawable.nida).setContentTitle(getString(R.string.app_name)).build())
        if (intent.action == TALK) manual = true
        if (intent.action == RENAME) renaming = true
        if (worker == null) {
            wakeLock.acquire(60 * 60_000L)
            scheduleUpdates(this)
            worker = thread(name = TAG) {
                val wake = WakeWord(assets, room, settings.getString(NAME, "")!!)
                while (running) try {
                    listen(wake)
                } catch (e: Exception) { // Nobody can see a crash dialog: log, wait, listen again.
                    status = R.string.mic_failed
                    Log.w(TAG, "Listening failed (${e.javaClass.simpleName})")
                    if (running) Thread.sleep(2000)
                }
                wake.release()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        status = R.string.inactive
        spoken.release()
        tts.shutdown()
        if (wakeLock.isHeld) wakeLock.release()
        super.onDestroy()
    }

    @Suppress("MissingPermission") // MainActivity starts this service only once the microphone is granted.
    private fun listen(wake: WakeWord) {
        val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, RATE * 2)
        val echo = runCatching {
            if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(rec.audioSessionId) else null
        }.getOrNull()
        try {
            runCatching { echo?.enabled = true } // Helps hear the name over the video's own sound.
            rec.startRecording()
            val buf = ShortArray(CHUNK)
            var chunks = 0
            val history = Overlap()
            while (running) {
                status = R.string.waiting
                val current = settings.getString(NAME, "").orEmpty()
                if (current != wake.learned) {
                    wake.learned = current
                    history.take()
                }
                val n = rec.fill(buf)
                history.keep(buf, n)
                if (manual || renaming || wake.heard(buf, n) != null) {
                    if (renaming) {
                        rec.stop()
                        status = R.string.learn
                        rename(rec, buf, wake)
                    } else {
                        val prefix = if (manual) emptyList() else history.take()
                        manual = false
                        answer(rec, buf, prefix)
                    }
                    history.take()
                    if (running) rec.startRecording()
                } else if (++chunks % 20 == 0) news()?.let {
                    rec.stop()
                    history.take()
                    tell(it)
                    if (running) rec.startRecording()
                }
            }
        } finally {
            echo?.release()
            rec.release()
        }
    }

    /** Every two seconds between conversations: something he cannot see, if there is any. */
    private fun news(): String? {
        when (video.look(youtube.observe(), ::online)) {
            Following.News.CUT -> return text { getString(R.string.cut) }
            Following.News.BACK -> return text { getString(R.string.back) }
            null -> {}
        }
        if (++looks % 30 != 0) return null
        if (running) wakeLock.acquire(60 * 60_000L)
        val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) * 100 / battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0) warnedAt = 100
        else if (level <= minOf(20, warnedAt - 5)) { // at 20, 15, 10 and 5
            warnedAt = level
            return text { getString(R.string.battery, level) }
        }
        return null
    }

    private fun online(): Boolean {
        val active = network.activeNetwork ?: return false
        val works = network.getNetworkCapabilities(active)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        // Wi-Fi often stays up when the internet behind it is gone: have Android check now, not minutes later.
        if (++checks % 8 == 0) network.reportNetworkConnectivity(active, !works)
        return works
    }

    private fun tell(news: String) {
        val pause = focus(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        audio.requestAudioFocus(pause)
        say(news)
        audio.abandonAudioFocusRequest(pause)
    }

    /** Learns a new wake name from his own voice. The old one stays unless the new one works when he tries it. */
    private fun rename(rec: AudioRecord, buf: ShortArray, wake: WakeWord) {
        val old = wake.learned
        var works = false
        try {
            val takes = ArrayList<ShortArray>()
            for (question in intArrayOf(R.string.name_new, R.string.name_again, R.string.name_again))
                takes += ask(question, rec, buf) ?: break
            if (takes.size == 3) {
                say(text { getString(R.string.name_wait) })
                val ordinary = ordinarySpeech()
                works = ordinary.isNotEmpty() && wake.learn(takes, ordinary) &&
                    (1..2).any { ask(R.string.name_check, rec, buf)?.let(wake::names).orEmpty().isNotEmpty() }
            }
        } finally {
            renaming = false
            if (works) settings.edit().putString(NAME, wake.learned)
                .putString(WakeNames.LABEL, if (wake.learned.isEmpty()) WakeNames.DEFAULT else WakeNames.CUSTOM).apply()
            else wake.learned = old
        }
        say(text { getString(if (works) R.string.name_done else R.string.name_failed) })
    }

    private fun ask(question: Int, rec: AudioRecord, buf: ShortArray): ShortArray? {
        say(text { getString(question) })
        val pcm = record(rec, buf) ?: return null
        chime(783.99)
        return ShortArray(pcm.size / 2).also { ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it) }
    }

    /** The tablet's own voices reading ordinary sentences, unheard: a good name must not wake up on them. */
    private fun ordinarySpeech(): List<ShortArray> {
        return tts.voices.orEmpty().filter {
            it.locale.language in setOf("ar", "fr") && !it.isNetworkConnectionRequired && !it.name.endsWith("-language") &&
                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features
        }.sortedByDescending { it.name }.groupBy { it.locale.language }.flatMap { it.value.take(2) }.mapNotNull { // more is slow
            val file = File(cacheDir, "${it.name}.wav")
            spoken.drainPermits()
            tts.voice = it
            tts.synthesizeToFile(text(it.locale.language) { getString(R.string.ordinary) }, null, file, TAG)
            val done = spoken.tryAcquire(3, TimeUnit.MINUTES) && file.length() > 1000
            (if (done) readWav(file.readBytes()) else null).also { file.delete() }
        }
    }

    private fun answer(rec: AudioRecord, buf: ShortArray, overlap: List<ShortArray>) {
        val pause = focus(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        var held = audio.requestAudioFocus(pause) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        fun release() {
            if (held) audio.abandonAudioFocusRequest(pause)
            held = false
        }
        try {
            // Capture through the wake event. No synthesized speech or tones while the mic is open.
            status = R.string.listening
            var speech = if (overlap.isEmpty()) null else record(rec, buf, overlap)
            if (speech == null) {
                chime(523.25, 659.25, 783.99)
                speech = prompt(text { getString(R.string.ask) }, rec, buf)
            }
            val turns = Conversation()
            var offered = emptyList<Video>()
            var confirm: String? = null
            while (running && speech != null && turns.nextTurn()) {
                status = R.string.thinking
                chime(783.99)
                val answer = understand(speech, offered, key(GEMINI))
                if (!running) return
                if (answer.action != "none") language = answer.language
                val candidate = confirm
                confirm = null
                var question: String? = null
                when (answer.action) {
                    "stop" -> {
                        // A permanent focus change prevents the transient pause from auto-resuming.
                        val stop = focus(AudioManager.AUDIOFOCUS_GAIN)
                        audio.requestAudioFocus(stop)
                        release()
                        val sent = youtube.pause()
                        audio.abandonAudioFocusRequest(stop)
                        if (!sent) say(text { getString(R.string.stop_unknown) })
                        return
                    }
                    "open" -> {
                        status = R.string.opening
                        if (!youtube.launch()) return say(text { getString(R.string.launch_failed) })
                        offered = emptyList()
                        question = text { getString(R.string.ask) }
                    }
                    "continue", "restart" -> {
                        val restart = answer.action == "restart"
                        if (answer.openFirst && !youtube.launch())
                            return say(text { getString(R.string.launch_failed) })
                        release()
                        if (youtube.resumeSession(restart)) {
                            checkPlayback(null)
                            return
                        }
                        val fallback = youtube.fallback(restart)
                        if (fallback is ResumePlan.Bookmark) return play(fallback.id, fallback.seconds)
                        if (!turns.allowRepair()) return say(text { getString(R.string.no_history_end) })
                        confirm = (fallback as? ResumePlan.Confirm)?.id
                        question = text { getString(if (confirm == null) R.string.no_history else R.string.confirm_last) }
                    }
                    "yes" -> if (candidate != null) {
                        release()
                        play(candidate, 0)
                        return
                    }
                    "play", "suggest", "choose" -> {
                        val choice = offered.getOrNull(answer.choice - 1)
                        if (answer.action != "choose" && key(YOUTUBE).isEmpty())
                            return say(text { getString(R.string.search_key) })
                        val results = when (answer.action) {
                            "choose" -> listOfNotNull(choice)
                            "suggest" -> search(answer.query, 3, key(YOUTUBE))
                            else -> search(answer.query, 1, key(YOUTUBE))
                        }
                        if (!running) return
                        if (results.isEmpty()) {
                            offered = emptyList()
                            if (turns.allowRepair()) question = text { getString(R.string.not_found) }
                        } else if (answer.action == "suggest") {
                            offered = results
                            question = text { getString(R.string.suggest, getStringArray(R.array.ordinals).zip(results)
                                .joinToString(". ") { (nth, video) -> "$nth: ${video.title}" }) }
                        } else {
                            val selected = results.first()
                            say(text { getString(R.string.request_video, selected.title) })
                            release()
                            play(selected.id, 0)
                            return
                        }
                    }
                    "louder", "quieter" -> {
                        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                        val now = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                        val up = answer.action == "louder"
                        audio.setStreamVolume(AudioManager.STREAM_MUSIC, if (up) minOf(now + max / 5, max)
                            else maxOf(now - max / 5, minOf(now, max / 5)), 0)
                        if (up) chime(659.25, 783.99) else chime(783.99, 659.25)
                        return
                    }
                    else -> if (turns.allowRepair()) question = text { getString(R.string.unclear) }
                }
                if (question == null || !turns.canAsk) return say(text { getString(R.string.done) })
                speech = prompt(question, rec, buf)
            }
        } catch (e: Exception) {
            if (!running) return
            Log.w(TAG, "Voice request failed (${e.javaClass.simpleName})")
            val message = when ((e as? ApiFailure)?.status) {
                400, 401, 403, 404 -> R.string.api_rejected
                429 -> R.string.quota
                else -> R.string.failed
            }
            say(text { getString(message) })
        } finally {
            release()
        }
    }

    private fun play(id: String, at: Int) {
        if (!running) return
        status = R.string.opening
        if (!youtube.launch(id, at)) return say(text { getString(R.string.launch_failed) })
        checkPlayback(id)
    }

    private fun checkPlayback(id: String?) {
        if (!youtube.verify(id) && running) say(text { getString(R.string.unverified) })
    }

    private fun focus(gain: Int) = AudioFocusRequest.Builder(gain)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()).build()

    private fun prompt(message: String, rec: AudioRecord, buf: ShortArray): ByteArray? {
        say(message)
        return record(rec, buf)
    }

    private fun record(rec: AudioRecord, buf: ShortArray, overlap: List<ShortArray> = emptyList()): ByteArray? {
        if (!running) return null
        status = R.string.listening
        val capture = Capture(room, overlap)
        if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) rec.startRecording()
        try {
            while (running && !capture.add(buf, rec.fill(buf))) { /* read through the end of speech */ }
        } finally {
            rec.stop()
        }
        return if (running) capture.speech() else null
    }

    private fun AudioRecord.fill(buf: ShortArray): Int =
        read(buf, 0, buf.size).also { check(it > 0) { "Microphone read returned $it" } }

    /** Reads a string in the listener's language, whatever the tablet's own language is. */
    private fun text(language: String = this.language, read: Resources.() -> String): String = createConfigurationContext(
        Configuration(resources.configuration).apply { setLocale(Locale.forLanguageTag(language)) }).resources.read()

    private fun say(text: String) {
        if (!running) return
        status = R.string.speaking
        if (speak(text) || !running) return
        tts.shutdown() // the speech app was updated or died, and Android does not reconnect
        val ready = CountDownLatch(1)
        tts = voice(ready::countDown)
        ready.await(10, TimeUnit.SECONDS)
        if (speak(text) || !running) return
        Log.w(TAG, "No $language voice is installed for text-to-speech")
        chime(659.25, 659.25)
    }

    private fun speak(text: String): Boolean {
        utteranceFailed = false
        spoken.drainPermits()
        if (tts.setLanguage(Locale.forLanguageTag(language)) < TextToSpeech.LANG_AVAILABLE ||
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, TAG) != TextToSpeech.SUCCESS) return false
        if (!spoken.tryAcquire(45, TimeUnit.SECONDS)) {
            tts.stop()
            return false
        }
        Thread.sleep(300) // let the speaker and room settle before starting another recording
        return running && !utteranceFailed
    }

    companion object {
        private const val TAG = "zaki"
        const val TALK = "talk"
        const val RENAME = "rename"
        const val NAME = "name"
        const val GEMINI = "gemini"
        const val YOUTUBE = "youtube"
        val Context.settings: SharedPreferences get() = getSharedPreferences("zaki", MODE_PRIVATE)

        @Volatile var status = R.string.inactive
            private set
        fun Context.key(name: String) = settings.getString(name, "").orEmpty()
    }
}
