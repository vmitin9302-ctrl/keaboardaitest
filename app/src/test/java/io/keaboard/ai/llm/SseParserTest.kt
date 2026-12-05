package io.keaboard.ai.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SseParserTest {

    @Test
    fun extractsPayloadFromDataLine() {
        assertEquals("{\"a\":1}", SseParser.payload("data: {\"a\":1}"))
        assertEquals("{\"a\":1}", SseParser.payload("data:{\"a\":1}"))
    }

    @Test
    fun ignoresCommentsEventsAndBlankLines() {
        assertNull(SseParser.payload(""))
        assertNull(SseParser.payload("   "))
        assertNull(SseParser.payload(": ping"))
        assertNull(SseParser.payload("event: message"))
        assertNull(SseParser.payload("data: "))
    }

    @Test
    fun detectsDoneSentinel() {
        assertTrue(SseParser.isDone("[DONE]"))
        assertTrue(SseParser.isDone(" [DONE] "))
        assertFalse(SseParser.isDone("{}"))
    }

    @Test
    fun readsDeltaContent() {
        val payload = """{"choices":[{"delta":{"content":"При"}}]}"""
        assertEquals("При", SseParser.delta(payload))
    }

    @Test
    fun missingOrEmptyDeltaGivesNull() {
        assertNull(SseParser.delta("""{"choices":{"delta":{"content":"x"}}}"""))
        assertNull(SseParser.delta("""{"choices":[{"delta":{}}]}"""))
        assertNull(SseParser.delta("""{"choices":[]}"""))
        assertNull(SseParser.delta("совсем не json"))
    }

    @Test
    fun nullContentIsIgnored() {
        // Провайдеры шлют "content": null в первом и последнем чанке.
        assertNull(SseParser.delta("""{"choices":[{"delta":{"role":"assistant","content":null}}]}"""))
    }

    @Test
    fun nullErrorIsIgnored() {
        assertNull(SseParser.errorMessage("""{"error":null}"""))
    }

    @Test
    fun readsProviderErrorMessage() {
        assertEquals("bad key", SseParser.errorMessage("""{"error":{"message":"bad key"}}"""))
        assertNull(SseParser.errorMessage("""{"choices":[]}"""))
    }
}
