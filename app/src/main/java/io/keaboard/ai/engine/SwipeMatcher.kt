package io.keaboard.ai.engine

/**
 * Свайп-ввод «лайт»: палец проходит по клавишам, получается последовательность
 * букв с лишними символами. Слово считается подходящим, если оно целиком
 * укладывается в эту последовательность по порядку, начинается и заканчивается
 * теми же буквами. Из подходящих побеждает самое частотное.
 */
object SwipeMatcher {

    fun bestMatch(sequence: String, lexicon: Lexicon, minLength: Int = 3): String? {
        val normalized = sequence.lowercase()
        if (normalized.length < minLength) return null
        val first = normalized.first()
        val last = normalized.last()

        var best: String? = null
        var bestFrequency = 0

        for (index in 0 until lexicon.size) {
            val word = lexicon.wordAt(index)
            if (word.length < minLength || word.length > normalized.length) continue
            if (word.first() != first || word.last() != last) continue
            if (!isSubsequence(word, normalized)) continue
            val frequency = lexicon.frequencyAt(index)
            if (frequency > bestFrequency ||
                (frequency == bestFrequency && best != null && word.length > best.length)
            ) {
                bestFrequency = frequency
                best = word
            }
        }
        return best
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
