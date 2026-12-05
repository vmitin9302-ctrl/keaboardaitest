package io.keaboard.ai.clipboard

/** Запись буфера: короткая (удаляется после вставки или по TTL) или закреплённая. */
data class ClipEntry(
    val text: String,
    val pinned: Boolean,
    val createdAt: Long,
)

/**
 * Чистые правила двухуровневого буфера. Без Android — чтобы их можно было
 * проверить юнит-тестами: порядок, вытеснение, TTL, запрет дублей.
 */
object ClipboardRules {

    const val MAX_ITEMS = 100

    /** Сначала закреплённые (новые к старым), потом временные (новые к старым). */
    fun ordered(entries: List<ClipEntry>): List<ClipEntry> =
        entries.filter { it.pinned }.sortedByDescending { it.createdAt } +
            entries.filterNot { it.pinned }.sortedByDescending { it.createdAt }

    fun prune(entries: List<ClipEntry>, now: Long, ttlMs: Long): List<ClipEntry> {
        if (ttlMs <= 0) return entries
        return entries.filter { it.pinned || now - it.createdAt <= ttlMs }
    }

    fun add(
        entries: List<ClipEntry>,
        text: String,
        now: Long,
        max: Int = MAX_ITEMS,
    ): List<ClipEntry> {
        val value = text.trim()
        if (value.isEmpty()) return entries

        // Если текст уже закреплён — не заводим короткую копию, только обновляем дату.
        if (entries.any { it.pinned && it.text == value }) {
            return entries.map {
                if (it.pinned && it.text == value) it.copy(createdAt = now) else it
            }
        }

        val withoutDuplicate = entries.filterNot { it.text == value }
        val updated = listOf(ClipEntry(value, pinned = false, createdAt = now)) + withoutDuplicate
        return trim(updated, max)
    }

    /** Закреплённые не вытесняются, пока их самих не станет больше лимита. */
    fun trim(entries: List<ClipEntry>, max: Int): List<ClipEntry> {
        if (entries.size <= max) return entries
        val pinned = entries.filter { it.pinned }
        val temporary = entries.filterNot { it.pinned }
        val room = (max - pinned.size).coerceAtLeast(0)
        return pinned + temporary.take(room)
    }

    fun pin(entries: List<ClipEntry>, text: String): List<ClipEntry> =
        entries.map { if (it.text == text) it.copy(pinned = true) else it }

    fun unpin(entries: List<ClipEntry>, text: String): List<ClipEntry> =
        entries.map { if (it.text == text) it.copy(pinned = false) else it }

    fun remove(entries: List<ClipEntry>, text: String): List<ClipEntry> =
        entries.filterNot { it.text == text }

    fun clearTemporary(entries: List<ClipEntry>): List<ClipEntry> = entries.filter { it.pinned }
}
