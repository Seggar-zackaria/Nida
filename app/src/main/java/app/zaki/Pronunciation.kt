package app.zaki

import java.text.Normalizer

internal object Pronunciation {
    const val FEWEST_SOUNDS = 4
    private const val MOST_VARIANTS = 32
    private const val VOWELS = "aeiouy"

    private class Sound(val choices: List<String>) {
        val isVowel get() = choices.first().let { it.isNotEmpty() && it.last() == '*' }
    }

    private fun sound(vararg choices: String) = Sound(choices.toList())

    private val latin = linkedMapOf(
        "sch" to sound("SH"), "tch" to sound("CH"), "eau" to sound("OW*"), "ain" to sound("EH* N", "AY* N"), "ein" to sound("EY* N"),
        "ou" to sound("UW*", "UH*"), "oo" to sound("UW*"), "ee" to sound("IY*"), "ai" to sound("EH*", "AY*"), "ay" to sound("AY*", "EY*"),
        "ei" to sound("EY*"), "ey" to sound("EY*"), "au" to sound("OW*", "AW*"), "aw" to sound("AW*"), "oi" to sound("W AA*", "OY*"), "eu" to sound("ER*", "AH*"),
        "ia" to sound("Y AA*", "IY0 AA*", "Y AE*"), "ie" to sound("IY*"), "io" to sound("Y OW*", "IY0 OW*"),
        "aa" to sound("AA*", "AE*"), "ii" to sound("IY*"), "uu" to sound("UW*"),
        "ch" to sound("SH", "CH"), "sh" to sound("SH"), "kh" to sound("K", "HH"), "gh" to sound("G", "R"), "th" to sound("T", "TH"), "dh" to sound("D", "DH"),
        "dj" to sound("JH"), "gn" to sound("N Y"), "ph" to sound("F"), "qu" to sound("K", "K W"), "ck" to sound("K"),
        "a" to sound("AA*", "AE*", "EH*"), "e" to sound("EH*", "AH*"), "i" to sound("IY*", "IH*"), "o" to sound("OW*", "AO*"), "u" to sound("UW*", "UH*"),
        "b" to sound("B"), "c" to sound("K", "S"), "d" to sound("D"), "f" to sound("F"), "g" to sound("G", "JH"), "h" to sound("HH", ""), "j" to sound("JH", "ZH"),
        "k" to sound("K"), "l" to sound("L"), "m" to sound("M"), "n" to sound("N"), "p" to sound("P"), "q" to sound("K"), "r" to sound("R"), "s" to sound("S", "Z"),
        "t" to sound("T"), "v" to sound("V"), "w" to sound("W"), "x" to sound("K S"), "y" to sound("Y"), "z" to sound("Z"),
        "3" to sound("", "AA*"), "7" to sound("HH"), "9" to sound("K", "G"), "5" to sound("K", "HH")
    )
    private val arabic = mapOf(
        'ا' to sound("AA*", "AE*", "EH*"), 'آ' to sound("AA*", "AE*"), 'ى' to sound("AA*", "AE*"), 'و' to sound("UW*", "OW*"), 'ي' to sound("IY*", "IH*"),
        'َ' to sound("AE*", "AA*", "EH*"), 'ِ' to sound("IY*", "IH*"), 'ُ' to sound("UW*", "UH*"), 'ة' to sound("AH*", "AE*"),
        'ب' to sound("B"), 'ت' to sound("T"), 'ث' to sound("T", "TH"), 'ج' to sound("JH", "ZH", "G"), 'ح' to sound("HH"), 'خ' to sound("K", "HH"), 'د' to sound("D"),
        'ذ' to sound("D", "Z"), 'ر' to sound("R"), 'ز' to sound("Z"), 'س' to sound("S"), 'ش' to sound("SH"), 'ص' to sound("S"), 'ض' to sound("D"), 'ط' to sound("T"),
        'ظ' to sound("Z", "D"), 'ع' to sound("", "AA*"), 'غ' to sound("G", "R"), 'ف' to sound("F"), 'ق' to sound("K", "G"), 'ك' to sound("K"), 'ل' to sound("L"),
        'م' to sound("M"), 'ن' to sound("N"), 'ه' to sound("HH", "")
    )
    private val unwrittenVowel = sound("AE*", "IH*", "AA*", "EH*")
    private val touchingOrNot = sound("", "AE*", "IH*")
    private val endingA = sound("AH*", "AA*", "AE*")

