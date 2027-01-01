package app.zaki

import java.text.Normalizer

val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")
data class Video(val id: String, val title: String)
data class Answer(val action: String, val query: String = "", val choice: Int = 0, val language: String = "ar",
                  val openFirst: Boolean = false)

internal fun matchesNewPlayback(title: String?, previousTitle: String?, positionMs: Long, previousPositionMs: Long) =
    title != null && (title != previousTitle || positionMs in 0 until previousPositionMs)

private const val COMMAND_VERBS = "شغل|كمل|واصل|تابع|لعب|حط|دير|فتح|عرض|عاود"

object Commands {
    private fun normalize(value: String) = Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("[\\p{M}ـ]"), "").replace('ى', 'ي')
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
    private val youtube = Regex("يو ?تي?وب|you ?tube")
    private val open = Regex("(?<!\\S)(?:افتح|فتح|حل|ادخل|ouvre|open|lance)(?!\\S)")
    private val play = Regex("(?<!\\S)(?:و?(?:العب|شغل|شغلي|شغللي|دير|ديري|اسمعني|سمعني|حط|اعرض|نسمع|اريد|بغيت)|play|put on|listen to|mets|ecoute|lance|joue|remets|passe)(?!\\S)")
    private val search = Regex("(?<!\\S)(?:و?(?:ابحث|بحث|فتش|دور)|search|find|cherche|recherche|trouve)(?!\\S)")
    private val last = Regex("(?<!\\S)(?:الاخير|الاخيره|الاخيرة|اخر|السابق|last|previous|derniere?|precedente?)(?!\\S)")
    private val history = Regex("قمت بتشغيله|شاهدت|شفت|كنت|سمعت|شغلت|استمعت|تفرجت|شغال|i (?:played|watched)|j ai (?:vu|ecoute|regarde)")
    private val resume = Regex("(?<!\\S)(?:كمل|واصل|اكمل|تابع|استكمل|استأنف|استانف|resume|continue|reprends|reprendre)(?!\\S)")
    private val restart = Regex("من (?:اول|الاول|البداي)|restart|from the beginning|du debut|recommence")
    private val stop = Regex("(?<!\\S)(?:وقف|توقف|اوقف|اسكت|خلاص|حبس|stop|pause|arrete|annule|cancel)(?!\\S)")
    private val question = Regex("^(?:ما (?:هو|اسم|عنوان)|ماهو|ماذا|وش|واش|شنو|what|which|when|why|who|quel|quelle|comment|pourquoi)(?!\\S)")
    private val deny = Regex("(?<!\\S)(?:لا|بلاش|ما ?ت(?:$COMMAND_VERBS)ي?ش?|مت(?:$COMMAND_VERBS)ي?ش|don t|do not|never|ne|pas)(?!\\S)")
    private val undecided = Regex("(?<!\\S)(?:" + listOf(
        "م(?:ا ?)?عل[اي]? ?بالي ?ش?", "م(?:ا ?)?نعرف ?ش?", "م(?:ا ?)?عرفت ?ش?", "ما?نيش عارف", "لا (?:اعرف|ادري)", "ما ?ادري", "مدري", "محتار",
        "(?:واش|وش|اش|شنو|ماذا) (?:راح |رايح |نقدر )?(?:نسمع|نشوف|نتفرج|اسمع|اشاهد)(?:وا?)?", "اقترح\\S*", "ا?نصحني",
        "(?:واش|وش|ماذا) (?:عندك|كاين|تنصحني|تقترح\\S*)", "(?:حاجة|حاجه|شيء?|فيديو|فيديوهات) جديد\\S*",
        "ma ?3la ?bali ?(?:ch|sh)?", "ma ?na?3ref ?(?:ch|sh)?", "(?:wa?ch|ach) nesma3",
        "je (?:ne )?sais (?:pas|plus)", "j sais pas", "aucune idee", "pas d idee", "quoi ecouter", "(?:propose|suggere|conseille) moi", "tu (?:me )?(?:proposes?|suggeres?|conseilles?)", "surprends moi", "(?:quelque chose|truc) de nouveau",
        "i don t know", "no idea", "suggest", "recommend", "surprise me", "something new"
    ).joinToString("|") + ")(?!\\S)")
    private val courtesy = Regex("^(?:thank (?:you|u)(?: so much)?|thanks|merci(?: beaucoup)?|شكرا(?: جزيلا)?|شكرا (?:لك|علي المشاهدة)|(?:انا معك )?ماذا ت(?:ريد|حب) ان تسمع|(?:je suis la )?que veux tu ecouter)$")
    private val greetings = Regex("^(?:hi|hey|hello|bonjour|مرحبا|اهلا|هاي|سلام)(?!\\S) *")
    private val vocative = Regex("^(?:يا|ya) ")
    private val emptyRequest = Regex("^(?:لي |لنا |ال)?(?:فيديو|فيديوهات|video|a video|une video|something|اي شيء|the video|film|le film)?$")
    private val genericLast = Regex("^(?:(?:الفيديو|فيديو|الفديو|فديو) (?:الاخير|السابق)|اخر (?:فيديو|فديو)|(?:the )?(?:last|previous) video|(?:la )?(?:derniere|precedente) video)$")

    private val ordinals = listOf(
        "الاول الاولي واحد premier premiere first 1 ١",
        "الثاني الثانية اثنين deuxieme second 2 ٢",
        "الثالث الثالثة ثلاثة troisieme third 3 ٣"
    ).flatMapIndexed { index, words -> words.split(" ").map { it to index + 1 } }.toMap()

    private val affirmations = setOf("نعم", "ايه", "اجل", "oui", "yes")
    private val politeEndings = setOf("", "من فضلك", "لو سمحت", "please", "s il te plait")
    private val topicFillers = setOf("video", "فيديو", "علي", "عن", "لي", "من", "the", "une")

    fun decide(transcript: String, model: Answer, count: Int, name: String = ""): Answer {
        val words = withoutCall(normalize(transcript), normalize(name))
        val language = if (words.any { it in '\u0600'..'\u06ff' }) "ar" else model.language
        return route(words, model, count).copy(language = language)
    }

    private fun withoutCall(words: String, name: String): String {
        val greeted = words.replaceFirst(greetings, "")
        val called = greeted.replaceFirst(vocative, "")
        if (name.isNotEmpty() && "$called ".startsWith("$name ")) return called.removePrefix(name).trim()
        return if (called == greeted) greeted else called.substringAfter(' ', "")
    }

    private fun route(words: String, model: Answer, count: Int): Answer {
        if (wantsIdeas(words)) {
            return if (stop.containsMatchIn(words)) Answer("stop") else Answer("suggest", subjectOf(words, model.query))
        }
        if (words.isBlank() || courtesy.matches(words) || question.containsMatchIn(words) || deny.containsMatchIn(words)) {
            return Answer("none")
        }
        if (words in affirmations) return Answer("yes")
        if (stop.containsMatchIn(words)) return Answer("stop")

        val withoutPlatform = youtube.replace(words, "").trim()
        val opening = youtube.find(words)?.takeIf {
            open.containsMatchIn(words) || words.startsWith("شغل") && withoutPlatform in setOf("شغل", "شغل لي")
        }
        val wantsOpen = opening != null
        val body = opening?.let { words.substringAfter(it.value).trim() } ?: withoutPlatform
        val subject = body.replace(play, "").trim().removePrefix("لي ").trim()
        val searching = search.containsMatchIn(words)
        if (!searching && wantsHistory(words, body, subject, model.action)) {
            val action = if (restart.containsMatchIn(words)) "restart" else "continue"
            return Answer(action, openFirst = wantsOpen)
        }
        if (wantsOpen && body in politeEndings) return Answer("open")
        if (model.action == "choose" && model.choice in 1..count && spokenChoice(words) == model.choice) {
            return Answer("choose", choice = model.choice)
        }
        if (model.action == "louder" || model.action == "quieter") return Answer(model.action)

        val query = model.query.trim().take(180)
        val topic = youtube.replace(normalize(query), "").trim()
        if (topic.isNotEmpty() && !emptyRequest.matches(topic) && !courtesy.matches(topic)) {
            val asksToPlay = play.containsMatchIn(body)
            if (model.action == "suggest" || searching && !asksToPlay) return Answer("suggest", query)
            if (model.action == "play" && asksToPlay && !emptyRequest.matches(subject)) {
                return Answer(if (matchesTopic(topic, subject)) "play" else "suggest", query)
            }
            if (model.action == "play" && !wantsOpen && topic in words) return Answer("suggest", query)
        }
        if (model.action == "suggest" && topic.isEmpty()) return Answer("suggest")
        return Answer(if (wantsOpen) "open" else "none")
    }

    private fun wantsIdeas(words: String) = undecided.containsMatchIn(words) && !courtesy.matches(words)

    private fun subjectOf(words: String, query: String) =
        query.trim().take(180).takeIf { matchesTopic(normalize(it), words) }.orEmpty()

    private fun wantsHistory(words: String, body: String, subject: String, action: String): Boolean {
        val modelRequestsHistory = action == "continue" || action == "restart"
        if (last.containsMatchIn(words) && (modelRequestsHistory ||
                play.containsMatchIn(body) && (history.containsMatchIn(words) || genericLast.matches(subject)))) return true
        if (resume.containsMatchIn(body) && (body.split(" ").size <= 2 || action == "continue")) return true
        return action == "restart" && restart.containsMatchIn(body)
    }

    private fun spokenChoice(words: String) =
        words.split(" ").mapNotNull(ordinals::get).distinct().singleOrNull()

    private fun matchesTopic(topic: String, subject: String): Boolean {
        val terms = subject.split(' ').filterNot(topicFillers::contains)
        return topic.split(' ').any { it.length >= 2 && it in terms }
    }
}

class Conversation {
    private var turns = 0
    private var repaired = false
    val canAsk get() = turns < MAX_TURNS

    fun nextTurn(): Boolean {
        if (!canAsk) return false
        turns++
        return true
    }

    fun allowRepair(): Boolean {
        if (repaired || !canAsk) return false
        repaired = true
        return true
    }

    private companion object { const val MAX_TURNS = 4 }
}

sealed interface ResumePlan {
    data class Bookmark(val id: String, val seconds: Int) : ResumePlan
    data class Confirm(val id: String) : ResumePlan
    data object AskTitle : ResumePlan

    companion object {
        fun fallback(saved: String?, seconds: Int, requested: String?, restart: Boolean): ResumePlan {
            val bookmark = saved?.takeIf(VIDEO_ID::matches)
            val lastRequest = requested?.takeIf(VIDEO_ID::matches)
            return when {
                lastRequest != null && lastRequest != bookmark -> Confirm(lastRequest)
                bookmark != null -> Bookmark(bookmark, if (restart) 0 else seconds.coerceAtLeast(0))
                else -> AskTitle
            }
        }
    }
}
