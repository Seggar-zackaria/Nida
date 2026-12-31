package app.zaki

/** The detector consumes pronunciations, independently of the cloud provider. */
object WakeNames {
    const val DEFAULT = "Zaki"
    const val CUSTOM = "trained"
    const val LABEL = "wake_label"
    private fun variants(vararg phones: String) = phones.mapIndexed { index, text ->
        "$text :1.5 #0.20 @$index"
    }.joinToString("/")

    val presets = linkedMapOf(
        DEFAULT to "",
        "Gemini" to variants("JH EH1 M AH0 N AY2", "JH EH1 M IH0 N AY1", "JH EH1 M IY0 N IY0", "ZH EH1 M IY0 N IY0"),
        "GPT" to variants("JH IY1 P IY1 T IY1", "JH IY1 B IY1 T IY1", "ZH EY1 P EY1 T EY1")
    )
}