    fun variants(name: String): List<String> = name.trim().split(Regex("\\s+")).filter(String::isNotEmpty)
        .map { word -> if (word.any { it in '\u0600'..'\u06ff' }) arabicSounds(word) else latinSounds(word) }
        .reduceOrNull { before, after -> before + after }.orEmpty().let(::combine)

    private fun latinSounds(word: String): List<Sound> {
        val text = Normalizer.normalize(word.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").replace(Regex("(.)\\1")) {
            if (it.value[0] in VOWELS) it.value else it.groupValues[1]
        }.replace(Regex("(?<=[^aeiouy]|i|ou)e$"), "")
        val sounds = ArrayList<Sound>()
        var at = 0
        while (at < text.length) {
            val vowelY = text[at] == 'y' && (at == text.lastIndex || text[at + 1] !in VOWELS)
            val spelling = latin.keys.firstOrNull { text.startsWith(it, at) }
            if (vowelY) sounds += sound("IY*", "IH*") else spelling?.let { sounds += latin.getValue(it) }
            at += if (vowelY) 1 else spelling?.length ?: 1
        }
        if (text.endsWith("a") && sounds.size > 2 && !text.endsWith("ia")) sounds[sounds.lastIndex] = endingA
        return sounds
    }

    private fun arabicSounds(word: String): List<Sound> {
        val letters = word.replace(Regex("[ـّْءئؤ]"), "").replace('أ', 'ا').replace('إ', 'ا').replace(Regex("^ال(?=.{3})"), "")
        val sounds = ArrayList<Sound>()
        letters.forEachIndexed { index, letter ->
            val next = letters.getOrNull(index + 1)
            val glide = (letter == 'ي' || letter == 'و') && (index == 0 || next in listOf('ا', 'ة', 'َ', 'ى', 'و', 'ي') && next != letter)
            val current = if (glide) sound(if (letter == 'ي') "Y" else "W") else arabic[letter] ?: return@forEachIndexed
            if (sounds.isNotEmpty() && !sounds.last().isVowel && !current.isVowel) {
                val betweenVowels = sounds.getOrNull(sounds.lastIndex - 1)?.isVowel == true && (next != null && next in "اويىةَُِ")
                sounds += if (betweenVowels) touchingOrNot else unwrittenVowel
            }
            sounds += current
        }
        if (letters.lastOrNull() in "اىة".toSet() && sounds.size > 2) sounds[sounds.lastIndex] = endingA
        return sounds
    }

    private fun combine(sounds: List<Sound>): List<String> {
        var partial = listOf(0 to emptyList<String>())
        for (sound in sounds) partial = partial.flatMap { (cost, spelled) ->
            sound.choices.mapIndexed { rank, choice -> cost + rank to spelled + choice.split(" ").filter(String::isNotEmpty) }
        }.sortedBy { it.first }.take(MOST_VARIANTS * 2)
        return partial.map { it.second }.filter { it.size >= FEWEST_SOUNDS }.flatMap(::stresses).distinct().take(MOST_VARIANTS)
    }

    private fun stresses(sounds: List<String>): List<String> {
        val vowels = sounds.indices.filter { sounds[it].endsWith("*") }
        if (vowels.isEmpty()) return listOf(sounds.joinToString(" "))
        fun spelled(stressed: Int, unstressed: (String) -> String) =
            sounds.mapIndexed { index, sound -> if (index == stressed) sound.replace("*", "1") else unstressed(sound) }.joinToString(" ")
        fun plain(sound: String) = sound.replace("*", "0")
        fun reduced(sound: String) = if (sound in listOf("AA*", "AE*", "EH*")) "AH0" else plain(sound)
        return listOf(spelled(vowels.first(), ::plain), spelled(vowels.last(), ::reduced), spelled(vowels.last(), ::plain), spelled(vowels.first(), ::reduced)).distinct()
    }
}
