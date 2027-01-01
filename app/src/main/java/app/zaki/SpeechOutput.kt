package app.zaki

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.io.File
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

internal fun Context.localizedResources(language: String): Resources {
    val config = Configuration(resources.configuration)
    config.setLocale(Locale.forLanguageTag(language))
    return createConfigurationContext(config).resources
}

internal class SpeechOutput(
    private val context: Context,
    private val requests: ExecutorService,
    private val apiKey: () -> String
) {
    private val spoken = Semaphore(0)
    private val rehearsing = Semaphore(1)
    @Volatile private var utteranceFailed = false
    @Volatile private var closed = false
    private var tts = engine {}
    private val prompts by lazy { listOf("ar", "fr").map(::promptLines) }
    private val fixedLines by lazy { prompts.flatten().toSet() }
    @Volatile private var voiceRestsUntil = 0L
    var language = if (Locale.getDefault().language == "fr") "fr" else "ar"

    fun close() {
        closed = true
        spoken.release()
        tts.shutdown()
    }

    fun preparePrompts() {
        if (closed || voiceIsResting() || !rehearsing.tryAcquire()) return
        requests.execute {
            try {
                cacheMissingPrompts()
            } catch (e: Exception) {
                if (!closed) Log.i(TAG, "Voice not complete yet (${e.javaClass.simpleName})")
            } finally {
                rehearsing.release()
            }
        }
    }

    private fun cacheMissingPrompts() {
        val wanted = fixedLines.map(::clip).toSet()
        val directory = File(context.filesDir, "voice")
        directory.mkdirs()
        directory.listFiles().orEmpty().filterNot(wanted::contains).forEach(File::delete)
        prompts.forEach { lines -> cacheTogether(lines.filterNot { clip(it).exists() }) }
    }

    private fun promptLines(locale: String): List<String> {
        val resources = context.localizedResources(locale)
        val frequent = listOf(resources.getString(R.string.ask)) + resources.getStringArray(R.array.playing)
        return (frequent + PROMPTS.map { resources.getString(it) }).flatMap { it.lines() }.filterNot { '%' in it }.distinct()
    }

    private fun cacheTogether(missing: List<String>) {
        var waiting = missing
        var groupSize = PROMPTS_PER_REQUEST
        while (waiting.isNotEmpty() && !closed) {
            val group = waiting.take(groupSize)
            val takes = recordTogether(group)
            if (takes == null) groupSize = 1 else {
                group.zip(takes).forEach { (line, wav) -> save(line, wav) }
                waiting = waiting.drop(group.size)
            }
            Thread.sleep(PROMPT_INTERVAL_MS)
        }
    }

    private fun recordTogether(lines: List<String>): List<ByteArray>? {
        val recording = restIfRefused { voice(lines.joinToString(SENTENCE_BREAK), apiKey(), VOICES.asReversed(), PROMPTS_PATIENCE_MS) }
        val (samples, rate) = openWav(recording)
        return splitAtPauses(samples, rate, lines.map { it.count(Char::isLetter) })?.map { toWav(it, rate) }
    }

    private fun save(line: String, wav: ByteArray) {
        val temporary = File(context.cacheDir, "voice.part")
        temporary.writeBytes(wav)
        temporary.renameTo(clip(line))
    }

    private fun clip(line: String) = File(context.filesDir, "voice/${(VOICE + STYLE + line).hashCode()}.wav")

    private fun engine(started: (Int) -> Unit) = TextToSpeech(context) { started(it) }.apply {
        setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) = spoken.release()
            @Suppress("OVERRIDE_DEPRECATION")
            override fun onError(id: String?) { utteranceFailed = true; spoken.release() }
        })
    }

    fun say(text: String) {
        if (closed) return
        val lines = text.split("\n").map { line ->
            val file = clip(line)
            val pending = if (file.exists() || line in fixedLines || voiceIsResting()) null else requests.submit(Callable { restIfRefused { voice(line, apiKey()) } })
            line to { pending?.get(8, TimeUnit.SECONDS) ?: file.readBytes() }
        }
        for ((line, loadAudio) in lines) {
            val wav = runCatching(loadAudio).onFailure { if (it is InterruptedException) throw it }.getOrNull()
            if (closed) return
            if (wav == null) sayOffline(line) else {
                val (samples, sampleRate) = openWav(wav)
                playAudio(samples, sampleRate)
            }
        }
    }

    private fun voiceIsResting() = SystemClock.elapsedRealtime() < voiceRestsUntil

    private fun restIfRefused(request: () -> ByteArray): ByteArray = try {
        request()
    } catch (e: NoSuchElementException) {
        voiceRestsUntil = SystemClock.elapsedRealtime() + VOICE_REST_MS
        throw e
    }

    private fun sayOffline(text: String) {
        if (speak(text) || closed) return
        tts.shutdown()
        val restarted = CountDownLatch(1)
        tts = engine { restarted.countDown() }
        restarted.await(10, TimeUnit.SECONDS)
        if (speak(text) || closed) return
        Log.w(TAG, "No $language voice is installed for text-to-speech")
        chime(659.25, 659.25)
    }

    private fun speak(text: String): Boolean {
        utteranceFailed = false
        spoken.drainPermits()
        if (tts.setLanguage(Locale.forLanguageTag(language)) < TextToSpeech.LANG_AVAILABLE) return false
        tts.useMaleVoice()
        val sent = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, TAG) == TextToSpeech.SUCCESS
        if (!sent) return false
        if (!spoken.tryAcquire(45, TimeUnit.SECONDS)) {
            tts.stop()
            return false
        }
        return !closed && !utteranceFailed
    }

    private fun TextToSpeech.useMaleVoice() {
        val installed = voices.orEmpty().filterNot { TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED in it.features }.associateBy { it.name }
        val male = MALE_VOICES.getValue(this@SpeechOutput.language).firstNotNullOfOrNull(installed::get)
        val selected = male != null && setVoice(male) == TextToSpeech.SUCCESS
        setPitch(if (selected) 1f else LOWERED_PITCH)
    }

    private companion object {
        const val TAG = "zaki"
        const val PROMPT_INTERVAL_MS = 21_000L
        const val PROMPTS_PER_REQUEST = 7
        const val PROMPTS_PATIENCE_MS = 60_000
        const val SENTENCE_BREAK = "\n<long pause>\n"
        const val VOICE_REST_MS = 10 * 60_000L
        const val LOWERED_PITCH = 0.72f
        val MALE_VOICES = mapOf("ar" to listOf("ar-xa-x-ard-local", "ar-xa-x-are-local"), "fr" to listOf("fr-fr-x-frb-local", "fr-fr-x-frd-local"))
        private val PROMPTS = listOf(R.string.unclear, R.string.suggest, R.string.not_found, R.string.failed,
            R.string.done, R.string.cut, R.string.back, R.string.unverified, R.string.no_history, R.string.confirm_last,
            R.string.no_history_end, R.string.stop_unknown, R.string.launch_failed, R.string.quota, R.string.api_rejected, R.string.search_key,
            R.string.turned_off)
    }
}
