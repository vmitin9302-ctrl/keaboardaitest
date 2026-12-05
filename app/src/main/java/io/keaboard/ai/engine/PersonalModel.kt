package io.keaboard.ai.engine

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

/**
 * Что клавиатура выучила про конкретного пользователя:
 * слова, которые он печатает (чтобы не «исправлять» их), и пары слов
 * для предсказания следующего слова.
 *
 * Хранится локально, ничего не уходит в сеть. Лимиты держат файл маленьким.
 */
class PersonalModel(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("keaboard_personal", Context.MODE_PRIVATE)

    fun count(word: String): Int = readMap(KEY_WORDS)[word.lowercase()] ?: 0

    fun recordWord(word: String) {
        val normalized = word.lowercase().trim()
        if (normalized.length < 2) return
        val words = readMap(KEY_WORDS)
        words[normalized] = (words[normalized] ?: 0) + 1
        writeMap(KEY_WORDS, trim(words, MAX_WORDS))
    }

    fun withPrefix(prefix: String, limit: Int): List<String> {
        val normalized = prefix.lowercase()
        if (normalized.isEmpty()) return emptyList()
        return readMap(KEY_WORDS)
            .filterKeys { it.startsWith(normalized) && it != normalized }
            .entries
            .sortedByDescending { it.value }
            .take(limit)
            .map { it.key }
    }

    fun recordPair(previous: String?, current: String) {
        if (previous.isNullOrBlank() || current.isBlank()) return
        val key = previous.lowercase() + SEPARATOR + current.lowercase()
        val pairs = readMap(KEY_PAIRS)
        pairs[key] = (pairs[key] ?: 0) + 1
        writeMap(KEY_PAIRS, trim(pairs, MAX_PAIRS))
    }

    fun nextWords(previous: String, limit: Int): List<String> {
        if (previous.isBlank()) return emptyList()
        val prefix = previous.lowercase() + SEPARATOR
        return readMap(KEY_PAIRS)
            .filterKeys { it.startsWith(prefix) }
            .entries
            .sortedByDescending { it.value }
            .take(limit)
            .map { it.key.substring(prefix.length) }
    }

    private fun readMap(key: String): MutableMap<String, Int> {
        val raw = prefs.getString(key, null) ?: return HashMap()
        return try {
            val json = JSONObject(raw)
            val result = HashMap<String, Int>(json.length())
            for (name in json.keys()) {
                result[name] = json.optInt(name, 0)
            }
            result
        } catch (e: Exception) {
            HashMap()
        }
    }

    private fun writeMap(key: String, values: Map<String, Int>) {
        val json = JSONObject()
        values.forEach { (name, count) -> json.put(name, count) }
        prefs.edit().putString(key, json.toString()).apply()
    }

    private fun trim(values: MutableMap<String, Int>, maximum: Int): MutableMap<String, Int> {
        if (values.size <= maximum) return values
        val kept = values.entries
            .sortedByDescending { it.value }
            .take(maximum)
            .associate { it.key to it.value }
        return HashMap(kept)
    }

    private companion object {
        const val KEY_WORDS = "words"
        const val KEY_PAIRS = "pairs"
        const val MAX_WORDS = 2000
        const val MAX_PAIRS = 2000
        const val SEPARATOR = "\u0001"
    }
}
