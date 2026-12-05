package io.keaboard.ai.llm

import android.content.Context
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
        set(value) = prefs.edit().putString(KEY_BASE_URL, value.trim()).apply()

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

    fun hasApiKey(): Boolean = secrets.has(ALIAS_API_KEY)

    fun isConfigured(): Boolean = hasApiKey() && baseUrl.isNotBlank() && model.isNotBlank()

    companion object {
        const val DEFAULT_BASE_URL = "https://openrouter.ai/api/v1"
        const val DEFAULT_MODEL = "deepseek/deepseek-v4.1-flash"

        private const val KEY_BASE_URL = "base_url"
        private const val KEY_MODEL = "model"
        private const val ALIAS_API_KEY = "llm_api_key"
    }
}
