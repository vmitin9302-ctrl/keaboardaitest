package com.vmitin.keaboard.clipboard

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray

/**
 * Локальная история буфера обмена.
 *
 * Android хранит только один элемент клипборда, поэтому историю ведёт само приложение.
 * Реализация этапа 1 — SharedPreferences + JSON; на этапе 2 переезжает на Room
 * (та же сигнатура API, чтобы вызывающий код не менялся).
 */
class ClipboardStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("keaboard_clipboard", Context.MODE_PRIVATE)

    fun items(): List<String> {
        val raw = prefs.getString(KEY_ITEMS, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                array.optString(index).takeIf { it.isNotBlank() }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun add(text: String) {
        val value = text.trim()
        if (value.isEmpty()) return
        val current = items().toMutableList()
        current.remove(value)
        current.add(0, value)
        while (current.size > MAX_ITEMS) {
            current.removeAt(current.lastIndex)
        }
        persist(current)
    }

    fun remove(text: String) {
        persist(items().filterNot { it == text })
    }

    fun clear() {
        prefs.edit().remove(KEY_ITEMS).apply()
    }

    private fun persist(list: List<String>) {
        val array = JSONArray()
        list.forEach { array.put(it) }
        prefs.edit().putString(KEY_ITEMS, array.toString()).apply()
    }

    private companion object {
        const val KEY_ITEMS = "items"
        const val MAX_ITEMS = 100
    }
}
