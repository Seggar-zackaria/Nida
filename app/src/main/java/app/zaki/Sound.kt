package app.zaki

import android.content.res.AssetManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

const val RATE = 16000
const val CHUNK = RATE / 10 // 100 ms

/** Loudness relative to the room. The floor drops at once to any quieter moment and creeps up 2% per chunk. */
class Room {
    private var floor = MIN_FLOOR

    fun ratio(pcm: ShortArray, n: Int): Double {
        var sum = 0.0
        for (i in 0 until n) sum += pcm[i].toDouble() * pcm[i]
        val rms = sqrt(sum / n)
        floor = minOf(rms, floor * 1.02).coerceAtLeast(MIN_FLOOR)
        return rms / floor
    }

    // Tuning knob for the tablet's microphone. Speech one metre away is roughly 80-150 on a compliant device.
    private companion object { const val MIN_FLOOR = 15.0 }
}

private val MODEL = OnlineModelConfig(
    transducer = OnlineTransducerModelConfig("encoder.onnx", "decoder.onnx", "joiner.onnx"),
    tokens = "tokens.txt",
    numThreads = 1,
)

/** Offline detector for the wake name. The neural network sleeps while the room is quiet. */
class WakeWord(private val assets: AssetManager, private val room: Room, learned: String = "") {
    /** The sounds of a name from [learn], or empty for the "Zaki" of keywords.txt. */
    var learned = learned
        set(value) {
            val replacement = spotter.createStream(value)
            field = value
            stream.release()
            stream = replacement
            before.clear()
            active = 0
        }
    private val spotter = KeywordSpotter(assets, KeywordSpotterConfig(
        modelConfig = MODEL,
        keywordsFile = "keywords.txt", // see "Tuning the wake name" in the README before changing it
        maxActivePaths = 8, // the default of 4 often loses the French and Arabic pronunciations
    ))
    private var stream = newStream()
    private val before = ArrayDeque<FloatArray>() // The quiet 800 ms before a sound: the model needs a run-up.
    private var active = 0

    /** Returns the name if it was just said: "zaki", or the number of a learned spelling. */
    fun heard(pcm: ShortArray, n: Int = pcm.size): String? {
        val samples = FloatArray(n) { pcm[it] / 32768f }
        if (room.ratio(pcm, n) > 2) {
            if (active == 0) { // A fresh start after quiet: leftovers from earlier sounds make it miss the name.
                stream.release()
                stream = newStream()
            }
            active = 15
        }
        if (active == 0) {
            if (before.size == 8) before.removeFirst()
            before.addLast(samples)
            return null
        }
        active--
        while (before.isNotEmpty()) stream.acceptWaveform(before.removeFirst(), RATE)
        stream.acceptWaveform(samples, RATE)
        while (spotter.isReady(stream)) {
            spotter.decode(stream)
            val name = spotter.getResult(stream).keyword
            if (name.isNotEmpty()) {
                spotter.reset(stream)
                if (learned.isEmpty() || name != "zaki") return name // a learned name replaces "Zaki"
            }
        }
        return null
    }

    private fun newStream() = spotter.createStream(learned)

    fun names(pcm: ShortArray) = (pcm.indices step CHUNK).mapNotNull { heard(pcm.copyOfRange(it, minOf(it + CHUNK, pcm.size))) }

    /**
     * Learns a new name from recordings of it, in any language, by writing down the sounds the model hears.
     * Returns false if it is too short, or cannot be told apart from [ordinary] speech.
     */
    fun learn(takes: List<ShortArray>, ordinary: List<ShortArray>): Boolean {
        val pause = ShortArray(RATE * 2) // long enough for [heard] to start afresh, as it does in a real room
        fun works() = takes.count { names(it + pause).isNotEmpty() } >= 2
        learned = ""
        if (works()) return true // it is "Zaki", which keywords.txt knows better
        val ears = OnlineRecognizer(assets, OnlineRecognizerConfig(modelConfig = MODEL, enableEndpoint = false,
            decodingMethod = "modified_beam_search", maxActivePaths = 8))
        val spellings = takes.map { take ->
            val s = ears.createStream("")
            s.acceptWaveform(FloatArray(take.size) { take[it] / 32768f }, RATE)
            while (ears.isReady(s)) ears.decode(s)
            ears.getResult(s).tokens.asList().also { s.release() }
        }.distinct().filter { it.size in 4..12 }.map { it.joinToString(" ") } // under four sounds would match everything
        ears.release()
        if (spellings.isEmpty()) return false
        // How sure to be of each spelling, in percent. The ones that wake up on ordinary speech become stricter, or go.
        val limits = spellings.associateWithTo(LinkedHashMap()) { 15 }
        for (limit in intArrayOf(30, 45, 0)) {
            learned = keywords(limits)
            val common = ordinary.flatMap { names(it + pause) }.distinct().map { limits.keys.elementAt(it.toInt()) }
            if (common.isEmpty()) break
            for (it in common) if (limit > 0) limits[it] = limit else limits -= it
        }
        learned = keywords(limits)
        return limits.isNotEmpty() && works()
    }

    private fun keywords(limits: Map<String, Int>) =
        limits.entries.withIndex().joinToString("/") { (i, it) -> "${it.key} :1.5 #0.${it.value} @$i" }

    fun release() {
        stream.release()
        spotter.release()
    }
}

/** Reads 16-bit mono WAV files, at any rate, as [RATE] samples. */
fun readWav(wav: ByteArray): ShortArray {
    val b = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
    val rate = b.getInt(24)
    val data = (12 until 200).first { String(wav, it, 4, Charsets.US_ASCII) == "data" } + 8
    val src = ShortArray((wav.size - data) / 2) { b.getShort(data + it * 2) }
    return ShortArray((src.size.toLong() * RATE / rate).toInt()) { src[(it.toLong() * rate / RATE).toInt()] }
}

/** Decides when a spoken answer has ended. */
class Endpointer(private val room: Room, private val initialQuiet: Int = 70) {
    private var chunks = 0
    private var voiced = 0
    private var quiet = 0
    var spoke = false
        private set

    /** Returns true when recording should stop: 1.5 s after speech, 7 s of nothing, or 15 s in total. */
    fun done(pcm: ShortArray, n: Int): Boolean {
        val loud = room.ratio(pcm, n) > 3
        chunks++
        quiet = if (loud) 0 else quiet + 1
        if (loud) voiced++
        spoke = voiced >= 2
        return chunks >= 150 || quiet >= if (spoke) 15 else initialQuiet
    }
}

/** Plays soft bell notes (in Hz), one after the other, and waits for them to finish. */
fun chime(vararg notes: Double) {
    val step = RATE * 14 / 100
    val pcm = ShortArray(step * notes.size + RATE * 3 / 10)
    notes.forEachIndexed { i, hz ->
        for (t in 0 until pcm.size - i * step) {
            val s = t.toDouble() / RATE
            val bell = sin(2 * PI * hz * s) * exp(-7 * s) + 0.3 * sin(4 * PI * hz * s) * exp(-12 * s)
            pcm[i * step + t] = (pcm[i * step + t] + 8000 * bell * minOf(1.0, t / 80.0)).toInt().toShort()
        }
    }
    val track = AudioTrack.Builder()
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
        .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
        .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.size * 2).build()
    track.write(pcm, 0, pcm.size)
    track.play()
    Thread.sleep(pcm.size * 1000L / RATE)
    track.release()
}
