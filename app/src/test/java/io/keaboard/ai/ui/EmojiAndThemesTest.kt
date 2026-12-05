package io.keaboard.ai.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmojiDataTest {

    @Test
    fun everyGroupHasItems() {
        assertTrue(EmojiData.groups.isNotEmpty())
        assertTrue(EmojiData.groups.all { it.first.isNotBlank() && it.second.isNotEmpty() })
    }

    @Test
    fun quickEmojiAreDistinct() {
        assertEquals(EmojiData.quick.size, EmojiData.quick.distinct().size)
        assertTrue(EmojiData.quick.isNotEmpty())
    }

    @Test
    fun kaomojiHaveNoBlanks() {
        assertTrue(EmojiData.kaomoji.isNotEmpty())
        assertTrue(EmojiData.kaomoji.none { it.isBlank() })
    }
}

class ThemesTest {

    @Test
    fun unknownIdFallsBackToLight() {
        assertEquals("light", Themes.byId("нет-такой").id)
        assertEquals("light", Themes.byId(null).id)
    }

    @Test
    fun idsAreUnique() {
        val ids = Themes.all.map { it.id }
        assertEquals(ids.size, ids.distinct().size)
    }

    @Test
    fun darkFlagMatchesPalette() {
        assertTrue(Themes.dark.dark)
        assertTrue(Themes.ocean.dark)
        assertFalse(Themes.light.dark)
        assertFalse(Themes.sand.dark)
    }
}
