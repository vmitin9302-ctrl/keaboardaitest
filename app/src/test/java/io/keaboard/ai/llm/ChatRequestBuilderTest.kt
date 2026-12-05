package io.keaboard.ai.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatRequestBuilderTest {

    @Test
    fun buildsModelMessagesAndStreamFlag() {
        val body = ChatRequestBuilder("deepseek/deepseek-v4.1-flash", 0.2, 64)
            .build(
                listOf(
                    ChatMessage("user", "привет"),
                    ChatMessage("assistant", "здравствуйте"),
                ),
            )

        assertTrue(body.contains("\"model\":\"deepseek/deepseek-v4.1-flash\""))
        assertTrue(body.contains("\"stream\":true"))
        assertTrue(body.contains("\"max_tokens\":64"))
        assertTrue(body.contains("\"temperature\":0.2"))
        assertTrue(body.contains("\"role\":\"user\""))
        assertTrue(body.indexOf("привет") < body.indexOf("здравствуйте"))
        assertTrue(body.endsWith("]}"))
    }

    @Test
    fun escapesQuotesBackslashesAndNewlines() {
        val body = ChatRequestBuilder("m").build(listOf(ChatMessage("user", "a\"b\nc\\d")))

        assertTrue(body.contains("a\\\"b\\nc\\\\d"))
        assertFalse(body.contains("\n"))
    }

    @Test
    fun escapesControlCharacters() {
        val body = ChatRequestBuilder("m").build(listOf(ChatMessage("user", "a\u0001b\tc")))

        assertTrue(body.contains("a\\u0001b\\tc"))
    }

    @Test
    fun keepsCyrillicReadable() {
        val body = ChatRequestBuilder("m").build(listOf(ChatMessage("user", "ёжик")))

        assertTrue(body.contains("ёжик"))
    }
}
