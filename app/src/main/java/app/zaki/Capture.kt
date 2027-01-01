package app.zaki

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class Overlap {
    private val recent = ArrayDeque<ShortArray>()
    fun keep(buffer: ShortArray, size: Int) {
        if (recent.size == 14) recent.removeFirst()
        recent.addLast(buffer.copyOf(size))
    }
    fun clear() = recent.clear()
    fun take() = recent.toList().also { recent.clear() }
}

class Capture(private val end: Endpointer, overlap: List<ShortArray> = emptyList()) {
    private val output = ByteArrayOutputStream()
    val voiced get() = end.voiced
    val paused get() = end.paused
    init { overlap.forEach { append(it, it.size) } }

    private fun append(buffer: ShortArray, size: Int) {
        val bytes = ByteBuffer.allocate(size * 2).order(ByteOrder.LITTLE_ENDIAN)
        bytes.asShortBuffer().put(buffer, 0, size)
        output.write(bytes.array())
    }
    fun add(buffer: ShortArray, size: Int): Boolean {
        append(buffer, size)
        return end.done(buffer, size)
    }
    fun speech() = if (end.spoke) output.toByteArray() else null
}

class Endpointer(private val room: Room, private val initialQuiet: Int = 70, private var ignore: Int = 0,
                 private var hush: Int = 0, private var ring: (() -> Unit)? = null) {
    private companion object {
        const val PAUSE_CHUNKS = 8
        const val BELL_ECHO_CHUNKS = 8
        const val END_OF_SPEECH_CHUNKS = 15
        const val MAX_RECORDING_CHUNKS = 150
    }

    private var chunks = 0
    private var quiet = 0
    var voiced = 0
        private set
    val spoke get() = voiced >= 2
    val paused get() = spoke && quiet == PAUSE_CHUNKS

    init { ringIfStill() }

    private fun ringIfStill() {
        if (hush < 2 || spoke) return
        (ring ?: return)()
        ring = null
        ignore = chunks + BELL_ECHO_CHUNKS
        quiet = 0
    }

    fun done(pcm: ShortArray, n: Int): Boolean {
        val loud = room.ratio(pcm, n) > 3
        chunks++
        hush = if (loud) 0 else hush + 1
        val voice = loud && chunks > ignore
        if (voice) voiced++
        quiet = if (voice) 0 else quiet + 1
        ringIfStill()
        return chunks >= MAX_RECORDING_CHUNKS || quiet >= if (spoke) END_OF_SPEECH_CHUNKS else initialQuiet
    }
}
