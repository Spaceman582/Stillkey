package io.stillkey

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.*

/** Same single timeline and units as Dial.qml. */
data class Phase(val elapsed: Int) {
    fun phase(start: Int, length: Int) = ((elapsed - start).toFloat() / length).coerceIn(0f, 1f)
    fun ease(start: Int, length: Int): Float {
        val t = 1 - phase(start, length)
        return 1 - t * t * t
    }
    fun smooth(start: Int, length: Int): Float {
        val t = phase(start, length)
        return t * t * (3 - 2 * t)
    }
    val intro = ease(0, 320)
    val caption = ease(180, 400)
    val turn = -112 + 142 * smooth(90, 570) - 30 * smooth(720, 245)
    val lift = 1 - smooth(946, 95)
    val pulse = ease(1010, 310)
}

private fun Canvas.lockMark(p: Paint, side: Float, lift: Float, density: Float) {
    val stroke = max(2 * density, side * .065f)
    val x = side * .195f - stroke / 2
    val y = side * .24f - stroke / 2
    val center = -side * (.086f + lift * .095f)
    p.shader = null
    p.color = Color.rgb(13, 61, 55)
    p.style = Paint.Style.STROKE
    p.strokeWidth = stroke
    drawRoundRect(-x, center - y, x, center + y, x, x, p)
    p.style = Paint.Style.FILL
    val w = side * .285f
    drawRoundRect(-w, -.08f * side, w, .32f * side, w * .4f, w * .4f, p)
    p.color = Color.rgb(120, 228, 194)
    val r = w * .12f
    drawRoundRect(-r, side * .022f, r, side * .218f, r, r, p)
}

class Mark(context: Context) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(canvas: Canvas) {
        canvas.translate(width / 2f, height / 2f)
        val r = min(width, height) * .5f
        p.color = Color.rgb(129, 230, 193)
        canvas.drawRoundRect(-r, -r, r, r, .54f * r, .54f * r, p)
        canvas.lockMark(p, r * 2, 0f, resources.displayMetrics.density)
    }
}

class Dial(context: Context) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rings = floatArrayOf(1.32f, 1.12f, 1f, .77f, .70f, .52f)
    private var frame = Phase(1320)
    private lateinit var gradient: LinearGradient
    private var timeline: ValueAnimator? = null
    var overlays: (Phase) -> Unit = {}

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val r = min(w, h) / 1.33f * .225f
        gradient = LinearGradient(0f, -r, 0f, r, Color.rgb(172, 255, 222), Color.rgb(86, 206, 169), Shader.TileMode.CLAMP)
    }

    fun seek(ms: Int) {
        frame = Phase(ms)
        overlays(frame)
        invalidate()
    }

    fun play() {
        timeline?.cancel()
        if (!ValueAnimator.areAnimatorsEnabled()) { seek(1320); return }
        seek(0)
        timeline = ValueAnimator.ofInt(0, 1320).apply {
            duration = 1320
            interpolator = LinearInterpolator()
            addUpdateListener { seek(it.animatedValue as Int) }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        timeline?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val f = frame
        val d = min(width, height) / 1.33f
        // Scale the desktop's fixed pixel details with its 303 px reference face.
        val density = d / 303f
        canvas.translate(width * .5f, height * .5f)
        fun paint(rgb: Int, opacity: Float, stroke: Float = 0f) {
            p.style = if (stroke > 0) Paint.Style.STROKE else Paint.Style.FILL
            p.strokeWidth = stroke
            p.color = rgb
            p.alpha = (255 * opacity).roundToInt()
        }
        rings.forEachIndexed { index, ratio ->
            val alpha = f.ease((5 - index) * 47, 430)
            val scale = .8f + .2f * alpha
            val radius = d * ratio * scale / 2
            if (index == 4) {
                paint(0x144d46, alpha)
                canvas.drawCircle(0f, 0f, radius, p)
            }
            paint(if (ratio > 1) 0x1c514b else 0x35756b, alpha, density * scale)
            canvas.drawCircle(0f, 0f, radius - p.strokeWidth / 2, p)
        }
        canvas.save()
        val scale = .90f + .10f * f.ease(45, 465)
        val alpha = f.ease(45, 320)
        canvas.scale(scale, scale)
        canvas.rotate(f.turn)
        repeat(72) {
            val major = it % 6 == 0
            val half = density * (if (major) 1.5f else .5f)
            paint(if (major) 0x8deacc else 0x549589, alpha)
            canvas.drawRoundRect(-half, -.465f * d, half, (if (major) -.402f else -.438f) * d,
                density * 2, density * 2, p)
            canvas.rotate(5f)
        }
        paint(0x8df1c8, alpha)
        canvas.drawCircle(0f, -.32f * d, 5 * density, p)
        paint(0x8df1c8, alpha * .2f * (1 - f.pulse))
        canvas.drawCircle(0f, -.32f * d, 12 * density, p)
        canvas.restore()

        val r = d * .225f
        val zoom = .78f + .22f * f.ease(0, 390) - .035f * sin(PI * f.phase(975, 190)).toFloat()
        canvas.save()
        canvas.scale(zoom, zoom)
        canvas.saveLayerAlpha(-r, -r, r, r, (255 * f.intro).roundToInt())
        paint(0xffffff, 1f)
        p.shader = gradient
        canvas.drawCircle(0f, 0f, r, p)
        canvas.lockMark(p, 2 * r * .79f, f.lift, density)
        canvas.restore()
        canvas.restore()
        val pulse = 1 + .68f * f.pulse
        paint(0xacffde, .66f * f.smooth(995, 50) * (1 - f.phase(1030, 290)), 1.5f * density * pulse)
        canvas.drawCircle(0f, 0f, r * pulse - p.strokeWidth / 2, p)
    }
}
