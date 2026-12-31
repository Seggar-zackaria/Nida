package app.zaki

/** Only warn about lost connectivity during an observed YouTube session. */
class Following {
    enum class News { CUT, BACK }
    private var playing = false
    private var cut = false
    private var quiet = 0

    fun look(sound: Boolean, online: () -> Boolean): News? {
        if (sound) {
            playing = true
            cut = false
            quiet = 0
        } else if (playing && !online()) {
            playing = false
            cut = true
            return News.CUT
        } else if (cut && online()) {
            cut = false
            return News.BACK
        } else if (playing && ++quiet == 30) playing = false
        return null
    }
}
