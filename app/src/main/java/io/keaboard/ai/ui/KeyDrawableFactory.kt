package io.keaboard.ai.ui

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import kotlin.math.roundToInt

/**
 * Генерирует фон клавиши под выбранный стиль. Никаких XML-drawable не нужно:
 * форма, тень и рамка собираются из GradientDrawable/LayerDrawable.
 *
 * Прозрачность умножает альфу заливки и обводки, поэтому одна и та же тема
 * работает и со стеклянными клавишами поверх фото, и с плотными.
 */
object KeyDrawableFactory {

    fun create(
        context: Context,
        style: KeyStyle,
        radiusDp: Int,
        opacity: Float,
        fillColor: Int,
        strokeColor: Int,
    ): StateListDrawable {
        val density = context.resources.displayMetrics.density
        val radius = (radiusDp.coerceIn(0, 32) * density)
        val normal = build(context, style, radius, opacity, fillColor, strokeColor, pressed = false)
        val pressed = build(context, style, radius, opacity, fillColor, strokeColor, pressed = true)
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), pressed)
            addState(intArrayOf(), normal)
        }
    }

    private fun build(
        context: Context,
        style: KeyStyle,
        radius: Float,
        opacity: Float,
        fillColor: Int,
        strokeColor: Int,
        pressed: Boolean,
    ): android.graphics.drawable.Drawable {
        val density = context.resources.displayMetrics.density
        val fill = ColorMath.multiplyAlpha(fillColor, opacity)
        val stroke = ColorMath.multiplyAlpha(strokeColor, opacity)
        val bright = ColorMath.lighten(fill, if (pressed) 26 else 0)

        return when (style) {
            KeyStyle.FLAT -> rounded(fill, null, 0f, radius)

            KeyStyle.GLASS -> {
                val shape = rounded(bright, stroke, 1f * density, radius)
                shape.setGradientType(GradientDrawable.LINEAR_GRADIENT)
                shape.orientation = GradientDrawable.Orientation.TOP_BOTTOM
                shape.colors = intArrayOf(ColorMath.lighten(bright, 18), bright)
                shape
            }

            KeyStyle.NEON -> {
                val outer = rounded(bright, stroke, 1.25f * density, radius)
                val inner = rounded(
                    ColorMath.withAlpha(stroke, 40),
                    null,
                    0f,
                    (radius - 1.5f * density).coerceAtLeast(0f),
                )
                LayerDrawable(arrayOf(outer, inner)).apply {
                    setLayerInset(1, (1.5f * density).toInt(), (1.5f * density).toInt(), (1.5f * density).toInt(), (1.5f * density).toInt())
                }
            }

            KeyStyle.THREE_D -> {
                val shadow = rounded(ColorMath.darken(fill, 55), null, 0f, radius)
                val top = rounded(bright, stroke, 1f * density, radius)
                LayerDrawable(arrayOf(shadow, top)).apply {
                    // Нижняя полоска тени 1.5 dp; в нажатом состоянии она тоньше.
                    setLayerInset(1, 0, 0, 0, ((if (pressed) 0.8f else 1.5f) * density).roundToInt())
                }
            }
        }
    }

    private fun rounded(fill: Int, stroke: Int?, strokeWidth: Float, radius: Float): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius.coerceAtLeast(0f)
            setColor(fill)
            if (stroke != null && strokeWidth > 0f) {
                setStroke(strokeWidth.roundToInt().coerceAtLeast(1), stroke)
            }
        }
}
