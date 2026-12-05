package io.keaboard.ai.engine

/**
 * Автокапитализация: нужно ли начать слово с заглавной.
 *
 * Правило простое и предсказуемое: в начале поля или после точки, восклицательного
 * и вопросительного знака с пробелом. Цифра или открывающая скобка сбрасывают флаг.
 */
object SentenceCase {

    private val sentenceEnd = charArrayOf('.', '!', '?', '…')

    fun shouldCapitalize(textBefore: String): Boolean {
        val trimmed = textBefore.trimEnd()
        if (trimmed.isEmpty()) return true

        val last = trimmed.last()
        if (last in sentenceEnd) return true

        // «Привет. » -> после точки пробел уже съеден trimEnd, проверяем предыдущий символ.
        if (trimmed.length >= 2) {
            val previous = trimmed[trimmed.length - 2]
            if (previous in sentenceEnd) return true
        }
        return false
    }

    /** Двойной пробел после буквы или цифры превращается в «. ». */
    fun doubleSpaceReplacement(textBefore: String): String? {
        if (textBefore.length < 3) return null
        if (!textBefore.endsWith("  ")) return null
        val beforeSpaces = textBefore[textBefore.length - 3]
        return if (beforeSpaces.isLetterOrDigit()) ". " else null
    }
}
