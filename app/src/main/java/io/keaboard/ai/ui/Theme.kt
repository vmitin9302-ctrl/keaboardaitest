package io.keaboard.ai.ui

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import io.keaboard.ai.R
import java.io.File

/** Стиль клавиш: объёмный, стеклянный, неоновый или плоский. */
enum class KeyStyle {
    THREE_D,
    GLASS,
    NEON,
    FLAT,
}

/** Живой эффект поверх фона: северное сияние, пульс неона или частицы. */
enum class LiveEffect {
    NONE,
    AURORA,
    NEON_PULSE,
    PARTICLES,
}

/**
 * Явная палитра темы. Для готовых XML-тем palette == null: цвета берутся
 * из атрибутов `kb*`, а фото-темы и «своё фото» задают всё здесь.
 */
data class ColorPalette(
    val backgroundColor: Int,
    val keyColor: Int,
    val specialKeyColor: Int,
    val keyStrokeColor: Int,
    val textColor: Int,
    val accentColor: Int,
    val onAccentColor: Int,
    val trailColor: Int,
)

/**
 * Тема клавиатуры: XML-стиль для старых палитр плюс необязательные
 * фото-фон, стиль клавиш, затемнение и живой эффект.
 */
data class KeyTheme(
    val id: String,
    val title: String,
    val styleRes: Int,
    val dark: Boolean,
    val bgResId: Int = 0,
    val keyStyle: KeyStyle = KeyStyle.THREE_D,
    val overlayDimAlpha: Float = 0f,
    val liveEffect: LiveEffect = LiveEffect.NONE,
    val palette: ColorPalette? = null,
    val customBackgroundPath: String? = null,
    val customBackgroundAnimated: Boolean = false,
) {
    /** Есть ли картинка-фон, поверх которой нужен прозрачный слой клавиатуры. */
    val hasPhotoBackground: Boolean
        get() = bgResId != 0 || !customBackgroundPath.isNullOrBlank()
}

object Themes {

    const val PREF_THEME = "theme"
    const val AUTO = "auto"

    val light = KeyTheme("light", "Светлая", R.style.Theme_Keaboard_Light, dark = false)
    val dark = KeyTheme("dark", "Тёмная", R.style.Theme_Keaboard_Dark, dark = true)
    val ocean = KeyTheme("ocean", "Океан", R.style.Theme_Keaboard_Ocean, dark = true)
    val sand = KeyTheme("sand", "Песок", R.style.Theme_Keaboard_Sand, dark = false)

    val obsidianGold = KeyTheme(
        id = "obsidian_gold",
        title = "Obsidian Gold",
        styleRes = R.style.Theme_Keaboard_Dark,
        dark = true,
        bgResId = R.drawable.bg_obsidian_gold,
        keyStyle = KeyStyle.GLASS,
        overlayDimAlpha = 0.25f,
        liveEffect = LiveEffect.NONE,
        palette = ColorPalette(
            backgroundColor = 0xFF0B0907.toInt(),
            keyColor = 0x903A342D.toInt(),
            specialKeyColor = 0xB05E472E.toInt(),
            keyStrokeColor = 0x52BA935A.toInt(),
            textColor = 0xFFFFF4E2.toInt(),
            accentColor = 0xFFD8AC63.toInt(),
            onAccentColor = 0xFF231707.toInt(),
            trailColor = 0xFFF0C87C.toInt(),
        ),
    )

    val auroraNight = KeyTheme(
        id = "aurora_night",
        title = "Aurora Night",
        styleRes = R.style.Theme_Keaboard_Dark,
        dark = true,
        bgResId = R.drawable.bg_aurora_night,
        keyStyle = KeyStyle.GLASS,
        overlayDimAlpha = 0.25f,
        liveEffect = LiveEffect.AURORA,
        palette = ColorPalette(
            backgroundColor = 0xFF06121A.toInt(),
            keyColor = 0x88304564.toInt(),
            specialKeyColor = 0x9C355270.toInt(),
            keyStrokeColor = 0x577DBBCB.toInt(),
            textColor = 0xFFECF7FF.toInt(),
            accentColor = 0xFF74E6D8.toInt(),
            onAccentColor = 0xFF09272C.toInt(),
            trailColor = 0xFFADF4F0.toInt(),
        ),
    )

