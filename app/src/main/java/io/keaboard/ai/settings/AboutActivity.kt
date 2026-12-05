package io.keaboard.ai.settings

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.keaboard.ai.BuildConfig

/**
 * Экран «О программе»: версия и обязательная атрибуция сторонних данных.
 * Словари распространяются по CC BY-SA 4.0, поэтому атрибуция должна быть
 * внутри приложения, а не только в README.
 */
class AboutActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(20), dp(20), dp(20), dp(20))

        root.addView(title("Keaboard AI"))
        root.addView(caption("Версия ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"))

        root.addView(section("Что внутри"))
        root.addView(
            caption(
                "• клавиатура с раскладками RU/EN/символы и цифровым рядом\n" +
                    "• подсказки слов и автокоррекция по словарям\n" +
                    "• история буфера обмена и голосовой ввод\n" +
                    "• свайп-ввод и перемещение курсора по пробелу\n" +
                    "• эмодзи и каомодзи, темы, тёмный режим\n" +
                    "• помощник: переписать, продолжить, перевести\n" +
                    "• локальная LLM (llama.cpp) и внешние API по вашему ключу",
            ),
        )

        root.addView(section("Лицензии и данные"))
        root.addView(
            caption(
                "llama.cpp — MIT License, https://github.com/ggml-org/llama.cpp\n\n" +
                    "Qwen2.5 GGUF — Apache License 2.0, https://huggingface.co/Qwen\n\n" +
                    "Списки частотных слов — производные от FrequencyWords\n" +
                    "(https://github.com/hermitdave/FrequencyWords), корпус OpenSubtitles2018.\n" +
                    "Лицензия содержимого: CC BY-SA 4.0\n" +
                    "https://creativecommons.org/licenses/by-sa/4.0/\n" +
                    "Изменения: оставлены 25 000 слов на язык, только буквы, нижний регистр,\n" +
                    "дубликаты удалены.",
            ),
        )

        root.addView(section("Приватность"))
        root.addView(
            caption(
                "Текст не покидает устройство, кроме случаев, когда вы сами включили\n" +
                    "внешний провайдер: тогда запрос уходит на указанный вами Base URL\n" +
                    "с вашим ключом. API-ключ хранится в шифрованном виде через\n" +
                    "AndroidKeyStore и не пишется в логи.",
            ),
        )

        root.addView(section("Проверка сборки"))
        root.addView(caption("git: vmitin9302-ctrl/keaboardaitest"))

        val scroll = ScrollView(this)
        scroll.addView(root)
        setContentView(scroll)
    }

    private fun title(text: String): TextView {
        val view = TextView(this)
        view.text = text
        view.textSize = 24f
        view.setPadding(0, 0, 0, dp(8))
        return view
    }

    private fun section(text: String): TextView {
        val view = TextView(this)
        view.text = text
        view.textSize = 16f
        view.setPadding(0, dp(20), 0, dp(6))
        return view
    }

    private fun caption(text: String): TextView {
        val view = TextView(this)
        view.text = text
        view.textSize = 13f
        view.setPadding(0, dp(4), 0, dp(4))
        view.gravity = Gravity.START
        return view
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
