package io.keaboard.ai.engine

/**
 * Подсказки и автокоррекция поверх словаря и личной модели.
 *
 * Правила, которые важнее «умности»:
 * - слова короче трёх букв не исправляем никогда;
 * - слова, которые пользователь уже печатал, не трогаем;
 * - капс и аббревиатуры не трогаем;
 * - при равном расстоянии выбираем более частотное слово.
 */
class SpellCorrector(private val lexicon: Lexicon) {

    fun suggestions(prefix: String, limit: Int = 3, personal: PersonalModel? = null): List<String> {
        if (prefix.isEmpty()) return emptyList()
        val result = LinkedHashSet<String>()
        if (personal != null) {
            result.addAll(personal.withPrefix(prefix, limit))
        }
        if (result.size < limit) {
            result.addAll(lexicon.withPrefix(prefix.lowercase(), limit * 3))
        }
        return result.take(limit).toList()
    }

    /**
     * Возвращает исправленное слово или null, если слово выглядит нормально.
     */
    fun correct(word: String, personal: PersonalModel? = null): String? {
        val normalized = word.lowercase()
        if (normalized.length < 3) return null
        if (lexicon.contains(normalized)) return null
        if (personal != null && personal.count(normalized) > 0) return null
        if (word.length > 1 && word.all { it.isUpperCase() }) return null

        val allowedDistance = if (normalized.length <= 5) 1 else 2
        val candidates = lexicon.candidatesAround(normalized.length)
        if (candidates.isEmpty()) return null

        var bestWord: String? = null
        var bestDistance = Int.MAX_VALUE
        var bestFrequency = 0

        for (index in candidates) {
            val candidate = lexicon.wordAt(index)
            val distance = DamerauLevenshtein.distance(normalized, candidate, allowedDistance)
            if (distance > allowedDistance) continue
            val frequency = lexicon.frequencyAt(index)
            if (distance < bestDistance || (distance == bestDistance && frequency > bestFrequency)) {
                bestDistance = distance
                bestFrequency = frequency
                bestWord = candidate
            }
        }

        val replacement = bestWord ?: return null
        return matchCase(word, replacement)
    }

    private fun matchCase(original: String, replacement: String): String {
        val first = original.firstOrNull() ?: return replacement
        return if (first.isUpperCase()) {
            replacement.replaceFirstChar { it.uppercase() }
        } else {
            replacement
        }
    }
}
