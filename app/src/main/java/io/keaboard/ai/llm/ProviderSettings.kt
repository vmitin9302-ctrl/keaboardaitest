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

        private const val KEY_BASE_URL = "base_url"
        private const val KEY_MODEL = "model"
        private const val KEY_LOCAL_ENABLED = "local_enabled"
        private const val KEY_LOCAL_MODEL = "local_model"
        private const val ALIAS_API_KEY = "llm_api_key"
    }
}
