package io.keaboard.ai.llm

/** Минимальный JSON-эскейпер: запрос собираем руками, без зависимостей. */
object Json {

    fun quote(value: String): String {
        val builder = StringBuilder(value.length + 2)
        builder.append('"')
        for (char in value) {
            when (char) {
                '"' -> builder.append("\\\"")
                '\\' -> builder.append("\\\\")
                '\n' -> builder.append("\\n")
                '\r' -> builder.append("\\r")
                '\t' -> builder.append("\\t")
                '\b' -> builder.append("\\b")
                '\u000C' -> builder.append("\\f")
                else -> {
                    if (char < ' ') {
                        builder.append("\\u")
                        builder.append(String.format("%04x", char.code))
                    } else {
                        builder.append(char)
                    }
                }
            }
        }
        builder.append('"')
        return builder.toString()
    }
}

data class ChatMessage(val role: String, val content: String)

/**
 * Сборка тела запроса для OpenAI-совместимых API (OpenRouter сюда же относится).
 * Отдельный класс, чтобы это можно было проверить юнит-тестами без Android.
 */
class ChatRequestBuilder(
    private val model: String,
    private val temperature: Double = 0.3,
    private val maxTokens: Int = 300,
) {

    fun build(messages: List<ChatMessage>, stream: Boolean = true): String {
        val builder = StringBuilder(256)
        builder.append('{')
        builder.append("\"model\":").append(Json.quote(model)).append(',')
        builder.append("\"stream\":").append(stream).append(',')
        builder.append("\"max_tokens\":").append(maxTokens).append(',')
        builder.append("\"temperature\":").append(temperature).append(',')
        builder.append("\"messages\":[")
        messages.forEachIndexed { index, message ->
            if (index > 0) builder.append(',')
            builder.append("{\"role\":").append(Json.quote(message.role))
            builder.append(",\"content\":").append(Json.quote(message.content))
            builder.append('}')
        }
        builder.append("]}")
        return builder.toString()
    }
}
