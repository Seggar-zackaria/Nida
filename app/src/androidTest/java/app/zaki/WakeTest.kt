package app.zaki

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/**
 * Has the device's own text-to-speech voices say the wake name and ordinary sentences, and runs the real detector on them.
 * Real recordings are better: put zaki_*.wav (must wake) and other_*.wav (must not) in src/androidTest/assets, 16-bit mono.
 */
class WakeTest : Instrumentation() {
    private val log = StringBuilder()
    private var ok = true
    private var smoke = false

    override fun onCreate(args: Bundle?) {
        super.onCreate(args)
        smoke = args?.getString("smoke") == "true"
        start()
    }

    private fun expect(name: String, pass: Boolean) {
        ok = ok && pass
        log.append(if (pass) "\nPASS " else "\nFAIL ").append(name)
    }

    override fun onStart() {
        logic()
        if (smoke) {
            // No key, microphone input, speech upload or video launch.
            for ((name, phones) in WakeNames.presets) {
                wake.learned = phones
                expect("$name detector initializes", !run(ShortArray(RATE)))
            }
            wake.learned = ""
            val activity = startActivitySync(android.content.Intent(targetContext, MainActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            waitForIdleSync()
            expect("setup opens", activity is MainActivity)
            runOnMainSync {
                val rings = android.util.TypedValue()
                expect("Expressive focus rings enabled", activity.theme.resolveAttribute(
                    com.google.android.material.R.attr.focusRingsEnabled, rings, true) && rings.data != 0)
                val primary = activity.findViewById<android.view.View>(R.id.primary)
                expect("Material primary button has a large touch target",
                    primary is com.google.android.material.button.MaterialButton &&
                        primary.height >= 48 * activity.resources.displayMetrics.density)
            }
            val keys = startActivitySync(android.content.Intent(targetContext, KeysActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            waitForIdleSync()
            runOnMainSync {
                expect("key fields remain private", listOf(R.id.gemini, R.id.youtube).all { id ->
                    val field = keys.findViewById<android.view.View>(id)
                    field is com.google.android.material.textfield.TextInputEditText &&
                        !field.isSaveEnabled && field.transformationMethod is android.text.method.PasswordTransformationMethod
                })
                expect("Material key help opens", keys.findViewById<android.view.View>(R.id.gemini_help).performClick())
            }
            waitForIdleSync()
            sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            waitForIdleSync()
            runOnMainSync { keys.finish() }
            waitForIdleSync()
            if (android.os.Build.MODEL.contains("sdk") && targetContext.packageManager
                    .getLaunchIntentForPackage("com.google.android.youtube") != null) {
                expect("YouTube launcher accepts an open-only handoff", YouTube(targetContext).launch())
            }
            wake.release()
            finish(if (ok) Activity.RESULT_OK else Activity.RESULT_CANCELED, Bundle().apply { putString("stream", "$log\n") })
            return
        }
        val clips = synthesize() + context.assets.list("")!!.filter { it.endsWith(".wav") }
            .map { it to context.assets.open(it).use { s -> s.readBytes() } }
        val (names, others) = clips.partition { it.first.startsWith("zaki_") }
        val woken = names.filter { wakes(it.second) }.map { it.first }
        val missed = names.map { it.first } - woken.toSet()
        // The name in the middle of talking: five seconds of speech and a short breath come first.
        val talk = readWav(others.firstOrNull { it.first.contains("fr") }?.second ?: others.first().second).copyOf(RATE * 5) + ShortArray(RATE * 4 / 10)
        val missedInTalk = names.filterNot { wakes(it.second, talk) }.map { it.first }
        expect("wakes right after other speech for ${names.size - missedInTalk.size}/${names.size}; missed $missedInTalk", missedInTalk.size <= names.size * 0.15)
        val falseAlarms = others.filter { wakes(it.second) }.map { it.first }
        expect("wakes for ${woken.size}/${names.size}; missed $missed", missed.size <= names.size * 0.15)
        expect("false alarms ${falseAlarms.size}/${others.size}: $falseAlarms", falseAlarms.isEmpty())
        // Another name: a speaker says it three times, then again at two other speeds.
        val ordinary = clips.filter { it.first.startsWith("other1_") }.map { readWav(it.second) }
        for ((speaker, own) in learning.map { it.name.substringAfter("_") to readWav(it.readBytes()) }.groupBy({ it.first }, { it.second })) {
            val learned = wake.learn(own.take(3).map { it + ShortArray(RATE) }, ordinary)
            val again = own.drop(3).count { run(it + ShortArray(RATE * 2)) }
            val wrong = others.filter { wakes(it.second) }.map { it.first }
            val zaki = names.count { wakes(it.second) }
            expect("learns \"Yasmine\" from $speaker: wakes $again/2, answers $zaki times to Zaki, false alarms ${wrong.size}/${others.size}: $wrong",
                learned && again == 2 && zaki == 0 && wrong.isEmpty())
        }
        val zaki = names.filter { it.first.startsWith("zaki_fr-") && it.first.endsWith("-local.wav") }.take(3).map { readWav(it.second) }
        expect("goes back to its own Zaki when taught \"Zaki\"", wake.learn(zaki, ordinary) && wake.learned.isEmpty())
        expect("refuses a name that is too short", !wake.learn(listOf(ShortArray(RATE * 2)), ordinary))
        log.append("\nINFO detector used ${cpuMs * 100 / audioMs.coerceAtLeast(1)}% of one core over ${audioMs / 1000}s of speech")
        finish(if (ok) Activity.RESULT_OK else Activity.RESULT_CANCELED, Bundle().apply { putString("stream", "$log\n") })
    }

    private val wake by lazy { WakeWord(targetContext.assets, Room()) } // one detector for all clips, as in real life
    private var learning = emptyList<File>()
    private var cpuMs = 0L
    private var audioMs = 0L

    private fun wakes(wav: ByteArray, before: ShortArray = ShortArray(0)): Boolean = run(before + readWav(wav) + ShortArray(RATE * 2))

    private fun run(pcm: ShortArray): Boolean {
        val t = System.nanoTime()
        var woke = false
        for (i in pcm.indices step CHUNK) {
            val chunk = pcm.copyOfRange(i, minOf(i + CHUNK, pcm.size))
            woke = wake.heard(chunk) != null || woke
        }
        cpuMs += (System.nanoTime() - t) / 1_000_000
        audioMs += pcm.size * 1000L / RATE
        return woke
    }

    /** Clips are cached on the device, so only the first run is slow. */
    private fun synthesize(): List<Pair<String, ByteArray>> {
        val dir = File(targetContext.cacheDir, "voices").apply { mkdirs() }
        if (dir.list().isNullOrEmpty()) {
            val ready = CountDownLatch(1)
            val done = Semaphore(0)
            val tts = TextToSpeech(targetContext) { ready.countDown() }
            ready.await(20, TimeUnit.SECONDS)
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) = done.release()
                @Suppress("OVERRIDE_DEPRECATION")
                override fun onError(id: String?) { File(dir, "$id.wav").delete(); done.release() }
            })
            val lines = mapOf(
                "ar-" to listOf("زَكِي", "ذهبنا اليوم إلى السوق واشترينا الخبز والحليب ثم رجعنا إلى البيت قبل صلاة المغرب. " +
                    "الحمد لله رب العالمين، الرحمن الرحيم، مالك يوم الدين، إياك نعبد وإياك نستعين. " +
                    "سأل الطالب شيخه عن أحكام الصيام في السفر، فأجابه بأن الأمر فيه سعة ويسر."),
                "fr-fr-" to listOf("Zaki", "Bonjour à tous, aujourd'hui nous allons parler de la musique, des taxis et de la cuisine de nos grands-mères. " +
                    "Qui a dit que c'était facile ? Il faut choisir les ingrédients, casser les œufs, et surtout prendre son temps. " +
                    "Demain, le ciel sera couvert sur la côte, avec quelques éclaircies dans l'après-midi."),
            )
            for ((prefix, texts) in lines) for (voice in tts.voices.orEmpty().filter { it.name.startsWith(prefix) && !it.name.endsWith("-language") }) {
                tts.voice = voice
                if (voice.name in setOf("ar-xa-x-arz-local", "fr-fr-x-frb-local")) listOf(1f, 0.85f, 1.15f, 0.75f, 1.3f).forEachIndexed { i, rate ->
                    tts.setSpeechRate(rate)
                    tts.synthesizeToFile(if (prefix == "ar-") "يَاسَمِين" else "Yasmine", null, File(dir, "learn${i}_${voice.name}.wav"), "learn${i}_${voice.name}")
                    done.tryAcquire(10, TimeUnit.SECONDS)
                }
                tts.setSpeechRate(1f)
                texts.forEachIndexed { i, text ->
                    if (i > 0 && !voice.name.endsWith("-local")) return@forEachIndexed // enough ordinary speech
                    val id = "${if (i == 0) "zaki" else "other$i"}_${voice.name}"
                    tts.synthesizeToFile(text, null, File(dir, "$id.wav"), id)
                    done.tryAcquire(10, TimeUnit.SECONDS)
                }
            }
            tts.shutdown()
        }
        val files = dir.listFiles()!!.filter { it.length() > 1000 }.sorted()
        learning = files.filter { it.name.startsWith("learn") }
        return (files - learning.toSet()).map { it.name to it.readBytes() }
    }

    private fun logic() {
        val loud = ShortArray(CHUNK) { if (it % 2 == 0) 120 else -120 } // ordinary speech from a metre away
        val silent = ShortArray(CHUNK) { if (it % 2 == 0) 8 else -8 }
        val a = Endpointer(Room())
        repeat(5) { a.done(silent, CHUNK) }
        repeat(10) { a.done(loud, CHUNK) }
        expect("stops 1.5s after speech", (1..15).indexOfFirst { a.done(silent, CHUNK) } == 14 && a.spoke)
        val b = Endpointer(Room())
        expect("gives up after 7s of silence", (1..70).indexOfFirst { b.done(silent, CHUNK) } == 69 && !b.spoke)
        val answer = parse(JSONObject().put("steps", org.json.JSONArray().put(JSONObject().put("type", "thought"))
            .put(JSONObject().put("type", "model_output").put("content", org.json.JSONArray().put(JSONObject().put("type", "text")
                .put("text", """{"transcript":"شغل الشيخ ابن عثيمين","action":"play","query":" الشيخ ابن عثيمين ","choice":0,"language":"ar"}"""))))))
        expect("reads Gemini's answer", answer.action == "play" && answer.query == "الشيخ ابن عثيمين" && answer.language == "ar")
        val v = Following()
        var up = true
        fun look(times: Int, sound: Boolean) = (1..times).mapNotNull { v.look(sound) { up } }
        look(300, true) // ten minutes
        look(1, true)
        up = false
        expect("says once that the internet is gone, but only when the video goes quiet",
            look(20, true).isEmpty() && look(50, false) == listOf(Following.News.CUT))
        up = true
        expect("says once that it is back, and keeps the place", look(50, false) == listOf(Following.News.BACK))
        look(1, true)
        expect("keeps his place when YouTube pauses by itself", look(40, false).isEmpty())
        up = false
        expect("keeps quiet about the internet when nothing was playing", look(50, false).isEmpty())
        expect("cleans titles", speakable("L&#39;histoire 🔥🔥 #islam | سورة الكهف") == "L'histoire islam سورة الكهف")
    }
}
