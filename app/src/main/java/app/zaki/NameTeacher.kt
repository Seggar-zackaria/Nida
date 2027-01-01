package app.zaki

import android.content.Context
import android.icu.text.Transliterator
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

internal class NameTeacher(private val context: Context) {
    private val recorded = Semaphore(0)
    private val ordinarySpeech = File(context.cacheDir, "ordinary")
    @Volatile private var awaited = ""

    fun learn(name: String): String? = synchronized(NameTeacher::class.java) {
        val wake = WakeWord(context.assets, Room())
        try {
            val (takes, ordinary) = listenToVoices(name)
            if (wake.learn(Pronunciation.variants(name), takes, ordinary)) wake.learned else null
        } finally {
            wake.release()
        }
    }

    private fun listenToVoices(name: String): Pair<List<ShortArray>, List<ShortArray>> {
        val ready = CountDownLatch(1)
        val tts = TextToSpeech(context) { ready.countDown() }
        try {
            ready.await(10, TimeUnit.SECONDS)
            tts.setOnUtteranceProgressListener(completion)
            val takes = ArrayList<ShortArray>()
            val ordinary = ArrayList<ShortArray>()
            for ((language, speakers) in tts.installedVoices().groupBy { it.locale.language }) {
                val paragraphs = ordinaryParagraphs(language, speakers.size)
                speakers.forEachIndexed { index, speaker ->
                    spokenForm(name, language)?.let { tts.record(it, speaker) }?.let { takes += readWav(it) }
                    tts.recordOnce(paragraphs[index], speaker)?.let(ordinary::add)
                }
            }
            return takes to ordinary
        } finally {
            tts.shutdown()
        }
    }

    private fun TextToSpeech.installedVoices() = voices.orEmpty().filter {
        it.locale.language in setOf("ar", "fr") && !it.isNetworkConnectionRequired && !it.name.endsWith("-language") &&
            TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features
    }.sortedBy { it.name }

    private fun spokenForm(name: String, language: String) = when {
        name.none { it in '\u0600'..'\u06ff' } -> if (language == "ar") Transliterator.getInstance("Latin-Arabic").transliterate(name) else name
        language == "ar" -> name
        else -> null
    }

    private fun ordinaryParagraphs(language: String, count: Int): List<String> {
        val resources = context.localizedResources(language)
        val sentences = resources.getString(R.string.ordinary).split(Regex("(?<=[.?؟]) ")) + ORDINARY_LINES.flatMap { resources.getString(it).lines() }
        return List(count) { reader -> sentences.filterIndexed { index, _ -> index % count == reader }.joinToString(" ") }
    }

    private fun TextToSpeech.recordOnce(text: String, speaker: Voice): ShortArray? {
        ordinarySpeech.mkdirs()
        val kept = File(ordinarySpeech, "${(speaker.name + text).hashCode()}.wav")
        if (!kept.exists()) kept.writeBytes(record(text, speaker) ?: return null)
        return readWav(kept.readBytes())
    }

    private fun TextToSpeech.record(text: String, speaker: Voice): ByteArray? {
        val recording = File.createTempFile("voice", ".wav", context.cacheDir)
        try {
            voice = speaker
            recorded.drainPermits()
            awaited = recording.name
            if (synthesizeToFile(text, null, recording, awaited) != TextToSpeech.SUCCESS) return null
            val finished = recorded.tryAcquire(1, TimeUnit.MINUTES) && recording.length() > SHORTEST_RECORDING
            return if (finished) recording.readBytes() else null
        } finally {
            recording.delete()
        }
    }

    private val completion = object : UtteranceProgressListener() {
        override fun onStart(id: String?) {}
        override fun onDone(id: String?) = finish(id)
        @Suppress("OVERRIDE_DEPRECATION")
        override fun onError(id: String?) = finish(id)
        private fun finish(id: String?) { if (id == awaited) recorded.release() }
    }

    private companion object {
        const val SHORTEST_RECORDING = 3000
        val ORDINARY_LINES = listOf(R.string.ask, R.string.unclear, R.string.not_found, R.string.failed, R.string.cut, R.string.back, R.string.done, R.string.unverified,
            R.string.no_history, R.string.no_history_end, R.string.confirm_last, R.string.stop_unknown, R.string.launch_failed, R.string.quota, R.string.api_rejected)
    }
}
