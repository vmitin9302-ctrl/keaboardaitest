package io.keaboard.ai.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeEngineTest {

    @Test
    fun autoFollowsSystemNightMode() {
        assertEquals("dark", ThemeResolver.resolve(Themes.AUTO, night = true).id)
        assertEquals("light", ThemeResolver.resolve(Themes.AUTO, night = false).id)
        assertEquals("dark", ThemeResolver.resolve(null, night = true).id)
    }

    @Test
    fun explicitThemeWinsOverSystemMode() {
        assertEquals("sakura_silk", ThemeResolver.resolve("sakura_silk", night = true).id)
        assertEquals("obsidian_gold", ThemeResolver.resolve("obsidian_gold", night = false).id)
    }

    @Test
    fun unknownThemeFallsBackToLight() {
        assertEquals("light", ThemeResolver.resolve("no-such-theme", night = true).id)
    }

    @Test
    fun customThemeIsReturnedWhenProvided() {
        val custom = KeyTheme(
            id = "custom",
            title = "Своё фото",
            styleRes = 0,
            dark = true,
            palette = ColorPalette(
                backgroundColor = 0xFF000000.toInt(),
                keyColor = 0x992A2F3A.toInt(),
                specialKeyColor = 0xB03A4050.toInt(),
                keyStrokeColor = 0x55FFFFFF.toInt(),
                textColor = 0xFFF2F5F9.toInt(),
                accentColor = 0xFF8AB4FF.toInt(),
                onAccentColor = 0xFF101114.toInt(),
                trailColor = 0xFF8AB4FF.toInt(),
            ),
        )
        assertEquals(custom, ThemeResolver.resolve("custom", night = false, custom = custom))
        assertEquals("dark", ThemeResolver.resolve("custom", night = true).id)
    }

    @Test
    fun premiumThemesHavePhotoAndExplicitPalette() {
        val premium = listOf(
            Themes.obsidianGold,
            Themes.auroraNight,
            Themes.cyberGlass,
            Themes.liquidAmber,
            Themes.sakuraSilk,
            Themes.arcticFrost,
            Themes.brushedTitanium,
            Themes.carbonKevlar,
            Themes.midnightSakura,
            Themes.emeraldVelvet,
        )
        assertEquals(10, premium.size)
        premium.forEach { theme ->
            assertTrue("${theme.id}: нет фона", theme.bgResId != 0)
            assertNotNull("${theme.id}: нет палитры", theme.palette)
            assertTrue("${theme.id}: пустой title", theme.title.isNotBlank())
            assertTrue("${theme.id}: альфа затемнения", theme.overlayDimAlpha in 0f..1f)
        }
    }

    @Test
    fun premiumThemesMatchRequestedPalettes() {
        assertEquals(0xFFFFF4E2.toInt(), Themes.obsidianGold.palette!!.textColor)
        assertEquals(0xFFD8AC63.toInt(), Themes.obsidianGold.palette!!.accentColor)
        assertEquals(0x903A342D.toInt(), Themes.obsidianGold.palette!!.keyColor)

        assertEquals(0xFFECF7FF.toInt(), Themes.auroraNight.palette!!.textColor)
        assertEquals(0xFF74E6D8.toInt(), Themes.auroraNight.palette!!.accentColor)
        assertEquals(LiveEffect.AURORA, Themes.auroraNight.liveEffect)

        assertEquals(0xFF60EBFF.toInt(), Themes.cyberGlass.palette!!.accentColor)
        assertEquals(LiveEffect.NEON_PULSE, Themes.cyberGlass.liveEffect)
        assertEquals(KeyStyle.NEON, Themes.cyberGlass.keyStyle)

        assertEquals(0xFFEDAE69.toInt(), Themes.liquidAmber.palette!!.accentColor)
        assertEquals(0xFF352731.toInt(), Themes.sakuraSilk.palette!!.textColor)
        assertEquals(0xFF193347.toInt(), Themes.arcticFrost.palette!!.textColor)

        assertEquals(0xFF202A34.toInt(), Themes.brushedTitanium.palette!!.textColor)
        assertEquals(KeyStyle.THREE_D, Themes.brushedTitanium.keyStyle)
        assertEquals(0xFFDBBC78.toInt(), Themes.carbonKevlar.palette!!.accentColor)
        assertEquals(KeyStyle.THREE_D, Themes.carbonKevlar.keyStyle)
        assertEquals(0xFFE7A8BC.toInt(), Themes.midnightSakura.palette!!.accentColor)
        assertEquals(LiveEffect.PARTICLES, Themes.midnightSakura.liveEffect)
        assertEquals(0xFFA7DBC5.toInt(), Themes.emeraldVelvet.palette!!.accentColor)
        assertEquals(KeyStyle.GLASS, Themes.emeraldVelvet.keyStyle)
    }

    @Test
    fun keyStyleAndLiveEffectHaveExpectedValues() {
        assertEquals(4, KeyStyle.values().size)
        assertEquals(4, LiveEffect.values().size)
        assertEquals(KeyStyle.THREE_D, Themes.light.keyStyle)
        assertEquals(KeyStyle.NEON, Themes.cyberGlass.keyStyle)
        assertEquals(LiveEffect.AURORA, Themes.auroraNight.liveEffect)
        assertEquals(LiveEffect.NEON_PULSE, Themes.cyberGlass.liveEffect)
    }

    @Test
    fun existingThemesKeepThreeDAndNoPhoto() {
        listOf(Themes.light, Themes.dark, Themes.ocean, Themes.sand).forEach { theme ->
            assertEquals(KeyStyle.THREE_D, theme.keyStyle)
            assertEquals(0, theme.bgResId)
            assertEquals(null, theme.palette)
        }
    }

    @Test
    fun opacityMultiplierTouchesOnlyAlpha() {
        val color = 0x903A342D.toInt()
        val half = ColorMath.multiplyAlpha(color, 0.5f)
        assertEquals(0x48, ColorMath.alpha(half))
        assertEquals(0x3A, ColorMath.red(half))
        assertEquals(0x34, ColorMath.green(half))
        assertEquals(0x2D, ColorMath.blue(half))
    }

    @Test
    fun opacityIsClamped() {
        assertEquals(0, ColorMath.alpha(ColorMath.multiplyAlpha(0xFFFFFFFF.toInt(), 0f)))
        assertEquals(255, ColorMath.alpha(ColorMath.multiplyAlpha(0xFFFFFFFF.toInt(), 3f)))
        assertEquals(128, ColorMath.alpha(ColorMath.multiplyAlpha(0x80FFFFFF.toInt(), 1f)))
    }

    @Test
    fun lightenAndDarkenKeepAlpha() {
        val color = 0x80FF0000.toInt()
        assertEquals(0xFF, ColorMath.red(ColorMath.lighten(color, 255)))
        assertEquals(0x80, ColorMath.alpha(ColorMath.lighten(color, 64)))
        assertEquals(0x00, ColorMath.blue(ColorMath.darken(color, 255)))
        assertEquals(0x80, ColorMath.alpha(ColorMath.darken(color, 255)))
        assertEquals(0xFFFFFFFF.toInt(), ColorMath.lighten(0xFF000000.toInt(), 255))
    }
}