    val cyberGlass = KeyTheme(
        id = "cyber_glass",
        title = "Cyber Glass",
        styleRes = R.style.Theme_Keaboard_Dark,
        dark = true,
        bgResId = R.drawable.bg_cyber_glass,
        keyStyle = KeyStyle.NEON,
        overlayDimAlpha = 0.25f,
        liveEffect = LiveEffect.NEON_PULSE,
        palette = ColorPalette(
            backgroundColor = 0xFF090A18.toInt(),
            keyColor = 0x6E2B3053.toInt(),
            specialKeyColor = 0x82472A60.toInt(),
            keyStrokeColor = 0x807888D6.toInt(),
            textColor = 0xFFF1F4FF.toInt(),
            accentColor = 0xFF60EBFF.toInt(),
            onAccentColor = 0xFF112035.toInt(),
            trailColor = 0xFFF094F5.toInt(),
        ),
    )

    val liquidAmber = KeyTheme(
        id = "liquid_amber",
        title = "Liquid Amber",
        styleRes = R.style.Theme_Keaboard_Dark,
        dark = true,
        bgResId = R.drawable.bg_liquid_amber,
        keyStyle = KeyStyle.THREE_D,
        overlayDimAlpha = 0.25f,
        liveEffect = LiveEffect.NONE,
        palette = ColorPalette(
            backgroundColor = 0xFF1A0F08.toInt(),
            keyColor = 0x883E2B29.toInt(),
            specialKeyColor = 0xA0603A2B.toInt(),
            keyStrokeColor = 0x62BE835A.toInt(),
            textColor = 0xFFFFF2E4.toInt(),
            accentColor = 0xFFEDAE69.toInt(),
            onAccentColor = 0xFF2B160A.toInt(),
            trailColor = 0xFFFFBB75.toInt(),
        ),
    )

    val sakuraSilk = KeyTheme(
        id = "sakura_silk",
        title = "Sakura Silk",
        styleRes = R.style.Theme_Keaboard_Light,
        dark = false,
        bgResId = R.drawable.bg_sakura_silk,
        keyStyle = KeyStyle.GLASS,
        overlayDimAlpha = 0f,
        liveEffect = LiveEffect.NONE,
        palette = ColorPalette(
            backgroundColor = 0xFFFFF7F5.toInt(),
            keyColor = 0xB8FFF9FB.toInt(),
            specialKeyColor = 0xC6F8DFE7.toInt(),
            keyStrokeColor = 0x669C697C.toInt(),
            textColor = 0xFF352731.toInt(),
            accentColor = 0xFF923D5D.toInt(),
            onAccentColor = 0xFFFFFFFF.toInt(),
            trailColor = 0xFF9F4265.toInt(),
        ),
    )

    val arcticFrost = KeyTheme(
        id = "arctic_frost",
        title = "Arctic Frost",
        styleRes = R.style.Theme_Keaboard_Light,
        dark = false,
        bgResId = R.drawable.bg_arctic_frost,
        keyStyle = KeyStyle.GLASS,
        overlayDimAlpha = 0f,
        liveEffect = LiveEffect.NONE,
        palette = ColorPalette(
            backgroundColor = 0xFFF2FAFF.toInt(),
            keyColor = 0xB8F8FDFF.toInt(),
            specialKeyColor = 0xC6D9EDF8.toInt(),
            keyStrokeColor = 0x667295AC.toInt(),
            textColor = 0xFF193347.toInt(),
            accentColor = 0xFF205E83.toInt(),
            onAccentColor = 0xFFFFFFFF.toInt(),
            trailColor = 0xFF2B6D96.toInt(),
        ),
    )

    val brushedTitanium = KeyTheme(
        id = "brushed_titanium",
        title = "Brushed Titanium",
        styleRes = R.style.Theme_Keaboard_Light,
        dark = false,
        bgResId = R.drawable.bg_brushed_titanium,
        keyStyle = KeyStyle.THREE_D,
        overlayDimAlpha = 0f,
        liveEffect = LiveEffect.NONE,
        palette = ColorPalette(
            backgroundColor = 0xFFF4F7FA.toInt(),
            keyColor = 0xB6F9FCFF.toInt(),
            specialKeyColor = 0xC2BAC4CF.toInt(),
            keyStrokeColor = 0x58707B87.toInt(),
            textColor = 0xFF202A34.toInt(),
            accentColor = 0xFF2D536E.toInt(),
            onAccentColor = 0xFFFFFFFF.toInt(),
            trailColor = 0xFF285C80.toInt(),
        ),
    )

    val carbonKevlar = KeyTheme(
        id = "carbon_kevlar",
        title = "Carbon Kevlar",
        styleRes = R.style.Theme_Keaboard_Dark,
        dark = true,
        bgResId = R.drawable.bg_carbon_kevlar,
        keyStyle = KeyStyle.THREE_D,
        overlayDimAlpha = 0.25f,
        liveEffect = LiveEffect.NONE,
        palette = ColorPalette(
            backgroundColor = 0xFF101211.toInt(),
            keyColor = 0x8C363A3C.toInt(),
            specialKeyColor = 0xA0484E43.toInt(),
            keyStrokeColor = 0x5E879187.toInt(),
            textColor = 0xFFF2F4EC.toInt(),
            accentColor = 0xFFDBBC78.toInt(),
            onAccentColor = 0xFF221B0F.toInt(),
            trailColor = 0xFF80CAA3.toInt(),
        ),
    )

