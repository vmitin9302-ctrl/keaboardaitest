package io.keaboard.ai.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Живой слой над фото: сияние, неоновый пульс или частицы.
 *
 * Рисуем на Canvas с ValueAnimator и ограничением ~30 кадров в секунду.
 * Аниматор останавливается, когда клавиатура не видна: в фоне батарею не тратим.
 */
class LiveBackgroundView(context: Context) : View(context) {

    private var effect: LiveEffect = LiveEffect.NONE
    private var accent: Int = Color.WHITE
    private var trail: Int = Color.WHITE

    private var animator: ValueAnimator? = null
    private var phase = 0f
    private var lastFrameAt = 0L

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val particles = ArrayList<Particle>()

    fun setEffect(effect: LiveEffect, accent: Int, trail: Int) {
        this.effect = effect
        this.accent = accent
        this.trail = trail
        if (effect == LiveEffect.NONE) {
            pause()
        } else if (isShown) {
            resume()
        }
        invalidate()
    }

    fun pause() {
        animator?.cancel()
        animator = null
    }

    fun resume() {
        if (effect == LiveEffect.NONE || animator != null) return
        if (!isShown || windowVisibility != VISIBLE) return
        lastFrameAt = 0L
        animator = ValueAnimator.ofFloat(0f, TWO_PI).apply {
            duration = CYCLE_MS
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { animation ->
                phase = animation.animatedValue as Float
                val now = SystemClock.uptimeMillis()
                if (now - lastFrameAt >= FRAME_MS) {
                    lastFrameAt = now
                    invalidate()
                }
            }
            start()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (windowVisibility == VISIBLE && effect != LiveEffect.NONE) resume()
    }

    override fun onDetachedFromWindow() {
        pause()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) {
            if (isAttachedToWindow && effect != LiveEffect.NONE) resume()
        } else {
            pause()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        particles.clear()
        if (w <= 0 || h <= 0) return
        val random = Random(20261206)
        repeat(PARTICLE_COUNT) {
            particles.add(
                Particle(
                    x = random.nextFloat(),
                    y = random.nextFloat(),
                    speed = 0.08f + random.nextFloat() * 0.22f,
                    radius = 1.2f + random.nextFloat() * 2.8f,
                    sway = random.nextFloat() * 0.03f,
                    phase = random.nextFloat() * TWO_PI,
                    warm = random.nextBoolean(),
                ),
            )
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (effect == LiveEffect.NONE || width == 0 || height == 0) return
        when (effect) {
            LiveEffect.AURORA -> drawAurora(canvas)
            LiveEffect.NEON_PULSE -> drawNeonPulse(canvas)
            LiveEffect.PARTICLES -> drawParticles(canvas)
            LiveEffect.NONE -> Unit
        }
    }

    private fun drawAurora(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val radius = maxOf(w, h) * 0.42f
        for (index in 0..2) {
            val cx = w * (0.2f + index * 0.3f) + sin(phase + index) * w * 0.08f
            val cy = h * (0.28f + index * 0.2f) + cos(phase * 0.8f + index) * h * 0.12f
            val color = if (index % 2 == 0) accent else trail
            paint.shader = RadialGradient(
                cx,
                cy,
                radius,
                intArrayOf(
                    withAlpha(color, 82),
                    withAlpha(color, 34),
                    withAlpha(color, 0),
                ),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(cx, cy, radius, paint)
        }
        paint.shader = null
    }

    private fun drawNeonPulse(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val pulse = (sin(phase * 1.5f) + 1f) / 2f
        val radius = maxOf(w, h) * 0.32f

        paint.shader = RadialGradient(
            w * 0.08f,
            h * 0.18f,
            radius,
            intArrayOf(withAlpha(accent, (78 * pulse + 20).toInt()), withAlpha(accent, 0)),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(w * 0.08f, h * 0.18f, radius, paint)

        paint.shader = RadialGradient(
            w * 0.94f,
            h * 0.86f,
            radius,
            intArrayOf(withAlpha(trail, (64 * (1f - pulse) + 18).toInt()), withAlpha(trail, 0)),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(w * 0.94f, h * 0.86f, radius, paint)
        paint.shader = null

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(1.4f)
        paint.color = withAlpha(accent, (36 + 40 * pulse).toInt())
        canvas.drawLine(w * 0.04f, h * 0.78f, w * 0.96f, h * 0.78f, paint)
        paint.color = withAlpha(trail, (30 + 34 * (1f - pulse)).toInt())
        canvas.drawLine(w * 0.04f, h * 0.76f, w * 0.96f, h * 0.76f, paint)
        paint.style = Paint.Style.FILL
    }

    private fun drawParticles(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cycle = (phase / TWO_PI).coerceIn(0f, 1f)
        particles.forEach { particle ->
            val y = ((particle.y - cycle * particle.speed) % 1f + 1f) % 1f
            val x = (particle.x + sin(phase + particle.phase) * particle.sway) % 1f
            val twinkle = (sin(phase * 2f + particle.phase) + 1f) / 2f
            paint.color = withAlpha(
                if (particle.warm) accent else trail,
                (35 + 95 * twinkle).toInt(),
            )
            canvas.drawCircle(
                (x + 1f) % 1f * w,
                y * h,
                dp(particle.radius),
                paint,
            )
        }
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(
            alpha.coerceIn(0, 255),
            Color.red(color),
            Color.green(color),
            Color.blue(color),
        )

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    private data class Particle(
        val x: Float,
        val y: Float,
        val speed: Float,
        val radius: Float,
        val sway: Float,
        val phase: Float,
        val warm: Boolean,
    )

    private companion object {
        const val CYCLE_MS = 12_000L
        const val FRAME_MS = 33L
        const val PARTICLE_COUNT = 52
        const val TWO_PI = 6.2831855f
    }
}
