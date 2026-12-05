package io.keaboard.ai.engine

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import org.json.JSONObject

/**
 * Что клавиатура выучила про пользователя: слова и пары слов.
 *
 * Раньше JSON парсился на каждое обращение (до пяти раз на пробел) прямо на главном
 * потоке. Теперь карты живут в памяти, а на диск сбрасываются с задержкой.
 */
class PersonalModel(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("keaboard_personal", Context.MODE_PRIVATE)
    private val handler = Handler(Looper.getMainLooper())
    private val lock = Any()

    private var wordsCache: HashMap<String, Int>? = null
    private var pairsCache: HashMap<String, Int>? = null
    private var wordsDirty = false
    private var pairsDirty = false

    private val flushTask = Runnable { flush() }

    fun count(word: String): Int = synchronized(lock) {
        words()[word.lowercase()] ?: 0
    }

    fun recordWord(word: String) {
        val normalized = word.lowercase().trim()
        if (normalized.length < 2) return
        synchronized(lock) {
            val map = words()
            map[normalized] = (map[normalized] ?: 0) + 1
            wordsDirty = true
        }
        scheduleFlush()
    }

    fun withPrefix(prefix: String, limit: Int): List<String> {
        val normalized = prefix.lowercase()
        if (normalized.isEmpty()) return emptyList()
        return synchronized(lock) {
            words().entries
                .filter { it.key.startsWith(normalized) && it.key != normalized }
                .sortedByDescending { it.value }
                .take(limit)
                .map { it.key }
        }
    }

    fun recordPair(previous: String?, current: String) {
        if (previous.isNullOrBlank() || current.isBlank()) return
        val key = previous.lowercase() + SEPARATOR + current.lowercase()
        synchronized(lock) {
            val map = pairs()
            map[key] = (map[key] ?: 0) + 1
            pairsDirty = true
        }
        scheduleFlush()
    }

    fun nextWords(previous: String, limit: Int): List<String> {
        if (previous.isBlank()) return emptyList()
        val prefix = previous.lowercase() + SEPARATOR
        return synchronized(lock) {
            pairs().entries
                .filter { it.key.startsWith(prefix) }
                .sortedByDescending { it.value }
                .take(limit)
                .map { it.key.substring(prefix.length) }
        }
    }

    /** Сколько выучено слов и связок. */
    fun stats(): Pair<Int, Int> = synchronized(lock) { words().size to pairs().size }

    /** Полный сброс личного словаря. */
    fun clear() {
        synchronized(lock) {
            wordsCache = HashMap()
            pairsCache = HashMap()
            wordsDirty = false
            pairsDirty = false
        }
        prefs.edit().clear().apply()
    }

    /** Запись на диск: по таймеру и при уничтожении сервиса. */
    fun flush() {
        handler.removeCallbacks(flushTask)

        val wordsSnapshot: HashMap<String, Int>?
        val pairsSnapshot: HashMap<String, Int>?
        synchronized(lock) {
            wordsSnapshot = if (wordsDirty) trim(words(), MAX_WORDS) else null
            pairsSnapshot = if (pairsDirty) trim(pairs(), MAX_PAIRS) else null
            wordsDirty = false
            pairsDirty = false
        }

        wordsSnapshot?.let { writeMap(KEY_WORDS, it) }
        pairsSnapshot?.let { writeMap(KEY_PAIRS, it) }
    }

    private fun scheduleFlush() {
        handler.removeCallbacks(flushTask)
        handler.postDelayed(flushTask, FLUSH_DELAY_MS)
    }

    private fun words(): HashMap<String, Int> {
        wordsCache?.let { return it }
        val loaded = readMap(KEY_WORDS)
        wordsCache = loaded
        return loaded
    }

    private fun pairs(): HashMap<String, Int> {
        pairsCache?.let { return it }
        val loaded = readMap(KEY_PAIRS)
        pairsCache = loaded
        return loaded
    }

    private fun readMap(key: String): HashMap<String, Int> {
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

    private fun trim(values: HashMap<String, Int>, maximum: Int): HashMap<String, Int> {
        if (values.size <= maximum) return HashMap(values)
        return HashMap(
            values.entries
                .sortedByDescending { it.value }
                .take(maximum)
                .associate { it.key to it.value },
        )
    }

    private companion object {
        const val KEY_WORDS = "words"
        const val KEY_PAIRS = "pairs"
        const val MAX_WORDS = 2000
        const val MAX_PAIRS = 2000
        const val SEPARATOR = "\u0001"
        const val FLUSH_DELAY_MS = 1500L
    }
}
