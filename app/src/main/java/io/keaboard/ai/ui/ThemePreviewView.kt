package io.keaboard.ai.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.view.View
import java.io.File

/**
 * Мини-превью внешнего вида для настроек: фон, затемнение и три клавиши
 * с текущим стилем, скруглением и прозрачностью. Без AndroidX и лишних View.
 */
class ThemePreviewView(context: Context) : View(context) {

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }

    private var theme: KeyTheme = Themes.light
    private var background: Bitmap? = null
    private var keyStyle = KeyStyle.THREE_D
    private var radiusDp = 8
    private var opacity = 1f
    private var dim = 0f
    private var maxWidth = MAX_WIDTH

    init {
        dimPaint.color = Color.BLACK
        refresh()
    }

    /** Перечитывает настройки и текущую тему; вызывать после изменения в UI. */
    fun refresh() {
        val prefs = context.getSharedPreferences("keaboard_settings", Context.MODE_PRIVATE)
        maxWidth = MAX_WIDTH
        theme = ThemeResolver.resolve(context, prefs.getString(Themes.PREF_THEME, Themes.AUTO))
        keyStyle = ThemeResolver.keyStyle(context, theme)
        radiusDp = ThemeResolver.keyRadiusDp(context)
        opacity = ThemeResolver.keyOpacity(context, theme)
        dim = ThemeResolver.dimAlpha(context, theme)

        background = when {
            theme.bgResId != 0 -> decodeResource(theme.bgResId)
            !theme.customBackgroundPath.isNullOrBlank() -> decodeFile(theme.customBackgroundPath)
            else -> null
        }
        invalidate()
    }

    /** Показывает конкретную тему с её собственными стилем и затемнением (для галереи). */
    fun showTheme(theme: KeyTheme, maxWidth: Int = 540) {
        this.theme = theme
        this.maxWidth = maxWidth.coerceIn(240, MAX_WIDTH)
        keyStyle = theme.keyStyle
        radiusDp = 8
        opacity = 1f
        dim = theme.overlayDimAlpha
        background = when {
            theme.bgResId != 0 -> decodeResource(theme.bgResId)
            !theme.customBackgroundPath.isNullOrBlank() -> decodeFile(theme.customBackgroundPath)
            else -> null
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val palette = theme.palette
        val base = palette?.backgroundColor ?: if (theme.dark) 0xFF1D1E21.toInt() else 0xFFF1F2F4.toInt()
        canvas.drawColor(base)

        val bitmap = background
        if (bitmap != null && !bitmap.isRecycled) {
            drawCenterCrop(canvas, bitmap, w, h)
        } else {
            // Без фото рисуем мягкий градиент, чтобы превью не было плоским.
            fillPaint.color = base
            canvas.drawRect(0f, 0f, w, h, fillPaint)
            fillPaint.color = withAlpha(palette?.accentColor ?: Color.GRAY, 36)
            canvas.drawCircle(w * 0.8f, h * 0.2f, h * 0.5f, fillPaint)
        }

        if (dim > 0f) {
            dimPaint.alpha = (dim * 255).toInt().coerceIn(0, 255)
            canvas.drawRect(0f, 0f, w, h, dimPaint)
        }

        val keyColor = palette?.keyColor ?: if (theme.dark) 0xFF2C2D31.toInt() else 0xFFFFFFFF.toInt()
        val specialColor = palette?.specialKeyColor ?: if (theme.dark) 0xFF3A3B40.toInt() else 0xFFE3E5E8.toInt()
        val accent = palette?.accentColor ?: if (theme.dark) 0xFF5B8CFF.toInt() else 0xFF2B6EF3.toInt()
        val textColor = palette?.textColor ?: if (theme.dark) 0xFFECEDEF.toInt() else 0xFF1B1C1E.toInt()
        val strokeColor = palette?.keyStrokeColor ?: withAlpha(textColor, 36)

        val padding = dp(10f)
        val gap = dp(6f)
        val keyHeight = dp(38f)
        val bottom = h - dp(10f)
        val top = bottom - keyHeight
        val usable = w - padding * 2 - gap * 2
        val widths = floatArrayOf(usable * 0.28f, usable * 0.44f, usable * 0.28f)
        val labels = arrayOf("Aa", "Пробел", "⏎")
        val fills = intArrayOf(keyColor, keyColor, accent)
        val strokes = intArrayOf(strokeColor, strokeColor, accent)
        val textColors = intArrayOf(textColor, textColor, palette?.onAccentColor ?: Color.WHITE)

        var x = padding
        labels.forEachIndexed { index, label ->
            val keyWidth = widths[index]
            drawKey(
                canvas,
                RectF(x, top, x + keyWidth, bottom),
                fills[index],
                strokes[index],
                label,
                textColors[index],
            )
            x += keyWidth + gap
        }

        textPaint.color = withAlpha(textColor, 160)
        textPaint.textSize = dp(11f)
        val title = if (theme.id == ThemeResolver.CUSTOM) "Своё фото" else theme.title
        canvas.drawText(
            title,
            w - padding,
            dp(14f) + textPaint.textSize,
            textPaint.apply { textAlign = Paint.Align.RIGHT },
        )
        textPaint.textAlign = Paint.Align.CENTER
    }

    private fun drawKey(
        canvas: Canvas,
        rect: RectF,
        fill: Int,
        stroke: Int,
        label: String,
        color: Int,
    ) {
        val drawable: Drawable = KeyDrawableFactory.create(
            context = context,
            style = keyStyle,
            radiusDp = radiusDp,
            opacity = opacity,
            fillColor = fill,
            strokeColor = stroke,
        )
        drawable.setBounds(
            rect.left.toInt(),
            rect.top.toInt(),
            rect.right.toInt(),
            rect.bottom.toInt(),
        )
        drawable.draw(canvas)

        textPaint.color = color
        textPaint.textSize = if (label == "Пробел") dp(12f) else dp(18f)
        val baseline = rect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(label, rect.centerX(), baseline, textPaint)
    }

    private fun drawCenterCrop(canvas: Canvas, bitmap: Bitmap, w: Float, h: Float) {
        val scale = maxOf(w / bitmap.width, h / bitmap.height)
        val dw = bitmap.width * scale
        val dh = bitmap.height * scale
        val left = (w - dw) / 2f
        val top = (h - dh) / 2f
        canvas.drawBitmap(bitmap, null, RectF(left, top, left + dw, top + dh), fillPaint)
    }

    private fun decodeResource(resourceId: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeResource(resources, resourceId, bounds)
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.RGB_565
            inSampleSize = sampleSize(bounds.outWidth, maxWidth)
        }
        return BitmapFactory.decodeResource(resources, resourceId, options)
    }

    private fun decodeFile(path: String?): Bitmap? {
        if (path.isNullOrBlank()) return null
        val file = File(path)
        if (!file.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.RGB_565
            inSampleSize = sampleSize(bounds.outWidth, maxWidth)
        }
        return BitmapFactory.decodeFile(path, options)
    }

    private fun sampleSize(width: Int, limit: Int): Int {
        var sample = 1
        if (width <= 0) return sample
        while (width / sample > limit) sample *= 2
        return sample
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    private companion object {
        const val MAX_WIDTH = 1080
    }
}
