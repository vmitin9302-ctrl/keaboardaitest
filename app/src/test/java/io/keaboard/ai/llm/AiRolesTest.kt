package io.keaboard.ai.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiRolesTest {

    private fun assetJson(): String {
        val stream = javaClass.classLoader?.getResourceAsStream("ai_roles.json")
        assertNotNull("нет ai_roles.json в test resources", stream)
        return stream!!.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    @Test
    fun parsesTenRolesFromAsset() {
        val roles = AiRoles.parse(assetJson())
        assertEquals(10, roles.size)
        assertEquals(10, roles.map { it.id }.distinct().size)
        assertEquals(10, roles.map { it.title }.distinct().size)
        assertTrue(roles.all { it.instruction.isNotBlank() })
    }

    @Test
    fun expectedRolesArePresent() {
        val ids = AiRoles.parse(assetJson()).map { it.id }.toSet()
        assertTrue(ids.containsAll(setOf("proofread", "business_style", "polite_decline", "light_humor")))
    }

    @Test
    fun brokenJsonReturnsEmptyList() {
        assertTrue(AiRoles.parse("{не json").isEmpty())
    }

    @Test
    fun incompleteEntriesAreSkipped() {
        val roles = AiRoles.parse(
            """[
              {"id":"ok","title":"OK","instruction":"Сделай"},
              {"id":"no-title","instruction":"x"},
              {"id":"","title":"Пусто","instruction":"x"}
            ]""",
        )
        assertEquals(1, roles.size)
        assertEquals("ok", roles.first().id)
    }
}