    val midnightSakura = KeyTheme(
        id = "midnight_sakura",
        title = "Midnight Sakura",
        styleRes = R.style.Theme_Keaboard_Dark,
        dark = true,
        bgResId = R.drawable.bg_midnight_sakura,
        keyStyle = KeyStyle.GLASS,
        overlayDimAlpha = 0.25f,
        liveEffect = LiveEffect.PARTICLES,
        palette = ColorPalette(
            backgroundColor = 0xFF160B12.toInt(),
            keyColor = 0x704D3047.toInt(),
            specialKeyColor = 0x905D3651.toInt(),
            keyStrokeColor = 0x60B77D9A.toInt(),
            textColor = 0xFFFFF0F5.toInt(),
            accentColor = 0xFFE7A8BC.toInt(),
            onAccentColor = 0xFF321322.toInt(),
            trailColor = 0xFFF0A9BF.toInt(),
        ),
    )

    val emeraldVelvet = KeyTheme(
        id = "emerald_velvet",
        title = "Emerald Velvet",
        styleRes = R.style.Theme_Keaboard_Dark,
        dark = true,
        bgResId = R.drawable.bg_emerald_velvet,
        keyStyle = KeyStyle.GLASS,
        overlayDimAlpha = 0.25f,
        liveEffect = LiveEffect.NONE,
        palette = ColorPalette(
            backgroundColor = 0xFF08110D.toInt(),
            keyColor = 0x70415B51.toInt(),
            specialKeyColor = 0x88516A60.toInt(),
            keyStrokeColor = 0x66A8C6BA.toInt(),
            textColor = 0xFFEFF9F5.toInt(),
            accentColor = 0xFFA7DBC5.toInt(),
            onAccentColor = 0xFF102B22.toInt(),
            trailColor = 0xFFA6E5CB.toInt(),
        ),
    )

    /** Все встроенные темы: 4 простые + 10 фото-тем. */
    val all: List<KeyTheme> = listOf(
        light,
        dark,
        ocean,
        sand,
        obsidianGold,
        auroraNight,
        cyberGlass,
        liquidAmber,
        sakuraSilk,
        arcticFrost,
        brushedTitanium,
        carbonKevlar,
        midnightSakura,
        emeraldVelvet,
    )

    fun byId(id: String?): KeyTheme = all.firstOrNull { it.id == id } ?: light

    fun title(id: String): String =
        if (id == ThemeResolver.CUSTOM) "Своё фото" else byId(id).title
}

object ThemeResolver {

    const val CUSTOM = "custom"

    const val PREF_KEY_STYLE = "key_style_override"
    const val PREF_KEY_RADIUS = "key_radius_dp"
    const val PREF_KEY_OPACITY = "key_opacity_pct"
    const val PREF_KEY_EFFECTS = "key_effects"
    const val PREF_EDITOR_ENABLED = "editor_enabled"
    const val PREF_BG_DIM = "bg_dim_pct"
    const val PREF_LIVE_EFFECT = "live_effect_override"
    const val PREF_CUSTOM_BG = "custom_bg_path"
    const val PREF_CUSTOM_ANIMATED = "custom_bg_animated"
    const val PREF_CUSTOM_DARK_TEXT = "custom_bg_dark_text"

    /** «auto» следует системной тёмной теме, «custom» — своему фото. */
    fun resolve(context: Context, preference: String?): KeyTheme {
        if (preference == CUSTOM) return customTheme(context)
        return resolve(preference, isNight(context))
    }

    /**
     * Чистая часть разрешения темы без Context: удобно проверять тестами.
     * custom передаётся готовым, если выбран theme == "custom".
     */
    fun resolve(preference: String?, night: Boolean, custom: KeyTheme? = null): KeyTheme {
        if (preference == CUSTOM) {
            return custom ?: if (night) Themes.dark else Themes.light
        }
        if (preference.isNullOrEmpty() || preference == Themes.AUTO) {
            return if (night) Themes.dark else Themes.light
        }
        return Themes.byId(preference)
    }

