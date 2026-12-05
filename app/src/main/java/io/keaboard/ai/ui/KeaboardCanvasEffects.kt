package io.keaboard.ai.ui

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import java.util.Random
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Эффекты для клавиатурного View: мягкое свечение нажатия и искры свайпа.
 * Вызывать только из UI-потока; координаты — в пикселях KeyboardView.
 */
class KeaboardCanvasEffects(
    private val view: View,
    glowColor: Int,
    trailColor: Int,
) {
    private val density = view.resources.displayMetrics.density
    private val sparkSpacing = 8f * density
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = gradient(glowColor, 0xD0, 0.38f)
    }
    private val sparkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = gradient(trailColor, 0xFF, 0.22f)
    }
    private val random = Random()

    private val ripples = Array(6) { Effect() }
    private val sparks = Array(24) { Effect() }
    private var nextRipple = 0
    private var nextSpark = 0
    private var visibleUntil = 0L

    private var swiping = false
    private var lastX = 0f
    private var lastY = 0f
    private var distanceToSpark = sparkSpacing

    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1_000L
        repeatCount = ValueAnimator.INFINITE
        addUpdateListener { animation ->
            if (!canAnimate()) {
                clear()
            } else {
                if (SystemClock.uptimeMillis() >= visibleUntil) animation.cancel()
                view.invalidate()
            }
        }
    }

    fun setColors(glowColor: Int, trailColor: Int) {
        glowPaint.shader = gradient(glowColor, 0xD0, 0.38f)
        sparkPaint.shader = gradient(trailColor, 0xFF, 0.22f)
        if (animator.isStarted) view.invalidate()
    }

    fun keyDown(x: Float, y: Float, radiusPx: Float = 38f * density) {
        if (!canAnimate() || !x.isFinite() || !y.isFinite() ||
            !radiusPx.isFinite() || radiusPx <= 0f
        ) return
        val now = SystemClock.uptimeMillis()
        val ripple = ripples[nextRipple]
        nextRipple = (nextRipple + 1) % ripples.size
        ripple.x = x
        ripple.y = y
        ripple.radius = radiusPx
        ripple.start = now
        schedule(now + RIPPLE_MS)
    }

    fun beginSwipe(x: Float, y: Float) {
        swiping = x.isFinite() && y.isFinite()
        lastX = x
        lastY = y
        distanceToSpark = sparkSpacing
    }

    fun swipeTo(x: Float, y: Float) {
        if (!swiping || !x.isFinite() || !y.isFinite()) return
        val startX = lastX
        val startY = lastY
        lastX = x
        lastY = y
        if (!canAnimate()) {
            distanceToSpark = sparkSpacing
            return
        }

        val dx = x - startX
        val dy = y - startY
        val distance = hypot(dx.toDouble(), dy.toDouble()).toFloat()
        if (!distance.isFinite()) {
            distanceToSpark = sparkSpacing
            return
        }
        if (distance <= 0f || distance < distanceToSpark) {
            distanceToSpark -= distance
            return
        }

        val now = SystemClock.uptimeMillis()
        val remainder = (distance - distanceToSpark) % sparkSpacing
        val lastOffset = distance - remainder
        val firstOffset = maxOf(distanceToSpark, lastOffset - (sparks.size - 1) * sparkSpacing)
        val count = (((lastOffset - firstOffset) / sparkSpacing).roundToInt() + 1)
            .coerceIn(1, sparks.size)
        for (index in 0 until count) {
            val offset = minOf(firstOffset + index * sparkSpacing, lastOffset)
            val fraction = offset / distance
            val spark = sparks[nextSpark]
            nextSpark = (nextSpark + 1) % sparks.size
            spark.x = startX + dx * fraction
            spark.y = startY + dy * fraction
            spark.vx = (random.nextFloat() - 0.5f) * 22f * density
            spark.vy = -(5f + random.nextFloat() * 18f) * density
            spark.radius = (2f + random.nextFloat() * 2f) * density
            spark.start = now
        }
        distanceToSpark = sparkSpacing - remainder
        schedule(now + SPARK_MS)
    }

    fun endSwipe() {
        swiping = false
    }

    fun draw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        if (now >= visibleUntil) return

        for (ripple in ripples) {
            if (ripple.start < 0L) continue
            val age = now - ripple.start
            if (age < 0L || age >= RIPPLE_MS) continue
            val remaining = 1f - age.toFloat() / RIPPLE_MS
            val radius = ripple.radius * (1f - 0.78f * remaining * remaining * remaining)
            drawGlow(canvas, glowPaint, ripple.x, ripple.y, radius, remaining * remaining)
        }

        for (spark in sparks) {
            if (spark.start < 0L) continue
            val age = now - spark.start
            if (age < 0L || age >= SPARK_MS) continue
            val remaining = 1f - age.toFloat() / SPARK_MS
            val elapsedSeconds = age * 0.001f
            val x = spark.x + spark.vx * elapsedSeconds
            val y = spark.y + spark.vy * elapsedSeconds
            drawGlow(canvas, sparkPaint, x, y, spark.radius, remaining * remaining)
        }
    }

    fun clear() {
        endSwipe()
        val hadEffects = visibleUntil != 0L
        visibleUntil = 0L
        for (ripple in ripples) ripple.start = INACTIVE
        for (spark in sparks) spark.start = INACTIVE
        animator.cancel()
        if (hadEffects && view.isAttachedToWindow) view.invalidate()
    }

    private fun canAnimate() = view.isAttachedToWindow && ValueAnimator.areAnimatorsEnabled()

    private fun schedule(end: Long) {
        visibleUntil = maxOf(visibleUntil, end)
        if (!animator.isStarted) animator.start()
    }

    private fun drawGlow(
        canvas: Canvas, paint: Paint, x: Float, y: Float, radius: Float, opacity: Float,
    ) {
        val saveCount = canvas.save()
        canvas.translate(x, y)
        canvas.scale(radius, radius)
        paint.alpha = (255f * opacity).toInt()
        canvas.drawCircle(0f, 0f, 1f, paint)
        canvas.restoreToCount(saveCount)
    }

    private fun gradient(color: Int, peakAlpha: Int, middle: Float): RadialGradient {
        val rgb = color and 0x00FFFFFF
        val alpha = (color ushr 24) * peakAlpha / 255
        return RadialGradient(
            0f, 0f, 1f,
            intArrayOf((alpha shl 24) or rgb, ((alpha / 3) shl 24) or rgb, rgb),
            floatArrayOf(0f, middle, 1f),
            Shader.TileMode.CLAMP,
        )
    }

    private class Effect(
        var x: Float = 0f,
        var y: Float = 0f,
        var radius: Float = 0f,
        var vx: Float = 0f,
        var vy: Float = 0f,
        var start: Long = INACTIVE,
    )

    private companion object {
        const val INACTIVE = -1_000L
        const val RIPPLE_MS = 380L
        const val SPARK_MS = 450L
    }
}
