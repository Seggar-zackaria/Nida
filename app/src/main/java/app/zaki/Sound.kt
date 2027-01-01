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
const val CHUNK = RATE / 10

class Room(private val onSound: (Double) -> Unit = {}) {
    private var floor = MIN_FLOOR

    fun ratio(pcm: ShortArray, n: Int): Double {
        var sum = 0.0
        for (i in 0 until n) sum += pcm[i].toDouble() * pcm[i]
        val rms = sqrt(sum / n)
        floor = minOf(rms, floor * 1.02).coerceAtLeast(MIN_FLOOR)
        return (rms / floor).also(onSound)
    }

    private companion object { const val MIN_FLOOR = 15.0 }
}

private val MODEL = OnlineModelConfig(
    transducer = OnlineTransducerModelConfig("encoder.onnx", "decoder.onnx", "joiner.onnx"),
    tokens = "tokens.txt",
    numThreads = 1,
)

class WakeWord(private val assets: AssetManager, private val room: Room, learned: String = "") {
    var learned = learned
        set(value) {
            val replacement = spotter.createStream(value)
            field = value
            stream.release()
            stream = replacement
            quietHistory.clear()
            remainingActiveChunks = 0
        }
    private val spotter = KeywordSpotter(assets, KeywordSpotterConfig(
        modelConfig = MODEL,
        keywordsFile = "keywords.txt",
        maxActivePaths = 16,
    ))
    private var stream = newStream()
    private val quietHistory = ArrayDeque<FloatArray>()
    private var remainingActiveChunks = 0

    private companion object {
        const val ACTIVE_CHUNKS = 15
        const val UNUSED = "none"
        const val GROUP = 8
        const val FEW = 5
        const val ENOUGH = 5
        const val GOOD_RECALL = 0.85
        const val FAIR_RECALL = 0.5
        const val STRICT = ":1.2 #0.10"
        const val GUARDED = ":1.5 #0.10"
        const val CURIOUS = ":1.5 #0.05"
        const val PAUSE = RATE * 16 / 10
    }

    fun heard(pcm: ShortArray, n: Int = pcm.size): String? {
        val samples = FloatArray(n) { pcm[it] / 32768f }
        if (room.ratio(pcm, n) > 2) {
            if (remainingActiveChunks == 0) {
                stream.release()
                stream = newStream()
            }
            remainingActiveChunks = ACTIVE_CHUNKS
        }
        if (remainingActiveChunks == 0) {
            if (quietHistory.size == 8) quietHistory.removeFirst()
            quietHistory.addLast(samples)
            return null
        }
        remainingActiveChunks--
        while (quietHistory.isNotEmpty()) stream.acceptWaveform(quietHistory.removeFirst(), RATE)
        stream.acceptWaveform(samples, RATE)
        while (spotter.isReady(stream)) {
            spotter.decode(stream)
            val name = spotter.getResult(stream).keyword
            if (name.isNotEmpty()) {
                spotter.reset(stream)
                if (name != UNUSED) return name
            }
        }
        return null
    }

    private fun newStream() = spotter.createStream(learned)

    val quietChunks get() = ACTIVE_CHUNKS - 1 - remainingActiveChunks

    fun names(pcm: ShortArray) = (pcm.indices step CHUNK).mapNotNull { heard(pcm.copyOfRange(it, minOf(it + CHUNK, pcm.size))) }

    fun learn(candidates: List<String>, takes: List<ShortArray>, ordinary: List<ShortArray>): Boolean {
        val fewest = maxOf(Pronunciation.FEWEST_SOUNDS, (candidates.minOfOrNull(::soundCount) ?: return false) - 1)
        val spellings = (candidates + recognizePronunciations(takes).filter { soundCount(it) >= fewest }).distinct()
        val useful = wakeUps(spellings, takes, CURIOUS).entries.sortedByDescending { it.value }.map { it.key }.take(GROUP * 2)
        if (takes.isEmpty()) {
            val untested = quietOnes(candidates, ordinary, STRICT).take(GROUP)
            learned = keywords(untested, STRICT)
            return untested.isNotEmpty()
        }
        val attempts = ArrayList<Pair<String, Double>>()
        for (strictness in listOf(STRICT, GUARDED)) {
            val quiet = quietOnes(useful, ordinary, strictness)
            for (chosen in listOf(quiet.take(FEW), quiet.take(GROUP)).filter { it.isNotEmpty() }.distinct()) {
                learned = keywords(chosen, strictness)
                attempts += learned to takes.count { names(it + ShortArray(PAUSE)).isNotEmpty() } / takes.size.toDouble()
                if (attempts.last().second >= GOOD_RECALL) break
            }
            if (attempts.any { it.second >= GOOD_RECALL }) break
        }
        val (best, recall) = attempts.maxByOrNull { it.second } ?: return false
        learned = best
        return recall >= FAIR_RECALL
    }

    private fun quietOnes(spellings: List<String>, ordinary: List<ShortArray>, strictness: String) =
        spellings.chunked(GROUP).fold(emptyList<String>()) { found, group ->
            if (found.size >= ENOUGH) found else found + (group - wakeUps(group, ordinary, strictness).keys)
        }

    private fun soundCount(spelling: String) = spelling.count { it == ' ' } + 1

