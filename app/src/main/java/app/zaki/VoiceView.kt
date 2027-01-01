package app.zaki

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Shader
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import android.widget.Button
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.createBitmap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class VoiceView(context: Context, attributes: AttributeSet?) : View(context, attributes) {
    enum class Mood(val swell: Float, val speed: Float, val hearing: Float, val brightness: Float) {
        ASLEEP(0f, 0f, 0f, -0.34f),
        WAITING(0.10f, 0.35f, 0.22f, 0f),
        LISTENING(0.14f, 0.8f, 0.55f, 0.12f),
        THINKING(0.30f, 1.7f, 0f, 0.05f),
        SPEAKING(0.22f, 1.1f, 0f, 0.12f)
    }

    var mood = Mood.ASLEEP
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    var loudness: () -> Float = { 0f }

    private val palette = resources.getIntArray(R.array.voice_palette)
    private val corners = FloatArray(DOTS * 8)
    private val colors = IntArray(DOTS * 4)
    private val density = resources.displayMetrics.density
    private val paint = Paint().apply { shader = BitmapShader(roundDot(), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
    private var swell = 0f
    private var brightness = Mood.ASLEEP.brightness
    private var heard = 0f
    private var phase = 0f
    private var drawnAt = 0L
    private var radius = 0f
    private var middle = 0f

    override fun getAccessibilityClassName(): CharSequence = Button::class.java.name

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        advance()
        placeDots()
        canvas.drawVertices(Canvas.VertexMode.TRIANGLES, corners.size, corners, 0, TEXTURE, 0, colors, 0, INDICES, 0, INDICES.size, paint)
        if (ValueAnimator.areAnimatorsEnabled() && !isSettled()) postInvalidateDelayed(FRAME_MS)
    }

    private fun isSettled() = mood == Mood.ASLEEP && swell < 0.002f

    private fun advance() {
        val now = SystemClock.uptimeMillis()
        val seconds = (now - drawnAt).coerceIn(0, 100) / 1000f
        drawnAt = now
        glide(seconds)
        if (!ValueAnimator.areAnimatorsEnabled()) {
            swell = mood.swell
            brightness = mood.brightness
            return
        }
        val target = loudness() * mood.hearing
        heard += (target - heard) * (seconds * if (target > heard) 18f else 4f).coerceAtMost(1f)
        swell += (mood.swell - swell) * (seconds * 3f).coerceAtMost(1f)
        brightness += (mood.brightness - brightness) * (seconds * 3f).coerceAtMost(1f)
        phase += seconds * (0.15f + mood.speed + heard * 2f) * if (isSettled()) 0f else 1f
    }

    private fun glide(seconds: Float) {
        val wanted = minOf(width * 0.33f, height * 0.33f, MAX_RADIUS_DP * density)
        val pace = if (radius == 0f || !ValueAnimator.areAnimatorsEnabled()) 1f else (seconds * 7f).coerceAtMost(1f)
        radius += (wanted - radius) * pace
        middle += (height / 2f - middle) * pace
    }

    private fun placeDots() {
        val turnCos = cos(phase * 0.22f)
        val turnSin = sin(phase * 0.22f)
        val acrossCos = cos(phase * 0.8f)
        val acrossSin = sin(phase * 0.8f)
        val downCos = cos(phase * 1.3f)
        val downSin = sin(phase * 1.3f)
        val flareCos = cos(phase * 3f)
        val flareSin = sin(phase * 3f)
        for (ring in 0 until RINGS) {
            val height = RING_HEIGHT[ring]
            val bend = phase + sin(1.9f * height + phase * 0.7f)
            val bendCos = cos(bend)
            val bendSin = sin(bend)
            val ringFlare = sin(4f * height - phase * 2f) * heard
            for (dot in ring * SPOKES until (ring + 1) * SPOKES) {
                val x = SPHERE_X[dot]
                val z = SPHERE_Z[dot]
                val wave = (LONG.sin[dot] * bendCos + LONG.cos[dot] * bendSin) * (ACROSS.cos[dot] * acrossCos + ACROSS.sin[dot] * acrossSin) +
                    0.45f * (DOWN.sin[dot] * downCos - DOWN.cos[dot] * downSin)
                val crest = (wave + 0.6f).coerceAtLeast(0f)
                val flare = crest * abs((FLARE.sin[dot] * flareCos + FLARE.cos[dot] * flareSin) * ringFlare)
                val lift = (swell * wave + flare).coerceAtMost(MAX_LIFT)
                val reach = 1f + lift
                val turnedZ = (z * turnCos - x * turnSin) * reach
                val y = height * reach
                place(dot, (x * turnCos + z * turnSin) * reach, y * TILT_COS - turnedZ * TILT_SIN,
                    turnedZ * TILT_COS + y * TILT_SIN, lift)
            }
        }
    }

    private fun place(dot: Int, x: Float, y: Float, depth: Float, lift: Float) {
        val perspective = radius / (1f - depth * 0.16f)
        val light = 0.36f + depth * 0.46f + lift * 0.9f + brightness
        val shade = (light * palette.size).toInt().coerceIn(0, palette.lastIndex)
        val half = density * (0.6f + shade * 0.105f)
        val left = width / 2f + x * perspective - half
        val top = middle + y * perspective - half
        val right = left + half * 2
        val bottom = top + half * 2
        val at = dot * 8
        corners[at] = left
        corners[at + 1] = top
        corners[at + 2] = right
        corners[at + 3] = top
        corners[at + 4] = right
        corners[at + 5] = bottom
        corners[at + 6] = left
        corners[at + 7] = bottom
        colors.fill(palette[shade], dot * 4, dot * 4 + 4)
    }

    private class Pattern(angle: (Float, Float, Float) -> Float) {
        val sin = FloatArray(DOTS) { sin(angle(SPHERE_X[it], RING_HEIGHT[it / SPOKES], SPHERE_Z[it])) }
        val cos = FloatArray(DOTS) { cos(angle(SPHERE_X[it], RING_HEIGHT[it / SPOKES], SPHERE_Z[it])) }
    }

    private companion object {
        const val RINGS = 60
        const val SPOKES = 112
        const val DOTS = RINGS * SPOKES
        const val FRAME_MS = 33L
        const val MAX_RADIUS_DP = 190f
        const val MAX_LIFT = 0.42f
        const val TILT_COS = 0.921f
        const val TILT_SIN = 0.389f
        const val DOT_PIXELS = 16f

        val RING_HEIGHT = FloatArray(RINGS) { cos(PI * (it + 0.5) / RINGS).toFloat() }
        val SPHERE_X = FloatArray(DOTS) { (sin(PI * (it / SPOKES + 0.5) / RINGS) * cos(2 * PI * (it % SPOKES) / SPOKES)).toFloat() }
        val SPHERE_Z = FloatArray(DOTS) { (sin(PI * (it / SPOKES + 0.5) / RINGS) * sin(2 * PI * (it % SPOKES) / SPOKES)).toFloat() }
        val LONG = Pattern { x, _, _ -> 2.3f * x }
        val ACROSS = Pattern { _, _, z -> 1.7f * z }
        val DOWN = Pattern { x, y, _ -> 3.9f * y + 2f * x }
        val FLARE = Pattern { x, _, z -> 5f * x + 3f * z }

        val TEXTURE = FloatArray(DOTS * 8) { if (it % 8 in setOf(2, 4, 5, 7)) DOT_PIXELS else 0f }
        val INDICES = ShortArray(DOTS * 6) { (it / 6 * 4 + intArrayOf(0, 1, 2, 0, 2, 3)[it % 6]).toShort() }

        fun roundDot(): Bitmap = createBitmap(DOT_PIXELS.toInt(), DOT_PIXELS.toInt()).applyCanvas {
            drawCircle(DOT_PIXELS / 2, DOT_PIXELS / 2, DOT_PIXELS / 2 - 1, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        }
    }
}