    fun isNight(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    /**
     * Тема «Своё фото». Цвет букв выбирает пользователь: тёмный текст для
     * светлых снимков и светлый — для тёмных.
     */
    fun customTheme(context: Context): KeyTheme {
        val prefs = prefs(context)
        val darkText = prefs.getBoolean(PREF_CUSTOM_DARK_TEXT, false)
        val palette = if (darkText) {
            ColorPalette(
                backgroundColor = 0xFFF6F8FA.toInt(),
                keyColor = 0xCCFFFFFF.toInt(),
                specialKeyColor = 0xE0E7EDF3.toInt(),
                keyStrokeColor = 0x40202A36.toInt(),
                textColor = 0xFF1B2430.toInt(),
                accentColor = 0xFF2B6EF3.toInt(),
                onAccentColor = 0xFFFFFFFF.toInt(),
                trailColor = 0xFF2B6EF3.toInt(),
            )
        } else {
            ColorPalette(
                backgroundColor = 0xFF0B0D12.toInt(),
                keyColor = 0x992A2F3A.toInt(),
                specialKeyColor = 0xB03A4050.toInt(),
                keyStrokeColor = 0x55FFFFFF.toInt(),
                textColor = 0xFFF2F5F9.toInt(),
                accentColor = 0xFF8AB4FF.toInt(),
                onAccentColor = 0xFF101114.toInt(),
                trailColor = 0xFF8AB4FF.toInt(),
            )
        }
        return KeyTheme(
            id = CUSTOM,
            title = "Своё фото",
            styleRes = if (darkText) R.style.Theme_Keaboard_Light else R.style.Theme_Keaboard_Dark,
            dark = !darkText,
            bgResId = 0,
            keyStyle = KeyStyle.THREE_D,
            overlayDimAlpha = if (darkText) 0f else 0.25f,
            liveEffect = LiveEffect.NONE,
            palette = palette,
            customBackgroundPath = prefs.getString(PREF_CUSTOM_BG, null)?.takeIf { it.isNotBlank() },
            customBackgroundAnimated = prefs.getBoolean(PREF_CUSTOM_ANIMATED, false),
        )
    }

    fun keyStyle(context: Context, theme: KeyTheme): KeyStyle =
        when (prefs(context).getString(PREF_KEY_STYLE, "auto")) {
            "glass" -> KeyStyle.GLASS
            "neon" -> KeyStyle.NEON
            "3d" -> KeyStyle.THREE_D
            "flat" -> KeyStyle.FLAT
            else -> theme.keyStyle
        }

    fun liveEffect(context: Context, theme: KeyTheme): LiveEffect =
        when (prefs(context).getString(PREF_LIVE_EFFECT, "auto")) {
            "none" -> LiveEffect.NONE
            "aurora" -> LiveEffect.AURORA
            "neon_pulse" -> LiveEffect.NEON_PULSE
            "particles" -> LiveEffect.PARTICLES
            else -> theme.liveEffect
        }

    fun dimAlpha(context: Context, theme: KeyTheme): Float {
        val percent = prefs(context).getInt(PREF_BG_DIM, -1)
        return if (percent < 0) theme.overlayDimAlpha else (percent / 100f).coerceIn(0f, 1f)
    }

    fun keyRadiusDp(context: Context): Int =
        prefs(context).getInt(PREF_KEY_RADIUS, 8).coerceIn(0, 32)

    /**
     * Прозрачность клавиш. Для своего фото по умолчанию 75 %, для готовых
     * тем — 100 %; явная настройка важнее.
     */
    fun keyOpacity(context: Context, theme: KeyTheme): Float {
        val percent = prefs(context).getInt(PREF_KEY_OPACITY, -1)
        if (percent >= 0) return (percent / 100f).coerceIn(0.2f, 1f)
        return if (theme.id == CUSTOM) 0.75f else 1f
    }

    /**
     * Всё, что влияет на внешний вид клавиатуры. Если подпись изменилась,
     * IME пересоздаёт View, и новые настройки применяются сразу.
     */
    fun appearanceSignature(context: Context, theme: KeyTheme): String {
        val p = prefs(context)
        val customFile = theme.customBackgroundPath?.let { File(it) }
        return listOf(
            theme.id,
            theme.bgResId,
            theme.customBackgroundPath,
            theme.customBackgroundAnimated,
            customFile?.lastModified() ?: 0L,
            customFile?.length() ?: 0L,
            p.getString(PREF_KEY_STYLE, "auto"),
            p.getInt(PREF_KEY_RADIUS, 8),
            p.getInt(PREF_KEY_OPACITY, -1),
            p.getBoolean(PREF_KEY_EFFECTS, true),
            p.getBoolean(PREF_EDITOR_ENABLED, true),
            p.getInt(PREF_BG_DIM, -1),
            p.getString(PREF_LIVE_EFFECT, "auto"),
            p.getBoolean(PREF_CUSTOM_DARK_TEXT, false),
        ).joinToString("|")
    }

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences("keaboard_settings", Context.MODE_PRIVATE)
}
