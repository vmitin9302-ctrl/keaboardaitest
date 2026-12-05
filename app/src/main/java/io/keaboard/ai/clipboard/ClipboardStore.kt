package io.keaboard.ai.clipboard

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * Двухуровневый буфер: закреплённые записи (долгий) и временные (короткий).
 * Временные исчезают после вставки или по TTL, закреплённые живут, пока их не уберут.
 */
class ClipboardStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("keaboard_clipboard", Context.MODE_PRIVATE)
    private val settings: SharedPreferences =
        context.getSharedPreferences("keaboard_settings", Context.MODE_PRIVATE)

    fun entries(): List<ClipEntry> {
        val raw = load()
        val pruned = ClipboardRules.prune(raw, System.currentTimeMillis(), ttlMs())
        if (pruned.size != raw.size) persist(pruned)
        return ClipboardRules.ordered(pruned)
    }

    /** Обратная совместимость: только тексты. */
    fun items(): List<String> = entries().map { it.text }

    fun add(text: String) {
        val updated = ClipboardRules.add(entries(), text, System.currentTimeMillis())
        persist(updated)
    }

    fun pin(text: String) = persist(ClipboardRules.pin(entries(), text))

    fun unpin(text: String) = persist(ClipboardRules.unpin(entries(), text))

    fun remove(text: String) = persist(ClipboardRules.remove(entries(), text))

    fun clearTemporary() = persist(ClipboardRules.clearTemporary(entries()))

    fun clearAll() {
        prefs.edit().remove(KEY_ITEMS).apply()
    }

    fun clear() = clearAll()

    fun counts(): Pair<Int, Int> {
        val list = entries()
        val pinned = list.count { it.pinned }
        return pinned to (list.size - pinned)
    }

    private fun ttlMs(): Long {
        val minutes = settings.getString(PREF_TTL, null)?.toIntOrNull() ?: DEFAULT_TTL_MINUTES
        if (minutes <= 0) return 0
        return minutes * 60_000L
    }

    private fun load(): List<ClipEntry> {
        val raw = prefs.getString(KEY_ITEMS, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            val result = ArrayList<ClipEntry>(array.length())
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index)
                if (item != null) {
                    val text = item.optString(KEY_TEXT, "")
                    if (text.isNotBlank()) {
                        result.add(
                            ClipEntry(
                                text = text,
                                pinned = item.optBoolean(KEY_PINNED, false),
                                createdAt = item.optLong(KEY_CREATED, 0L),
                            ),
                        )
                    }
                } else {
                    // Миграция со старого формата: массив строк.
                    val legacy = array.optString(index, "")
                    if (legacy.isNotBlank()) {
                        result.add(ClipEntry(legacy, pinned = false, createdAt = 0L))
                    }
                }
            }
            result
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun persist(entries: List<ClipEntry>) {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                JSONObject()
                    .put(KEY_TEXT, entry.text)
                    .put(KEY_PINNED, entry.pinned)
                    .put(KEY_CREATED, entry.createdAt),
            )
        }
        prefs.edit().putString(KEY_ITEMS, array.toString()).apply()
    }

    private companion object {
        const val KEY_ITEMS = "items"
        const val KEY_TEXT = "text"
        const val KEY_PINNED = "pinned"
        const val KEY_CREATED = "createdAt"

        const val PREF_TTL = "clipboard_ttl_minutes"
        const val DEFAULT_TTL_MINUTES = 60
    }
}
