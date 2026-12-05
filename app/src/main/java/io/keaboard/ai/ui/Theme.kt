package io.keaboard.ai.ui

import android.content.Context
import android.content.res.Configuration
import io.keaboard.ai.R

/**
 * Тема клавиатуры = набор цветовых атрибутов в стиле. В коде хранится только
 * ссылка на стиль, поэтому новая палитра добавляется одним XML-файлом.
 */
data class KeyTheme(
    val id: String,
    val title: String,
    val styleRes: Int,
    val dark: Boolean,
)

object Themes {

    const val PREF_THEME = "theme"
    const val AUTO = "auto"

    val light = KeyTheme("light", "Светлая", R.style.Theme_Keaboard_Light, dark = false)
    val dark = KeyTheme("dark", "Тёмная", R.style.Theme_Keaboard_Dark, dark = true)
    val ocean = KeyTheme("ocean", "Океан", R.style.Theme_Keaboard_Ocean, dark = true)
    val sand = KeyTheme("sand", "Песок", R.style.Theme_Keaboard_Sand, dark = false)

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
