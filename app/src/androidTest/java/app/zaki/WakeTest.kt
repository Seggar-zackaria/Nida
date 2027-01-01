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
        checkCoreBehavior()
        if (smoke) runSmokeChecks() else runDetectorChecks()
        wake.release()
        finish(if (ok) Activity.RESULT_OK else Activity.RESULT_CANCELED, Bundle().apply { putString("stream", "$log\n") })
    }

    private fun runSmokeChecks() {
        for (name in listOf("Karim", "ياسمين")) {
            wake.learned = Pronunciation.variants(name).take(8).withIndex().joinToString("/") { (index, sounds) -> "$sounds :1.2 #0.10 @$index" }
            expect("$name detector initializes", !run(ShortArray(RATE)))
        }
        targetContext.settings.edit().clear().commit()
        val welcome = startWelcome()
        checkWelcome(welcome)
        targetContext.saveWakeName("Karim", wake.learned)
        targetContext.welcomed = true
        val activity = startActivitySync(android.content.Intent(targetContext, MainActivity::class.java)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        waitForIdleSync()
        expect("setup opens", activity is MainActivity)
        runOnMainSync {
            val rings = android.util.TypedValue()
            expect("Expressive focus rings enabled", activity.theme.resolveAttribute(
                com.google.android.material.R.attr.focusRingsEnabled, rings, true) && rings.data != 0)
            val lines = listOf(R.id.keys_line, R.id.permissions_line, R.id.privacy_line).map { activity.findViewById<android.view.View>(it) }
            expect("the panel has three lines with large touch targets",
                lines.all { it.isShown && it.height >= 48 * activity.resources.displayMetrics.density })
        }
        runOnMainSync {
            val fields = listOf(GEMINI, YOUTUBE).map { activity.window.decorView.findViewWithTag<android.view.View>(it) }
            expect("key fields remain private", fields.all { field ->
                field is com.google.android.material.textfield.TextInputEditText &&
                    !field.isSaveEnabled && field.transformationMethod is android.text.method.PasswordTransformationMethod
            })
            activity.findViewById<android.view.View>(R.id.keys_line).performClick()
            activity.findViewById<android.view.ViewGroup>(R.id.keys_page).getChildAt(0).performClick()
            val secure = android.view.WindowManager.LayoutParams.FLAG_SECURE
            expect("the keys page opens inside the app, hidden from screenshots",
                fields.first().isShown && activity.window.attributes.flags and secure != 0)
            (activity as MainActivity).onBackPressedDispatcher.onBackPressed()
            expect("back returns to the panel", !fields.first().isShown && activity.findViewById<android.view.View>(R.id.keys_line).isShown &&
                activity.window.attributes.flags and secure == 0)
        }
        checkTurnOff(activity)
        waitForIdleSync()
        if (android.os.Build.MODEL.contains("sdk") && targetContext.packageManager
                .getLaunchIntentForPackage("com.google.android.youtube") != null) {
            expect("YouTube launcher accepts an open-only handoff", YouTube(targetContext).launch())
        }
    }

    private fun checkTurnOff(activity: Activity) {
        uiAutomation.grantRuntimePermission(targetContext.packageName, android.Manifest.permission.RECORD_AUDIO)
        uiAutomation.grantRuntimePermission(targetContext.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        val notifications = targetContext.getSystemService(android.app.NotificationManager::class.java)
        activity.startForegroundService(android.content.Intent(activity, WakeService::class.java))
        expect("the notification can turn Nida off", becomesTrue { notifications.activeNotifications.any { it.notification.bigContentView != null } })
        expect("Nida listens", becomesTrue { WakeService.status == R.string.waiting })
        runOnMainSync {
            val card = notifications.activeNotifications.single().notification.bigContentView.apply(activity, android.widget.FrameLayout(activity))
            card.findViewById<android.view.View>(R.id.turn_off).performClick()
        }
        expect("turning off stops listening, clears the notification and closes the screen", becomesTrue {
            WakeService.status == R.string.inactive && notifications.activeNotifications.isEmpty() && activity.isFinishing
        })
        expect("Nida stays off", targetContext.listeningDisabled)
    }

    private fun becomesTrue(condition: () -> Boolean) = (1..100).any { Thread.sleep(100); condition() }

    private fun startWelcome(): Activity {
        val monitor = addMonitor(WelcomeActivity::class.java.name, null, false)
        targetContext.startActivity(android.content.Intent(targetContext, MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        return requireNotNull(monitor.waitForActivityWithTimeout(15_000)) { "The welcome did not open" }
    }

    private fun checkWelcome(welcome: Activity) {
        val pages = welcome.findViewById<androidx.viewpager2.widget.ViewPager2>(R.id.pages)
        val next = welcome.findViewById<android.view.View>(R.id.next)
        repeat(3) { runOnMainSync { next.performClick() }; Thread.sleep(700) }
        runOnMainSync {
            expect("first start welcomes, then asks for a name", pages.currentItem == 3 && !next.isShown)
            expect("nothing further opens without a name", pages.adapter?.itemCount == 4)
            val field = welcome.findViewById<android.widget.EditText>(R.id.name)
            field.setText("Al")
            welcome.findViewById<android.view.View>(R.id.use_name).performClick()
            expect("a name that is too short is refused",
                welcome.findViewById<com.google.android.material.textfield.TextInputLayout>(R.id.name_box).error != null)
            welcome.finish()
        }
        Thread.sleep(500)
    }

    private fun runDetectorChecks() {
        val clips = synthesize() + context.assets.list("")!!.filter { it.endsWith(".wav") }
            .map { it to context.assets.open(it).use { s -> s.readBytes() } }
        val (names, others) = clips.partition { it.first.startsWith("zaki_") }
        val started = System.nanoTime()
        wake.learned = NameTeacher(targetContext).learn("Zaki").orEmpty()
        expect("learns the typed name", wake.learned.isNotEmpty())
        log.append("\nINFO learned it in ${(System.nanoTime() - started) / 1_000_000_000} s")
        val woken = names.filter { wakes(it.second) }.map { it.first }
        val missed = names.map { it.first } - woken.toSet()
        if (names.isEmpty() || others.isEmpty()) {
            expect("wake and control clips available", false)
            return
        }
        val talk = readWav(others.firstOrNull { it.first.contains("fr") }?.second ?: others.first().second).copyOf(RATE * 5) + ShortArray(RATE * 4 / 10)
        val missedInTalk = names.filterNot { wakes(it.second, talk) }.map { it.first }
        expect("wakes right after other speech for ${names.size - missedInTalk.size}/${names.size}; missed $missedInTalk", missedInTalk.size <= names.size * 0.15)
        val falseAlarms = others.filter { wakes(it.second) }.map { it.first }
        expect("wakes for ${woken.size}/${names.size}; missed $missed", missed.size <= names.size * 0.15)
        expect("false alarms ${falseAlarms.size}/${others.size}: $falseAlarms", falseAlarms.isEmpty())
        checkOtherName(others, names)
        log.append("\nINFO detector used ${cpuMs * 100 / audioMs.coerceAtLeast(1)}% of one core over ${audioMs / 1000}s of speech")
    }

    private fun checkOtherName(others: List<Pair<String, ByteArray>>, names: List<Pair<String, ByteArray>>) {
        val learned = NameTeacher(targetContext).learn("Yasmine")
        expect("learns a second typed name", learned != null)
        wake.learned = learned.orEmpty()
        val heard = learning.count { run(readWav(it.readBytes()) + ShortArray(RATE * 2)) }
        val wrong = others.filter { wakes(it.second) }.map { it.first }
        expect("wakes for \"Yasmine\" $heard/${learning.size}, answers ${names.count { wakes(it.second) }} times to Zaki, false alarms ${wrong.size}/${others.size}: $wrong",
            heard >= learning.size * 0.85 && names.none { wakes(it.second) } && wrong.isEmpty())
    }

    private val wake by lazy { WakeWord(targetContext.assets, Room()) }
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
                    if (i > 0 && !voice.name.endsWith("-local")) return@forEachIndexed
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

    private fun checkCoreBehavior() {
        val loud = ShortArray(CHUNK) { if (it % 2 == 0) 120 else -120 }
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
        look(300, true)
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
