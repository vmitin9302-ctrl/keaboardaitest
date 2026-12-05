package io.keaboard.ai.clipboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardRulesTest {

    private fun entry(text: String, pinned: Boolean = false, at: Long = 1_000L) =
        ClipEntry(text, pinned, at)

    @Test
    fun newItemGoesFirstAsTemporary() {
        val list = ClipboardRules.add(listOf(entry("старое")), "новое", now = 2_000L)

        assertEquals("новое", list.first().text)
        assertEquals(2_000L, list.first().createdAt)
        assertFalse(list.first().pinned)
    }

    @Test
    fun sameTextIsNotDuplicated() {
        val list = ClipboardRules.add(listOf(entry("привет", at = 1_000L)), "привет", now = 5_000L)

        assertEquals(1, list.size)
        assertEquals(5_000L, list.first().createdAt)
    }

    @Test
    fun pinnedTextIsNotCopiedIntoShortBuffer() {
        val pinned = entry("пароль", pinned = true, at = 1_000L)
        val list = ClipboardRules.add(listOf(pinned), "пароль", now = 7_000L)

        assertEquals(1, list.size)
        assertTrue(list.first().pinned)
        assertEquals(7_000L, list.first().createdAt)
    }

    @Test
    fun ttlRemovesOnlyTemporary() {
        val now = 100_000L
        val list = listOf(
            entry("старое", pinned = false, at = 1_000L),
            entry("свежее", pinned = false, at = 99_000L),
            entry("закреп", pinned = true, at = 1_000L),
        )

        val pruned = ClipboardRules.prune(list, now, ttlMs = 10_000L)

        assertEquals(listOf("свежее", "закреп"), pruned.map { it.text })
    }

    @Test
    fun zeroTtlDisablesExpiry() {
        val old = entry("старое", at = 1L)
        val pruned = ClipboardRules.prune(listOf(old), now = 10_000_000L, ttlMs = 0L)

        assertEquals(1, pruned.size)
    }

    @Test
    fun pinnedAreNotEvictedByTrim() {
        val pinned = (1..5).map { entry("p$it", pinned = true, at = it.toLong()) }
        val temporary = (1..10).map { entry("t$it", at = it.toLong()) }
        val trimmed = ClipboardRules.trim(pinned + temporary, max = 7)

        assertEquals(7, trimmed.size)
        assertEquals(5, trimmed.count { it.pinned })
        assertEquals(2, trimmed.count { !it.pinned })
    }

    @Test
    fun orderedPutsPinnedFirst() {
        val list = listOf(
            entry("t1", at = 300),
            entry("p1", pinned = true, at = 100),
            entry("t2", at = 200),
        )

        assertEquals(listOf("p1", "t1", "t2"), ClipboardRules.ordered(list).map { it.text })
    }

    @Test
    fun clearTemporaryKeepsPinned() {
        val list = listOf(entry("p", pinned = true), entry("t"))
        assertEquals(listOf("p"), ClipboardRules.clearTemporary(list).map { it.text })
    }

    @Test
    fun removeAndUnpin() {
        val list = listOf(entry("a"), entry("b", pinned = true))

        assertEquals(listOf("a"), ClipboardRules.remove(list, "b").map { it.text })
        assertFalse(ClipboardRules.unpin(list, "b").first { it.text == "b" }.pinned)
    }
}
