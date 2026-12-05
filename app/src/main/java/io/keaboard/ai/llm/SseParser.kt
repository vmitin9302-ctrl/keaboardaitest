package io.keaboard.ai.llm

/**
 * Разбор server-sent events от OpenAI-совместимых API.
 *
 * Формат: строка `data: {json}`, терминатор — `data: [DONE]`. Пустые строки и
 * служебные поля (`event:`, `: comment`) игнорируются. Класс чистый, без Android,
 * поэтому покрыт юнит-тестами.
 */
object SseParser {

    const val DONE = "[DONE]"

    /** Полезная нагрузка строки или null, если строку нужно пропустить. */
    fun payload(line: String): String? {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return null
        if (!trimmed.startsWith(DATA_PREFIX)) return null
        val data = trimmed.removePrefix(DATA_PREFIX).trim()
        return data.ifEmpty { null }
    }

    fun isDone(payload: String): Boolean = payload.trim() == DONE

    /** Достаёт приращение текста из чанка. */
    fun delta(payload: String): String? {
        return try {
            val json = org.json.JSONObject(payload)
            val choices = json.optJSONArray("choices") ?: return null
            if (choices.length() == 0) return null
            val choice = choices.optJSONObject(0) ?: return null
            val delta = choice.optJSONObject("delta") ?: return null
            // Провайдеры шлют "content": null в первом и последнем чанке;
            // optString вернул бы строку "null" и она попала бы в ответ.
            if (delta.isNull("content")) return null
            val content = delta.optString("content", "")
            content.ifEmpty { null }
        } catch (e: Exception) {
            null
        }
    }

    /** Текст ошибки, если провайдер вернул её внутри стрима. */
    fun errorMessage(payload: String): String? {
        return try {
            val json = org.json.JSONObject(payload)
            if (json.isNull("error")) return null
            val error = json.optJSONObject("error") ?: return null
            val message = if (error.isNull("message")) "" else error.optString("message", "")
            message.ifEmpty { "Ошибка провайдера" }
        } catch (e: Exception) {
            null
        }
    }

    private const val DATA_PREFIX = "data:"
}
