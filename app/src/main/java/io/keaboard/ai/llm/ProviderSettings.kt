package io.keaboard.ai.llm

import android.content.Context
import io.keaboard.ai.llm.local.ModelCatalog
import io.keaboard.ai.security.SecretStore

/**
 * Настройки провайдера: base URL, модель и API-ключ.
 * Ключ хранится только в зашифрованном виде (см. SecretStore).
 */
class ProviderSettings(context: Context) {

    private val prefs = context.getSharedPreferences("keaboard_provider", Context.MODE_PRIVATE)
    private val secrets = SecretStore(context)

    var baseUrl: String
        get() = prefs.getString(KEY_BASE_URL, null) ?: DEFAULT_BASE_URL
        set(value) {
            val normalized = value.trim()
            val safe = when {
                normalized.isEmpty() -> DEFAULT_BASE_URL
                normalized.startsWith("https://") || normalized.startsWith("http://") -> normalized
                else -> DEFAULT_BASE_URL
            }
            prefs.edit().putString(KEY_BASE_URL, safe).apply()
        }

    var model: String
        get() = prefs.getString(KEY_MODEL, null) ?: DEFAULT_MODEL
        set(value) = prefs.edit().putString(KEY_MODEL, value.trim()).apply()

    var apiKey: String
        get() = secrets.get(ALIAS_API_KEY).orEmpty()
        set(value) {
            val normalized = value.trim()
            if (normalized.isEmpty()) {
                secrets.remove(ALIAS_API_KEY)
            } else {
                secrets.put(ALIAS_API_KEY, normalized)
            }
        }

    /** Проверяем не «файл с ключом есть», а что ключ реально расшифровывается. */
    fun hasApiKey(): Boolean = apiKey.isNotBlank()

    fun isConfigured(): Boolean = hasApiKey() && model.isNotBlank()

    var systemPrompt: String
        get() = prefs.getString(KEY_SYSTEM_PROMPT, null) ?: DEFAULT_SYSTEM_PROMPT
        set(value) = prefs.edit().putString(KEY_SYSTEM_PROMPT, value.trim()).apply()

    var temperature: Float
        get() = prefs.getFloat(KEY_TEMPERATURE, 0.3f).coerceIn(0f, 1.2f)
        set(value) = prefs.edit().putFloat(KEY_TEMPERATURE, value.coerceIn(0f, 1.2f)).apply()

    var maxTokens: Int
        get() = prefs.getInt(KEY_MAX_TOKENS, 256).coerceIn(64, 1024)
        set(value) = prefs.edit().putInt(KEY_MAX_TOKENS, value.coerceIn(64, 1024)).apply()

    var contextChars: Int
        get() = prefs.getInt(KEY_CONTEXT_CHARS, 1500).coerceIn(300, 4000)
        set(value) = prefs.edit().putInt(KEY_CONTEXT_CHARS, value.coerceIn(300, 4000)).apply()

    var promptRewrite: String
        get() = prefs.getString(KEY_PROMPT_REWRITE, null) ?: DEFAULT_PROMPT_REWRITE
        set(value) = prefs.edit().putString(KEY_PROMPT_REWRITE, value.trim()).apply()

    var promptContinue: String
        get() = prefs.getString(KEY_PROMPT_CONTINUE, null) ?: DEFAULT_PROMPT_CONTINUE
        set(value) = prefs.edit().putString(KEY_PROMPT_CONTINUE, value.trim()).apply()

    var promptTranslate: String
        get() = prefs.getString(KEY_PROMPT_TRANSLATE, null) ?: DEFAULT_PROMPT_TRANSLATE
        set(value) = prefs.edit().putString(KEY_PROMPT_TRANSLATE, value.trim()).apply()

    var customPresetTitle: String
        get() = prefs.getString(KEY_CUSTOM_TITLE, null) ?: "Короче"
        set(value) = prefs.edit().putString(KEY_CUSTOM_TITLE, value.trim().ifEmpty { "Короче" }).apply()

    var customPresetInstruction: String
        get() = prefs.getString(KEY_CUSTOM_INSTRUCTION, null) ?: DEFAULT_CUSTOM_INSTRUCTION
        set(value) = prefs.edit().putString(KEY_CUSTOM_INSTRUCTION, value.trim()).apply()

    var customPromptReplace: Boolean
        get() = prefs.getBoolean(KEY_CUSTOM_REPLACE, true)
        set(value) = prefs.edit().putBoolean(KEY_CUSTOM_REPLACE, value).apply()

    /** Отвечать локальной моделью вместо облака. */
    var localEnabled: Boolean
        get() = prefs.getBoolean(KEY_LOCAL_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_LOCAL_ENABLED, value).apply()

    var localModelId: String
        get() = prefs.getString(KEY_LOCAL_MODEL, null) ?: ModelCatalog.DEFAULT_ID
        set(value) = prefs.edit().putString(KEY_LOCAL_MODEL, value).apply()

    companion object {
        const val DEFAULT_BASE_URL = "https://openrouter.ai/api/v1"
        const val DEFAULT_MODEL = "deepseek/deepseek-v4.1-flash"

        const val DEFAULT_PROMPT_REWRITE = "Перепиши текст короче и естественнее, сохрани язык и смысл. Верни только переписанный текст, без пояснений."
        const val DEFAULT_PROMPT_CONTINUE = "Продолжи текст одной короткой фразой на том же языке. Верни только продолжение, без пояснений."
        const val DEFAULT_PROMPT_TRANSLATE = "Переведи текст: если он на русском — на английский, иначе на русский. Верни только перевод, без пояснений."
        const val DEFAULT_CUSTOM_INSTRUCTION = "Сделай текст максимально коротким и ясным. Верни только результат."
        const val DEFAULT_SYSTEM_PROMPT = "Ты помощник в клавиатуре. Отвечай кратко, по делу и только нужным текстом, без пояснений."

        private const val KEY_BASE_URL = "base_url"
        private const val KEY_SYSTEM_PROMPT = "system_prompt"
        private const val KEY_TEMPERATURE = "temperature"
        private const val KEY_MAX_TOKENS = "max_tokens"
        private const val KEY_CONTEXT_CHARS = "context_chars"
        private const val KEY_CUSTOM_REPLACE = "custom_prompt_replace"
        private const val KEY_PROMPT_REWRITE = "prompt_rewrite"
        private const val KEY_PROMPT_CONTINUE = "prompt_continue"
        private const val KEY_PROMPT_TRANSLATE = "prompt_translate"
        private const val KEY_CUSTOM_TITLE = "custom_preset_title"
        private const val KEY_CUSTOM_INSTRUCTION = "custom_preset_instruction"
        private const val KEY_MODEL = "model"
        private const val KEY_LOCAL_ENABLED = "local_enabled"
        private const val KEY_LOCAL_MODEL = "local_model"
        private const val ALIAS_API_KEY = "llm_api_key"
    }
}
