package io.keaboard.ai.llm.local

import java.util.Locale

/** Локальная модель: что качать, сколько весит, для чего нужна. */
data class LocalModel(
    val id: String,
    val title: String,
    val fileName: String,
    val url: String,
    val sizeBytes: Long,
    val description: String,
) {
    val sizeLabel: String
        get() = String.format(Locale.forLanguageTag("ru-RU"), "%.1f ГБ", sizeBytes / 1024.0 / 1024.0 / 1024.0)
}

/**
 * Каталог моделей. Все ссылки — прямые GGUF с Hugging Face, без авторизации,
 * поэтому скачивание работает из приложения без аккаунта.
 */
object ModelCatalog {

    const val DEFAULT_ID = "qwen2.5-1.5b"

    val models: List<LocalModel> = listOf(
        LocalModel(
            id = "qwen2.5-0.5b",
            title = "Qwen2.5 0.5B",
            fileName = "qwen2.5-0.5b-instruct-q4_k_m.gguf",
            url = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf",
            sizeBytes = 468_600_000L,
            description = "Самая лёгкая: ~0,5 ГБ, для слабых устройств и быстрых ответов",
        ),
        LocalModel(
            id = "qwen2.5-1.5b",
            title = "Qwen2.5 1.5B",
            fileName = "qwen2.5-1.5b-instruct-q4_k_m.gguf",
            url = "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf",
            sizeBytes = 1_065_600_000L,
            description = "Баланс качества и скорости: ~1 ГБ, нужен телефон с 6+ ГБ RAM",
        ),
    )

    fun byId(id: String?): LocalModel = models.firstOrNull { it.id == id } ?: models.last()

    /** Чат-шаблон Qwen. Маркеры в тексте экранируются, системный промпт настраивается. */
    fun buildChatPrompt(
        userText: String,
        systemPrompt: String = DEFAULT_SYSTEM_PROMPT,
    ): String = buildString {
        append("<|im_start|>system\n")
        append(escapeSpecialTokens(systemPrompt.ifBlank { DEFAULT_SYSTEM_PROMPT }))
        append("<|im_end|>\n")
        append("<|im_start|>user\n")
        append(escapeSpecialTokens(userText))
        append("<|im_end|>\n")
        append("<|im_start|>assistant\n")
    }

    const val DEFAULT_SYSTEM_PROMPT =
        "Ты помощник в клавиатуре. Отвечай кратко, по делу и только нужным текстом, без пояснений."

    /**
     * Выделенный в чужом приложении текст может содержать служебные маркеры шаблона.
     * Заменяем их на визуально похожие символы, чтобы промпт нельзя было «переписать».
     */
    fun escapeSpecialTokens(text: String): String =
        text.replace("<|im_start|>", "‹|im_start|›")
            .replace("<|im_end|>", "‹|im_end|›")
            .replace("<|im_sep|>", "‹|im_sep|›")
}
