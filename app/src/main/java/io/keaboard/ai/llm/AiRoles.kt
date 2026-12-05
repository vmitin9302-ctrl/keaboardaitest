package io.keaboard.ai.llm

import android.content.Context
import org.json.JSONArray

/** Готовая роль помощника: название кнопки и инструкция для модели. */
data class AiRole(
    val id: String,
    val title: String,
    val instruction: String,
)

/**
 * 10 шаблонов ролей из assets/ai_roles.json. Разбор вынесен отдельно,
 * чтобы проверяться JVM-тестами без Android.
 */
object AiRoles {

    const val ASSET = "ai_roles.json"

    fun load(context: Context): List<AiRole> = try {
        context.assets.open(ASSET).bufferedReader(Charsets.UTF_8).use { reader ->
            parse(reader.readText())
        }
    } catch (e: Exception) {
        emptyList()
    }

    fun parse(json: String): List<AiRole> = try {
        val array = JSONArray(json)
        buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val id = item.optString("id").trim()
                val title = item.optString("title").trim()
                val instruction = item.optString("instruction").trim()
                if (id.isNotEmpty() && title.isNotEmpty() && instruction.isNotEmpty()) {
                    add(AiRole(id, title, instruction))
                }
            }
        }
    } catch (e: Exception) {
        emptyList()
    }
}
