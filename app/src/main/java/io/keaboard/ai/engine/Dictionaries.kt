package io.keaboard.ai.engine

import android.content.Context

/**
 * Загрузка словарей из assets. Формат файла: `слово частота` построчно.
 * Данные: FrequencyWords (hermitdave/FrequencyWords, производная от OpenSubtitles),
 * обрезаны до 25 000 слов на язык — см. README.
 */
object Dictionaries {

    const val RU = "ru"
    const val EN = "en"

    fun load(context: Context, language: String): Lexicon {
        return try {
            context.assets.open("dict/$language.txt").bufferedReader().use { reader ->
                Lexicon.fromLines(reader.readLines())
            }
        } catch (e: Exception) {
            Lexicon.empty()
        }
    }
}
