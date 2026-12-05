package io.keaboard.ai.llm

/**
 * Готовые настройки OpenAI-совместимых сервисов.
 *
 * Пресет подставляет только base URL и модель: ключ пользователь вводит сам.
 * Для локальной Ollama ключ не нужен, поэтому requiresKey = false.
 */
data class CloudProviderPreset(
    val id: String,
    val title: String,
    val baseUrl: String,
    val model: String,
    val requiresKey: Boolean = true,
)

object CloudProviders {

    val all: List<CloudProviderPreset> = listOf(
        CloudProviderPreset(
            id = "openrouter",
            title = "OpenRouter",
            baseUrl = "https://openrouter.ai/api/v1",
            model = "deepseek/deepseek-v4.1-flash",
        ),
        CloudProviderPreset(
            id = "openai",
            title = "OpenAI",
            baseUrl = "https://api.openai.com/v1",
            model = "gpt-4o-mini",
        ),
        CloudProviderPreset(
            id = "groq",
            title = "Groq",
            baseUrl = "https://api.groq.com/openai/v1",
            model = "llama-3.3-70b-versatile",
        ),
        CloudProviderPreset(
            id = "deepseek",
            title = "DeepSeek",
            baseUrl = "https://api.deepseek.com/v1",
            model = "deepseek-chat",
        ),
        CloudProviderPreset(
            id = "ollama",
            title = "Ollama (локально)",
            baseUrl = "http://127.0.0.1:11434/v1",
            model = "llama3.2",
            requiresKey = false,
        ),
    )

    fun byId(id: String?): CloudProviderPreset? = all.firstOrNull { it.id == id }
}