    private fun wakeUps(spellings: List<String>, clips: List<ShortArray>, strictness: String): Map<String, Int> {
        val counts = HashMap<String, Int>()
        for (group in spellings.chunked(GROUP)) {
            learned = keywords(group, strictness)
            for (clip in clips) names(clip + ShortArray(PAUSE)).distinct().forEach { counts.merge(group[it.toInt()], 1, Int::plus) }
        }
        return counts
    }

    private fun recognizePronunciations(takes: List<ShortArray>): List<String> {
        val config = OnlineRecognizerConfig(
            modelConfig = MODEL,
            enableEndpoint = false,
            decodingMethod = "modified_beam_search",
            maxActivePaths = 8
        )
        val recognizer = OnlineRecognizer(assets, config)
        try {
            return takes.map { samples ->
                val input = recognizer.createStream("")
                try {
                    input.acceptWaveform(FloatArray(samples.size) { samples[it] / 32768f }, RATE)
                    while (recognizer.isReady(input)) recognizer.decode(input)
                    recognizer.getResult(input).tokens.toList()
                } finally {
                    input.release()
                }
            }.distinct().filter { it.size in Pronunciation.FEWEST_SOUNDS..12 }.map { it.joinToString(" ") }
        } finally {
            recognizer.release()
        }
    }

    private fun keywords(spellings: List<String>, strictness: String) =
        spellings.withIndex().joinToString("/") { (index, sounds) -> "$sounds $strictness @$index" }

    fun release() {
        stream.release()
        spotter.release()
    }
}

fun openWav(wav: ByteArray): Pair<ShortArray, Int> {
    val b = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
    val data = (12 until 200).first { String(wav, it, 4, Charsets.US_ASCII) == "data" } + 8
    val size = b.getInt(data - 4).toUInt().coerceAtMost((wav.size - data).toUInt()).toInt()
    return ShortArray(size / 2) { b.getShort(data + it * 2) } to b.getInt(24)
}

internal fun toWav(samples: ShortArray, rate: Int): ByteArray {
    val body = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
    body.asShortBuffer().put(samples)
    return wavHeader(body.capacity(), rate) + body.array()
}

internal fun splitAtPauses(samples: ShortArray, rate: Int, letters: List<Int>): List<ShortArray>? {
    val frame = rate / FRAMES_PER_SECOND
    val sounding = soundingFrames(samples, frame)
    val pauses = pausesBetween(sounding).sortedByDescending { it.count() }
    val cuts = pauses.take(letters.size - 1).sortedBy { it.first }
    val longestIgnored = pauses.drop(cuts.size).firstOrNull()?.count() ?: 0
    val shortestAccepted = maxOf(FRAMES_PER_SECOND * 0.7, longestIgnored * 1.5)
    if (cuts.size < letters.size - 1 || cuts.any { it.count() < shortestAccepted }) return null
    val margin = FRAMES_PER_SECOND / 10
    val takes = (listOf(0) + cuts.map { it.last - margin }).zip(cuts.map { it.first + margin } + sounding.size) { start, end -> start until end }
    val spoken = takes.map { take -> take.count { sounding[it] } }
    val usualPace = spoken.sum().toDouble() / letters.sum()
    val plausible = spoken.zip(letters).all { (duration, length) -> duration / (length * usualPace) in 0.6..1.7 }
    return if (plausible) takes.map { samples.copyOfRange(it.first * frame, (it.last + 1) * frame) } else null
}

private const val FRAMES_PER_SECOND = 50

private fun soundingFrames(samples: ShortArray, frame: Int): BooleanArray {
    val levels = DoubleArray(samples.size / frame) { index ->
        sqrt((0 until frame).sumOf { samples[index * frame + it].toDouble().let { value -> value * value } } / frame)
    }
    val quiet = maxOf(60.0, (levels.maxOrNull() ?: 0.0) * 0.02)
    return BooleanArray(levels.size) { levels[it] >= quiet }
}

private fun pausesBetween(sounding: BooleanArray): List<IntRange> = sounding.indices.filter { sounding[it] }
    .zipWithNext().filter { (before, after) -> after - before > 1 }.map { (before, after) -> before + 1 until after }

fun readWav(wav: ByteArray): ShortArray {
    val (src, rate) = openWav(wav)
    return ShortArray((src.size.toLong() * RATE / rate).toInt()) { src[(it.toLong() * rate / RATE).toInt()] }
}

fun chime(vararg notes: Double) {
    val step = RATE * 9 / 100
    val pcm = ShortArray(step * notes.size + RATE * 2 / 10)
    notes.forEachIndexed { i, hz ->
        for (t in 0 until pcm.size - i * step) {
            val s = t.toDouble() / RATE
            val bell = sin(2 * PI * hz * s) * exp(-10 * s) + 0.3 * sin(4 * PI * hz * s) * exp(-16 * s)
            pcm[i * step + t] = (pcm[i * step + t] + 8000 * bell * minOf(1.0, t / 80.0)).toInt().toShort()
        }
    }
    playAudio(pcm, RATE)
}

fun playAudio(pcm: ShortArray, rate: Int) {
    val track = AudioTrack.Builder()
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
        .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
        .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.size * 2).build()
    try {
        track.write(pcm, 0, pcm.size)
        track.play()
        Thread.sleep(pcm.size * 1000L / rate + 100)
    } finally {
        track.release()
    }
}
