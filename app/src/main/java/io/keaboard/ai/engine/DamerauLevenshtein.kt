package io.keaboard.ai.engine

/**
 * Расстояние Дамерау — Левенштейна с ограничением: как только строка становится
 * заведомо хуже лимита, вычисление прекращается. Для клавиатуры важно, чтобы
 * проверка слова занимала микросекунды, а не миллисекунды.
 */
object DamerauLevenshtein {

    fun distance(a: String, b: String, limit: Int = Int.MAX_VALUE): Int {
        if (a == b) return 0
        if (limit <= 0) return 1
        if (kotlin.math.abs(a.length - b.length) > limit) return limit + 1

        val n = a.length
        val m = b.length
        var previousPrevious = IntArray(m + 1)
        var previous = IntArray(m + 1) { it }
        var current = IntArray(m + 1)

        for (i in 1..n) {
            current[0] = i
            var rowMinimum = current[0]
            for (j in 1..m) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var value = minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                    value = minOf(value, previousPrevious[j - 2] + cost)
                }
                current[j] = value
                if (value < rowMinimum) rowMinimum = value
            }
            if (rowMinimum > limit) return limit + 1
            val rotation = previousPrevious
            previousPrevious = previous
            previous = current
            current = rotation
        }
        return previous[m]
    }
}
