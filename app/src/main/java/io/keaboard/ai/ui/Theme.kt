package io.keaboard.ai.ui

import android.content.Context
import android.content.res.Configuration

/**
 * Цвета клавиатуры. Держим их как ARGB-числа прямо в коде: тема применяется
 * мгновенно, без перезапуска и без XML-ресурсов на каждую палитру.
 */
data class KeyTheme(
    val id: String,
    val title: String,
    val background: Int,
    val key: Int,
    val keySpecial: Int,
    val text: Int,
    val accent: Int,
    val onAccent: Int,
    val dark: Boolean,
)

object Themes {

    const val PREF_THEME = "theme"
    const val AUTO = "auto"

    val light = KeyTheme(
        id = "light",
        title = "Светлая",
        background = 0xFFF1F2F4.toInt(),
        key = 0xFFFFFFFF.toInt(),
        keySpecial = 0xFFE3E5E8.toInt(),
        text = 0xFF1B1C1E.toInt(),
        accent = 0xFF2B6EF3.toInt(),
        onAccent = 0xFFFFFFFF.toInt(),
        dark = false,
    )

    val dark = KeyTheme(
        id = "dark",
        title = "Тёмная",
        background = 0xFF1D1E21.toInt(),
        key = 0xFF2C2D31.toInt(),
        keySpecial = 0xFF3A3B40.toInt(),
        text = 0xFFECEDEF.toInt(),
        accent = 0xFF5B8CFF.toInt(),
        onAccent = 0xFF101114.toInt(),
        dark = true,
    )

    val ocean = KeyTheme(
        id = "ocean",
        title = "Океан",
        background = 0xFF122436.toInt(),
        key = 0xFF1E3A55.toInt(),
        keySpecial = 0xFF2A4A69.toInt(),
        text = 0xFFE8F1F8.toInt(),
        accent = 0xFF3EC1D3.toInt(),
        onAccent = 0xFF06222B.toInt(),
        dark = true,
    )

    val sand = KeyTheme(
        id = "sand",
        title = "Песок",
        background = 0xFFF6EFE6.toInt(),
        key = 0xFFFFFBF5.toInt(),
        keySpecial = 0xFFE8DCCB.toInt(),
        text = 0xFF3A2E22.toInt(),
        accent = 0xFFC97B3D.toInt(),
        onAccent = 0xFFFFFFFF.toInt(),
        dark = false,
    )

    val all: List<KeyTheme> = listOf(light, dark, ocean, sand)

    fun byId(id: String?): KeyTheme = all.firstOrNull { it.id == id } ?: light
}

object ThemeResolver {

    /** «auto» следует системной тёмной теме, остальное — явный выбор. */
    fun resolve(context: Context, preference: String?): KeyTheme {
        if (preference.isNullOrEmpty() || preference == Themes.AUTO) {
            val night = (context.resources.configuration.uiMode and
                Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            return if (night) Themes.dark else Themes.light
        }
        return Themes.byId(preference)
    }
}
