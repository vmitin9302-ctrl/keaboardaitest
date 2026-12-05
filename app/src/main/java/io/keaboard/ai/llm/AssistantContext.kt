package io.keaboard.ai.llm

/**
 * Источник текста для помощника. rawBeforeCursor хранится без trim():
 * по нему безопасно удаляется ровно тот фрагмент, который ушёл в модель.
 */
data class AssistantContext(
    val text: String,
    val rawBeforeCursor: String,
    val fromSelection: Boolean,
    val fromClipboard: Boolean,
)

/** Чистая логика выбора источника: её можно проверить без InputConnection. */
object AssistantSource {

    fun capture(
        selected: String?,
        before: String?,
        clipboard: String?,
        limit: Int,
    ): AssistantContext {
        val safeLimit = limit.coerceAtLeast(0)
        if (!selected.isNullOrEmpty()) {
            return AssistantContext(
                text = selected.take(safeLimit),
                rawBeforeCursor = "",
                fromSelection = true,
                fromClipboard = false,
            )
        }
        if (!before.isNullOrEmpty()) {
            return AssistantContext(
                text = before.trim().take(safeLimit),
                rawBeforeCursor = before,
                fromSelection = false,
                fromClipboard = false,
            )
        }
        if (!clipboard.isNullOrEmpty()) {
            return AssistantContext(
                text = clipboard.take(safeLimit),
                rawBeforeCursor = "",
                fromSelection = false,
                fromClipboard = true,
            )
        }
        return AssistantContext("", "", fromSelection = false, fromClipboard = false)
    }
}

/** Правила безопасной замены: отступ сохраняем, лишнего не удаляем. */
object AssistantInsertPolicy {

    fun leadingWhitespace(raw: String): String = raw.takeWhile { it.isWhitespace() }

    fun withIndent(raw: String, result: String): String {
        val indent = leadingWhitespace(raw)
        if (indent.isEmpty() || result.startsWith(indent)) return result
        return indent + result
    }

    fun canReplace(context: AssistantContext): Boolean =
        !context.fromClipboard && (context.fromSelection || context.rawBeforeCursor.isNotEmpty())
}
