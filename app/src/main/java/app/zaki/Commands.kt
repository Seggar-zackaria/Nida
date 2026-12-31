package app.zaki

import java.text.Normalizer

val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")
data class Video(val id: String, val title: String)
data class Answer(val action: String, val query: String = "", val choice: Int = 0, val language: String = "ar",
                  val openFirst: Boolean = false)

/** A transcript is evidence for an action. Never speak model prose or use a generated URL. */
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
    private val deny = Regex("(?<!\\S)(?:لا|ما تشغل|ماتشغلش|بلاش|متشغلش|don t|do not|never|ne|pas)(?!\\S)")
    private val courtesy = Regex("^(?:thank (?:you|u)(?: so much)?|thanks|merci(?: beaucoup)?|شكرا(?: جزيلا)?|شكرا (?:لك|علي المشاهدة)|ماذا تريد ان تسمع|que veux tu ecouter)$")
    private val greetings = Regex("^(?:(?:hi|hey|hello|bonjour|مرحبا|اهلا|يا|هاي|سلام) )?(?:zaki|زكي|زاكي|gemini|جيميني|gpt|جي بي تي)(?!\\S) *")
    private val emptyRequest = Regex("^(?:لي |لنا |ال)?(?:فيديو|فيديوهات|video|a video|une video|something|اي شيء|the video|film|le film)?$")
    private val genericLast = Regex("^(?:(?:الفيديو|فيديو|الفديو|فديو) (?:الاخير|السابق)|اخر (?:فيديو|فديو)|(?:the )?(?:last|previous) video|(?:la )?(?:derniere|precedente) video)$")

    private val ordinals = listOf(
        "الاول الاولي واحد premier premiere first 1 ١",
        "الثاني الثانية اثنين deuxieme second 2 ٢",
        "الثالث الثالثة ثلاثة troisieme third 3 ٣"
    ).flatMapIndexed { index, words -> words.split(" ").map { it to index + 1 } }.toMap()

    fun decide(transcript: String, model: Answer, count: Int): Answer {
        val words = normalize(transcript).replaceFirst(greetings, "")
        val language = if (words.any { it in '\u0600'..'\u06ff' }) "ar" else model.language
        fun result(action: String, query: String = "", choice: Int = 0) = Answer(action, query, choice, language)
        if (words.isBlank() || courtesy.matches(words) || question.containsMatchIn(words) || deny.containsMatchIn(words)) return result("none")
        if (words in setOf("نعم", "ايه", "اجل", "oui", "yes")) return result("yes")
        if (stop.containsMatchIn(words)) return result("stop")
        val wantsOpen = youtube.containsMatchIn(words) && (open.containsMatchIn(words) ||
            words.startsWith("شغل") && youtube.replace(words, "").trim() in setOf("شغل", "شغل لي"))
        val body = if (wantsOpen) words.substringAfter(youtube.find(words)!!.value).trim() else youtube.replace(words, "").trim()
        val subject = body.replace(play, "").trim().removePrefix("لي ").trim()
        val previous = !search.containsMatchIn(words) && last.containsMatchIn(words) &&
            (play.containsMatchIn(body) || model.action in setOf("continue", "restart")) &&
            (history.containsMatchIn(words) || genericLast.matches(subject) || model.action in setOf("continue", "restart"))
        val explicitResume = resume.containsMatchIn(body) && (body.split(" ").size <= 2 || model.action == "continue")
        if (previous || !search.containsMatchIn(words) && (explicitResume || restart.containsMatchIn(body) && model.action == "restart"))
            return result(if (restart.containsMatchIn(words)) "restart" else "continue").copy(openFirst = wantsOpen)
        if (wantsOpen && body in setOf("", "من فضلك", "لو سمحت", "please", "s il te plait")) return result("open")
        if (model.action == "choose" && model.choice in 1..count) {
            val spoken = words.split(" ").mapNotNull { ordinals[it] }.distinct().singleOrNull()
            if (spoken == model.choice) return result("choose", choice = spoken)
        }
        if (model.action in setOf("louder", "quieter")) return result(model.action)
        val query = model.query.trim().take(180)
        val topic = youtube.replace(normalize(query), "").trim()
        if (topic.isNotEmpty() && !emptyRequest.matches(topic) && !courtesy.matches(topic)) {
            if (model.action == "suggest" || search.containsMatchIn(words) && !play.containsMatchIn(body)) return result("suggest", query)
            val terms = subject.split(' ').filterNot { it in setOf("video", "فيديو", "علي", "عن", "لي", "من", "the", "une") }
            val matchesTopic = topic.split(' ').any { it.length >= 2 && it in terms }
            if (model.action == "play" && play.containsMatchIn(body) && !emptyRequest.matches(subject))
                return result(if (matchesTopic) "play" else "suggest", query)
            // A title without a play verb can be offered for an explicit choice.
            if (model.action == "play" && !wantsOpen && topic in words) return result("suggest", query)
        }
        return result(if (wantsOpen) "open" else "none")
    }
}

/** One repair prompt per wake, with a hard upper bound even for repeated valid follow-ups. */
class Conversation {
    private var turns = 0
    private var repaired = false
    fun nextTurn() = ++turns <= 4
    fun allowRepair() = (!repaired && turns < 4).also { repaired = true }
    val canAsk get() = turns < 4
}

/** A sent link alone does not demonstrate that the user watched it. */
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
