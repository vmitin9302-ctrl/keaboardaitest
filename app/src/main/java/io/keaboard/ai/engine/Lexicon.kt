package io.keaboard.ai.engine

/**
 * Словарь языка: отсортированный массив слов с частотами.
 *
 * Сортировка по алфавиту даёт бинарный поиск для префиксов, а разбивка по длине
 * ограничивает перебор кандидатов при автокоррекции: слово длиной 7 сравнивается
 * только со словами длиной 6–8, а не со всем словарём.
 */
class Lexicon private constructor(
    private val words: Array<String>,
    private val frequencies: IntArray,
    private val byLength: Map<Int, IntArray>,
) {

    val size: Int get() = words.size

    fun contains(word: String): Boolean = indexOf(word) >= 0

    fun frequency(word: String): Int {
        val index = indexOf(word)
        return if (index >= 0) frequencies[index] else 0
    }

    /** Слова, начинающиеся с префикса, отсортированные по частоте. */
    fun withPrefix(prefix: String, limit: Int): List<String> {
        if (prefix.isEmpty() || limit <= 0) return emptyList()
        var low = 0
        var high = words.size
        while (low < high) {
            val middle = (low + high) ushr 1
            if (words[middle] < prefix) low = middle + 1 else high = middle
        }
        val found = ArrayList<Int>(limit * 4)
        var index = low
        while (index < words.size && words[index].startsWith(prefix)) {
            found.add(index)
            index++
        }
        if (found.isEmpty()) return emptyList()
        return found.sortedByDescending { frequencies[it] }.take(limit).map { words[it] }
    }

    /** Индексы слов с длиной ±1 от заданной — кандидаты для опечаток. */
    fun candidatesAround(length: Int): IntArray {
        val result = ArrayList<Int>()
        byLength[length - 1]?.let { result.addAll(it.toList()) }
        byLength[length]?.let { result.addAll(it.toList()) }
        byLength[length + 1]?.let { result.addAll(it.toList()) }
        return result.toIntArray()
    }

    fun wordAt(index: Int): String = words[index]

    fun frequencyAt(index: Int): Int = frequencies[index]

    private fun indexOf(word: String): Int {
        var low = 0
        var high = words.size - 1
        while (low <= high) {
            val middle = (low + high) ushr 1
            val comparison = words[middle].compareTo(word)
            when {
                comparison < 0 -> low = middle + 1
                comparison > 0 -> high = middle - 1
                else -> return middle
            }
        }
        return -1
    }

    companion object {

        fun empty(): Lexicon = Lexicon(emptyArray(), IntArray(0), emptyMap())

        fun fromLines(lines: List<String>): Lexicon {
            val collected = HashMap<String, Int>(lines.size * 2)
            for (line in lines) {
                val trimmed = line.trim()
                if (trimmed.isEmpty()) continue
                val separator = trimmed.indexOf(' ')
                if (separator <= 0) continue
                val word = trimmed.substring(0, separator).lowercase()
                val frequency = trimmed.substring(separator + 1).trim().toIntOrNull() ?: continue
                if (word.isEmpty() || frequency <= 0) continue
                if (frequency > (collected[word] ?: 0)) collected[word] = frequency
            }
            if (collected.isEmpty()) return empty()

            val sortedWords = collected.keys.sorted()
            val words = sortedWords.toTypedArray()
            val frequencies = IntArray(words.size) { collected[words[it]] ?: 0 }
            val buckets = HashMap<Int, MutableList<Int>>()
            for (index in words.indices) {
                buckets.getOrPut(words[index].length) { ArrayList() }.add(index)
            }
            val byLength = buckets.mapValues { it.value.toIntArray() }
            return Lexicon(words, frequencies, byLength)
        }
    }
}
