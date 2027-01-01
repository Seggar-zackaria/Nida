package app.zaki

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class CommandsTest {
    private val misleadingPlay = Answer("play", "Thank you so much")
    private fun decide(s: String, model: Answer = misleadingPlay) = Commands.decide(s, model, 0, "Zaki")
    private val last = "العب فيديو الأخير الذي قمت بتشغيله"

    @Test fun apiKeyHeadersAcceptPrintableCharactersOnly() {
        for (key in listOf("AIzaSy-made_up", "AQ.made-up_key")) assertTrue(key, isValidHeaderValue(key))
        for (key in listOf("", "two words", "two\nlines", "cl\u00e9")) assertFalse(key, isValidHeaderValue(key))
    }

    @Test fun combinedDemoOverridesMistakenSearch() {
        val sentence = "Hi, Zaki. افتح لي يوتوب .$last ."
        assertEquals(Answer("continue", openFirst = true), decide(sentence, Answer("play", last, language = "fr")))
        assertEquals(Answer("continue", openFirst = true), decide(sentence, Answer("none")))
    }

    @Test fun separateTurns() {
        val turns = Conversation()
        assertTrue(turns.nextTurn())
        assertEquals("open", decide("Hi Zaki! افتَح لي يوتيوب.").action)
        assertTrue(turns.nextTurn())
        assertEquals("continue", decide(last).action)
        assertEquals("continue", decide("كمّل").action)
        assertEquals("restart", decide("شغل آخر فيديو من البداية", Answer("restart")).action)
        assertEquals("continue", decide("Play the last video I played.").action)
        assertEquals("continue", decide("Remets la dernière vidéo").action)
    }

    @Test fun noAutomaticPlayback() {
        for (phrase in listOf("Thank you so much", "شكراً", "Merci beaucoup", "Hi Zaki", "أنا معك. ماذا تحب أن تسمع؟", "Je suis là ! Que veux-tu écouter ?",
            "لا تشغل الفيديو", "لا تكمل", "Don't play anything", " ", "شغل فيديو")) {
            assertEquals(phrase, "none", decide(phrase, Answer("play", "سورة الكهف")).action)
        }
        assertEquals("none", decide("شكرا", Answer("continue")).action)
        assertEquals("stop", decide("توقف").action)
        assertEquals("open", decide("افتح لي يوتوب", Answer("play", "random video")).action)
        assertEquals("none", decide("شغل لي", Answer("play", "")).action)
    }

    @Test fun playSearchAndOrdinalAreDistinct() {
        val model = Answer("play", "سورة الكهف")
        assertEquals(model, decide("يا زكي شغّل لي سورة الكهف", model))
        assertEquals(model, decide("Hi Zaki افتح يوتيوب وشغل سورة الكهف", model))
        assertEquals("suggest", decide("ابحث عن سورة الكهف", model).action)
        assertEquals("suggest", decide("سورة الكهف", model).action)
        assertEquals("none", decide("الثاني", Answer("choose", choice = 2)).action)
        assertEquals("choose", Commands.decide("الثاني", Answer("choose", choice = 2), 2).action)
        assertEquals("none", Commands.decide("الثاني", Answer("choose", choice = 2), 1).action)
    }

    @Test fun interactionsResponseIsValidated() {
        fun reply(words: String): JSONObject {
            val payload = JSONObject().put("transcript", words).put("action","play").put("query","  سورة الكهف  ")
            val content = JSONArray().put(JSONObject().put("type","text").put("text",payload.toString()))
            return JSONObject().put("steps", JSONArray().put(JSONObject().put("type","thought"))
                .put(JSONObject().put("type","model_output").put("content",content)))
        }
        assertEquals(Answer("play","سورة الكهف"),parse(reply("شغّل سورة الكهف")))
        assertEquals(Answer("continue", openFirst = true),parse(reply("Hi, Zaki. افتح لي يوتوب .$last ."), name = "Zaki"))
        assertEquals("none",parse(reply("Thank you so much")).action)
        assertEquals("none",parse(reply("")).action)
    }

    @Test fun resumeOnlyUsesEvidence() {
        val id = "abcdefghijk"
        val other = "12345678901"
        assertEquals(ResumePlan.AskTitle, ResumePlan.fallback(null, 0, null, false))
        assertEquals(ResumePlan.AskTitle, ResumePlan.fallback("invalid", 51, "https://example.org", false))
        assertEquals(ResumePlan.Confirm(id), ResumePlan.fallback(null, 0, id, false))
        assertEquals(ResumePlan.Confirm(other), ResumePlan.fallback(id, 20, other, false))
        assertEquals(ResumePlan.Bookmark(id, 108), ResumePlan.fallback(id, 108, null, false))
        assertEquals(ResumePlan.Bookmark(id, 0), ResumePlan.fallback(id, 108, id, true))
    }

    @Test fun neverUseConflictingSelectionsOrSuggestions() {
        assertEquals("none", Commands.decide("الثاني", Answer("choose", choice = 1), 2).action)
        assertEquals("suggest", decide("شغل فيديو عن الفضاء", Answer("play","فيديو طبخ")).action)
        assertEquals("suggest", decide("ابحث عن اخر فيديو للمحاضر", Answer("play","محاضرة")).action)
    }

    @Test fun questionsAreNotCommands() {
        for (text in listOf("What was the last video I played?", "ما هو آخر فيديو شاهدته؟", "وش آخر فيديو شفت؟"))
            assertEquals("none", decide(text, Answer("continue")).action)
        assertEquals("open", decide("شغّل لي يوتيوب").action)
    }

    @Test fun boundedConversation() {
        val turns = Conversation()
        assertTrue(turns.nextTurn())
        assertTrue(turns.allowRepair())
        assertTrue(turns.nextTurn())
        assertFalse(turns.allowRepair())
        repeat(2) { assertTrue(turns.nextTurn()) }
        assertFalse(turns.canAsk)
        assertFalse(turns.nextTurn())
    }

    @Test fun captureKeepsLeadingAudioAndRejectsSilence() {
        val overlap = Overlap()
        val buf = ShortArray(CHUNK)
        repeat(16) { buf.fill(it.toShort()); overlap.keep(buf, buf.size) }
        val prefix = overlap.take()
        assertEquals(14, prefix.size)
        assertTrue(overlap.take().isEmpty())
        val cap = Capture(Endpointer(Room(), 11), prefix)
        buf.fill(200)
        repeat(6) { assertFalse(cap.add(buf, buf.size)) }
        buf.fill(0)
        repeat(14) { assertFalse(cap.add(buf, buf.size)) }
        assertTrue(cap.add(buf, buf.size))
        assertEquals(2, cap.speech()!!.first().toInt())
        assertEquals((14+6+15)*CHUNK*2, cap.speech()!!.size)
        val silence = Capture(Endpointer(Room(), 11), prefix)
        repeat(10) { assertFalse(silence.add(buf, buf.size)) }
        assertTrue(silence.add(buf, buf.size))
        assertNull(silence.speech())
    }

    @Test fun bellRingsAtOnceButNeverIntoASentence() {
        val loud = ShortArray(CHUNK) { if (it % 2 == 0) 200 else -200 }
        val still = ShortArray(CHUNK)
        var rings = 0
        fun after(hush: Int) = Endpointer(Room(), 10, 3, hush) { rings++ }
        fun Endpointer.play(chunks: Int, sound: ShortArray) = (1..chunks).indexOfFirst { done(sound, CHUNK) }

        val alone = after(4)
        assertEquals(1, rings)
        assertEquals(-1, alone.play(7, loud))
        assertEquals(2, alone.play(9, still))
        assertFalse(alone.spoke)

        val speaks = after(4)
        assertEquals(-1, speaks.play(5, still))
        assertEquals(-1, speaks.play(12, loud))
        assertTrue(speaks.spoke)
        assertEquals(14, speaks.play(20, still))

        rings = 0
        val breath = after(0)
        assertEquals(-1, breath.play(12, loud))
        assertEquals(14, breath.play(20, still))
        assertTrue(breath.spoke)
        assertEquals(0, rings)

        val video = after(0)
        assertEquals(-1, video.play(2, loud))
        assertEquals(-1, video.play(2, still))
        assertEquals(1, rings)
    }

    @Test fun everyPauseIsSentOnce() {
        val end = Endpointer(Room())
        val loud = ShortArray(CHUNK) { if (it % 2 == 0) 200 else -200 }
        fun pauses(chunks: Int, sound: ShortArray) = (1..chunks).count { end.done(sound, CHUNK); end.paused }
        assertEquals(0, pauses(10, loud))
        assertEquals(1, pauses(12, ShortArray(CHUNK)))
        assertEquals(0, pauses(5, loud))
        assertEquals(1, pauses(15, ShortArray(CHUNK)))
    }

    @Test fun openedVideoIsKnownByItsTitle() {
        assertTrue("another title", matchesNewPlayback("Al-Kahf", "Yasin", 90_000, 10_000))
        assertTrue("nothing played before", matchesNewPlayback("Al-Kahf", null, 0, 0))
        assertTrue("the same video from its start", matchesNewPlayback("Yasin", "Yasin", 1_000, 90_000))
        assertFalse("nothing there yet", matchesNewPlayback(null, null, 0, 0))
    }

    @Test fun previousVideoIsNotMistakenForTheOneJustRequested() {
        assertFalse("still paused after ten seconds", matchesNewPlayback("Yasin", "Yasin", 10_000, 10_000))
        assertFalse("playing on while the next one loads", matchesNewPlayback("Yasin", "Yasin", 12_000, 10_000))
        assertFalse("paused long ago", matchesNewPlayback("Yasin", "Yasin", 90_000, 90_000))
        assertFalse("position unknown while loading", matchesNewPlayback("Yasin", "Yasin", -1, 90_000))
    }

    @Test fun searchNeverResumesOrStartsAnUnrelatedResult() {
        val misleadingResume = Answer("continue", "آخر فيديو")
        assertEquals("suggest", decide("ابحث عن آخر فيديو", misleadingResume).action)
        val unrelated = Answer("play", "space documentary")
        assertEquals("suggest", decide("play the morning news", unrelated).action)
    }

    @Test fun darijaNegationNeverStartsPlayback() {
        for (words in listOf("ما تكمل الفيديو الأخير", "ما تكملش الفيديو الأخير", "ما تشغلش آخر فيديو", "ماتشغلش آخر فيديو", "متكملش آخر فيديو", "ما تفتحش يوتيوب"))
            for (action in listOf("continue", "restart", "play", "open"))
                assertEquals("$words / $action", "none", decide(words, Answer(action, "فيديو")).action)
        assertEquals("play", decide("شغل ما تيسر من سورة البقرة", Answer("play", "ما تيسر من سورة البقرة")).action)
        assertEquals("play", decide("شغل قرآن متواصل", Answer("play", "قرآن متواصل")).action)
    }

    @Test fun notKnowingWhatToListenToBringsSuggestions() {
        val undecided = listOf("ما على باليش واش نسمع", "ماعلاباليش وش نسمع", "معلاباليش", "ما علابالي ش واش نسمع", "ma3labalich wch nesma3",
            "ما نعرفش واش نسمع", "مانعرفش", "لا أعرف ماذا أسمع", "لا أدري", "مانيش عارف", "واش نسمع اليوم؟", "واش نسمعوا", "اقترح عليّ شيئًا", "واش عندك جديد؟", "حاجة جديدة",
            "يا زكي، ما على باليش واش نسمع", "Je ne sais pas quoi écouter", "Je sais pas", "Aucune idée", "Propose-moi quelque chose", "I don't know")
        for (words in undecided) for (model in listOf(Answer("suggest"), Answer("none"), Answer("play", "فيديو قرآن")))
            assertEquals("$words / ${model.action}", "suggest", decide(words, model).action)
        assertEquals("", decide("ما على باليش واش نسمع", Answer("suggest", "تلاوات قرآنية")).query)
        assertEquals("دروس عن الصبر", decide("ما نعرفش، حاجة على الصبر", Answer("suggest", "دروس عن الصبر")).query)
        assertEquals("suggest", decide("عطيني فكرة", Answer("suggest")).action)
    }

    @Test fun suggestionsNeverOverrideStopOrPlayback() {
        assertEquals("suggest", decide("ما نعرفش واش نسمع بعد آخر فيديو شفته", Answer("suggest")).action)
        assertEquals("stop", decide("Arrête, je ne sais pas quoi écouter", Answer("stop")).action)
        for (echo in listOf("Voilà ce que je te propose", "عندي لك هذه الاقتراحات", "Lequel veux-tu ? Ou dis-moi un autre sujet"))
            assertEquals(echo, "none", decide(echo, Answer("none")).action)
        assertEquals("none", decide("Ne me propose rien", Answer("stop")).action)
        assertEquals("stop", decide("ما نعرفش، خلاص وقف", Answer("suggest")).action)
        assertEquals("none", decide("لا تشغل الفيديو", Answer("suggest")).action)
        assertEquals("none", decide("أنا معك. ماذا تحب أن تسمع؟", Answer("suggest")).action)
        assertEquals("none", decide("Je suis là ! Que veux-tu écouter ?", Answer("suggest")).action)
        assertEquals("play", decide("شغل سورة الكهف", Answer("play", "سورة الكهف")).action)
    }

    @Test fun severalSentencesAreCutApartAtTheirPauses() {
        fun sound(seconds: Double) = ShortArray((seconds * RATE).toInt()) { if (it / 20 % 2 == 0) 4000 else -4000 }
        fun silence(seconds: Double) = ShortArray((seconds * RATE).toInt())
        val first = sound(0.6) + silence(0.4) + sound(1.5)
        val second = sound(1.8)
        val third = sound(1.0) + silence(0.3) + sound(1.4)
        val recording = first + silence(1.2) + second + silence(1.0) + third
        val takes = requireNotNull(splitAtPauses(recording, RATE, listOf(25, 18, 24)))
        assertEquals(3, takes.size)
        takes.zip(listOf(first, second, third)).forEach { (take, spoken) -> assertEquals(spoken.size / RATE.toDouble(), take.size / RATE.toDouble(), 0.25) }
        assertNull("a pause is missing", splitAtPauses(first + silence(1.2) + second, RATE, listOf(25, 18, 24)))
        assertNull("pauses look alike", splitAtPauses(first + silence(0.5) + second, RATE, listOf(25, 18)))
        val movedPause = sound(1.2) + silence(0.9) + sound(1.4) + silence(0.3) + sound(1.1)
        assertNull("cut inside a sentence", splitAtPauses(movedPause, RATE, listOf(35, 19)))
        assertNull("one take is far too short", splitAtPauses(sound(0.2) + silence(1.2) + sound(6.0), RATE, listOf(30, 30)))
        assertArrayEquals(takes[1], openWav(toWav(takes[1], RATE)).first)
    }

    @Test fun explicitChoiceRequiresOneUnambiguousOrdinal() {
        val first = Answer("choose", choice = 1)
        assertEquals("none", Commands.decide("الأول أو الثاني", first, 3).action)
        assertEquals("choose", Commands.decide("le premier", first, 3).action)
    }

    @Test fun onlySpeechInsideAWavIsPlayed() {
        fun wav(declaredBytes: Int, trailing: ByteArray) = ByteBuffer.allocate(48 + trailing.size).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(40 + trailing.size).put("WAVEfmt ".toByteArray()).putInt(16)
            .putShort(1).putShort(1).putInt(24000).putInt(48000).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(declaredBytes).putShort(7).putShort(-7).put(trailing).array()
        val provenanceLabel = "C2PA\u0004\u0000\u0000\u0000jumb".toByteArray()
        for (file in listOf(wav(4, provenanceLabel), wav(-1, ByteArray(0)), wav(400, ByteArray(0)))) {
            val (samples, rate) = openWav(file)
            assertArrayEquals(shortArrayOf(7, -7), samples)
            assertEquals(24000, rate)
        }
    }

    @Test fun theChosenNameIsNotPartOfTheRequest() {
        val model = Answer("play", "سورة الكهف")
        for (call in listOf("Yasmine", "Hey Yasmine,", "يا ياسمين", "Ya Yasmine"))
            assertEquals(call, model, Commands.decide("$call شغل سورة الكهف", model, 0, "Yasmine"))
        assertEquals("none", Commands.decide("Yasmine", model, 0, "Yasmine").action)
        assertEquals("yes", Commands.decide("يا عبد الله نعم", Answer("none"), 0, "عبد الله").action)
        assertEquals("stop", Commands.decide("Hey Big Sam stop", Answer("none"), 0, "Big Sam").action)
        assertEquals("open", Commands.decide("كريم افتح يوتيوب", Answer("open"), 0, "كريم").action)
    }

    @Test fun typedNamesBecomeSoundsTheDetectorKnows() {
        val known = File("src/main/assets/tokens.txt").readLines().map { it.substringBefore(" ") }.toSet()
        for (name in listOf("Zaki", "زاكي", "Karim", "كريم", "Yasmine", "ياسمين", "Nida", "نداء", "Sofiane", "سفيان", "Chérif", "Hey Jarvis", "ma3zouz", "عبد الله", "Abdelkader", "Nour-Eddine")) {
            val variants = Pronunciation.variants(name)
            assertTrue(name, variants.isNotEmpty())
            for (variant in variants) assertTrue("$name: $variant", known.containsAll(variant.split(" ")) && variant.split(" ").size >= 4)
        }
        assertTrue("Z AA1 K IY0" in Pronunciation.variants("Zaki"))
        assertTrue("Z AA1 K IY0" in Pronunciation.variants("زاكي"))
        assertTrue("K AH0 R IY1 M" in Pronunciation.variants("Karim"))
        for (tooShort in listOf("", " ", "Al", "نور", "!?", "12", "ء", "ئ", "ـ", "ء ء")) assertEquals(tooShort, emptyList<String>(), Pronunciation.variants(tooShort))
    }

    @Test fun noWakeNameIsBuiltIn() {
        assertTrue(File("src/main/assets/keywords.txt").readLines().filter(String::isNotBlank).all { it.endsWith("@none") })
    }
}
