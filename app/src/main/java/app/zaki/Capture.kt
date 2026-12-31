package app.zaki

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A short in-memory overlap keeps the start of a command delivered in the same breath as the name. */
class Overlap {
    private val recent = ArrayDeque<ShortArray>()
    fun keep(buf: ShortArray, size: Int) {
        if (recent.size == 14) recent.removeFirst()
        recent.addLast(buf.copyOf(size))
    }
    fun take() = recent.toList().also { recent.clear() }
}

class Capture(room: Room, overlap: List<ShortArray> = emptyList()) {
    private val output = ByteArrayOutputStream()
    private val end = Endpointer(room, if (overlap.isEmpty()) 70 else 11)
    init { overlap.forEach { append(it, it.size) } }

    private fun append(buf: ShortArray, n: Int) {
        val bytes = ByteBuffer.allocate(n * 2).order(ByteOrder.LITTLE_ENDIAN)
        bytes.asShortBuffer().put(buf, 0, n)
        output.write(bytes.array())
    }
    fun add(buf: ShortArray, n: Int): Boolean {
        append(buf, n)
        return end.done(buf, n)
    }
    fun speech() = if (end.spoke) output.toByteArray() else null
}
