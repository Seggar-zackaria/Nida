package app.zaki

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class CommandsTest {
    private val bogus = Answer("play", "Thank you so much")
    private fun decide(s: String, model: Answer = bogus) = Commands.decide(s, model, 0)
    private val last = "العب فيديو الأخير الذي قمت بتشغيله"

    @Test fun everyKeyGoogleGivesIsSent() {
        for (key in listOf("AIzaSy-made_up", "AQ.made-up_key")) assertTrue(key, sendable(key))
        for (key in listOf("", "two words", "two\nlines", "cl\u00e9")) assertFalse(key, sendable(key))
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
        for (phrase in listOf("Thank you so much", "شكراً", "Merci beaucoup", "Hi Zaki", "ماذا تريد أن تسمع؟",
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
        assertEquals(model, decide("Hi GPT افتح يوتيوب وشغل سورة الكهف", model))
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
        assertEquals(Answer("continue", openFirst = true),parse(reply("Hi, Zaki. افتح لي يوتوب .$last .")))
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
        val cap = Capture(Room(), prefix)
        buf.fill(200)
        repeat(6) { assertFalse(cap.add(buf, buf.size)) }
        buf.fill(0)
        repeat(14) { assertFalse(cap.add(buf, buf.size)) }
        assertTrue(cap.add(buf, buf.size))
        assertEquals(2, cap.speech()!!.first().toInt())
        assertEquals((14+6+15)*CHUNK*2, cap.speech()!!.size)
        val silence = Capture(Room(), prefix)
        repeat(10) { assertFalse(silence.add(buf, buf.size)) }
        assertTrue(silence.add(buf, buf.size))
        assertNull(silence.speech())
    }

    @Test fun detectorUsesOnlyAvailablePhones() {
        val tokens = File("src/main/assets/tokens.txt").readLines().map { it.substringBefore(" ") }.toSet()
        assertEquals("", WakeNames.presets["Zaki"])
        for (name in listOf("Gemini", "GPT")) {
            WakeNames.presets.getValue(name).split("/").forEach {
                assertTrue(tokens.containsAll(it.substringBefore(" :").split(" ")))
            }
        }
    }
}
