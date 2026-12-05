package io.keaboard.ai.engine

/**
 * Свайп-ввод «лайт»: палец проходит по клавишам, получается последовательность
 * букв с лишними символами. Слово считается подходящим, если оно целиком
 * укладывается в эту последовательность по порядку, начинается и заканчивается
 * теми же буквами. Из подходящих побеждает самое частотное.
 */
object SwipeMatcher {

    fun bestMatch(sequence: String, lexicon: Lexicon, minLength: Int = 3): String? =
        topMatches(sequence, lexicon, limit = 1, minLength = minLength).firstOrNull()

    /** До `limit` подходящих слов, отсортированных по частоте. */
    fun topMatches(
        sequence: String,
        lexicon: Lexicon,
        limit: Int = 3,
        minLength: Int = 3,
    ): List<String> {
        val normalized = sequence.lowercase()
        if (normalized.length < minLength || limit <= 0) return emptyList()
        val first = normalized.first()
        val last = normalized.last()

        val candidates = ArrayList<Pair<String, Int>>()
        for (index in 0 until lexicon.size) {
            val word = lexicon.wordAt(index)
            if (word.length < minLength || word.length > normalized.length) continue
            if (word.first() != first || word.last() != last) continue
            if (!isSubsequence(word, normalized)) continue
            candidates.add(word to lexicon.frequencyAt(index))
        }
        if (candidates.isEmpty()) return emptyList()

        return candidates
            .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenByDescending { it.first.length })
            .take(limit)
            .map { it.first }
    }

    private fun isSubsequence(word: String, sequence: String): Boolean {
        var matched = 0
        for (char in sequence) {
            if (matched < word.length && word[matched] == char) {
                matched++
                if (matched == word.length) return true
            }
        }
        return matched == word.length
    }
}
