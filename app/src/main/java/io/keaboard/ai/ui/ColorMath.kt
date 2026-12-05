package io.keaboard.ai.ui

/**
 * Цветовая арифметика без android.graphics.Color: её можно проверить
 * обычными JVM-тестами. Цвет — ARGB в Int, как в Android.
 */
object ColorMath {

    fun alpha(color: Int): Int = (color ushr 24) and 0xFF

    fun red(color: Int): Int = (color ushr 16) and 0xFF

    fun green(color: Int): Int = (color ushr 8) and 0xFF

    fun blue(color: Int): Int = color and 0xFF

    fun argb(alpha: Int, red: Int, green: Int, blue: Int): Int =
        (alpha.coerceIn(0, 255) shl 24) or
            (red.coerceIn(0, 255) shl 16) or
            (green.coerceIn(0, 255) shl 8) or
            blue.coerceIn(0, 255)

    fun withAlpha(color: Int, alpha: Int): Int =
        argb(alpha, red(color), green(color), blue(color))

    /** Умножает альфу на коэффициент: прозрачность клавиш 50–100 %. */
    fun multiplyAlpha(color: Int, factor: Float): Int =
        withAlpha(color, (alpha(color) * factor.coerceIn(0f, 1f)).toInt())

    fun lighten(color: Int, amount: Int): Int {
        val k = amount.coerceIn(0, 255)
        return argb(
            alpha(color),
            red(color) + (255 - red(color)) * k / 255,
            green(color) + (255 - green(color)) * k / 255,
            blue(color) + (255 - blue(color)) * k / 255,
        )
    }

    fun darken(color: Int, amount: Int): Int {
        val k = 255 - amount.coerceIn(0, 255)
        return argb(
            alpha(color),
            red(color) * k / 255,
            green(color) * k / 255,
            blue(color) * k / 255,
        )
    }
}
