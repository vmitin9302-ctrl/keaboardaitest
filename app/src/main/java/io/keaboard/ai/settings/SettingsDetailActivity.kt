package io.keaboard.ai.settings

import android.app.Activity
import android.app.AlertDialog
import android.content.SharedPreferences
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.keaboard.ai.engine.PersonalModel
import io.keaboard.ai.llm.ProviderSettings

/** Один экран настроек: звук, клавиши, ввод, жесты, панель или персонализация. */
class SettingsDetailActivity : Activity() {

    private lateinit var prefs: SharedPreferences
    private lateinit var colors: UiColors
    private lateinit var provider: ProviderSettings

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("keaboard_settings", MODE_PRIVATE)
        provider = ProviderSettings(this)
        colors = SettingsUi.colors(this)
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(colors.window))

        val screen = intent.getStringExtra(EXTRA_SCREEN).orEmpty()
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(colors.window)

        root.addView(buildToolbar(titleFor(screen)))

        val scroll = ScrollView(this)
        val content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(dp(16), dp(12), dp(16), dp(24))
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        when (screen) {
            "sound" -> card(content) { c ->
                addSwitch(c, "Виброотклик клавиш", "haptics", true)
                addSwitch(c, "Звук клавиш", "sound", false)
            }

            "keys" -> card(content) { c ->
                addSwitch(c, "Цифровой ряд над буквами", "number_row", false)
                addSwitch(c, "Показывать превью символов", "key_preview", true)
                addSwitch(c, "Панель редактора", "editor_enabled", true)
                addSwitch(c, "Управление курсором свайпом по пробелу", "space_cursor", true)
                addSwitch(c, "Голос по удержанию пробела", "voice_hold", true)
            }

            "text" -> card(content) { c ->
                addSwitch(c, "Автокоррекция при пробеле", "autocorrect", true)
                addSwitch(c, "Автокапитализация", "autocap", true)
                addSwitch(c, "Двойной пробел → точка", "double_space_period", true)
                addSwitch(c, "Свайп-ввод", "swipe_enabled", true)
                addSwitch(c, "Запоминать язык", "remember_language", true)
            }

            "gestures" -> card(content) { c ->
                addSwitch(c, "Свайп по пробелу — курсор", "space_cursor", true)
                addSwitch(c, "Удержание пробела — голос", "voice_hold", true)
                addInfo(c, "Удержание «е» даёт «ё», а верхнего ряда — цифры. Двойной пробел ставит точку. Backspace сразу после автокоррекции откатывает исправление.")
            }

            "top_panel" -> card(content) { c ->
                addSwitch(c, "Подсказки слов", "suggestions_enabled", true)
                addSwitch(c, "Превью символов", "key_preview", true)
                addInfo(c, "Остальные подсказки (emoji, email, контакты) появятся позже: сейчас панель показывает слова словаря.")
            }

            "personalization" -> {
                card(content) { c ->
                    addSwitch(c, "Запоминать ввод", "learn_input", true)
                    addSwitch(
                        c,
                        "Облачные подсказки вместо локальных",
                        null,
                        !provider.localEnabled,
                    ) { checked -> provider.localEnabled = !checked }
                    addInfo(c, "Локальный режим отвечает на устройстве, облачный — через провайдера из вкладки «Нейросеть».")
                }
                val dictionary = SettingsUi.card(this, colors, "Словарь")
                SettingsUi.addRow(
                    dictionary,
                    SettingsUi.button(this, "Очистить персональный словарь", colors) {
                        AlertDialog.Builder(this)
                            .setMessage("Удалить выученные слова и связки?")
                            .setPositiveButton("Очистить") { _, _ ->
                                PersonalModel(this).clear()
                            }
                            .setNegativeButton("Отмена", null)
                            .show()
                    },
                    this,
                    colors,
                )
                content.addView(dictionary, cardParams())
            }
        }

        content.addView(
            SettingsUi.caption(this, "Изменения применятся при следующем показе клавиатуры.", colors),
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            },
        )
        SettingsUi.applyNavigationInsets(this, root)
        setContentView(root)
    }

    private fun buildToolbar(title: String): View {
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setBackgroundColor(colors.window)
        bar.setPadding(dp(8), dp(8), dp(8), dp(8))
        val back = TextView(this)
        back.text = "←"
        back.textSize = 24f
        back.gravity = Gravity.CENTER
        back.setTextColor(colors.text)
        back.isClickable = true
        back.contentDescription = "Назад"
        back.setOnClickListener { finish() }
        bar.addView(back, LinearLayout.LayoutParams(dp(44), dp(44)))
        val label = TextView(this)
        label.text = title
        label.textSize = 22f
        label.typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
        label.setTextColor(colors.text)
        bar.addView(label, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        return bar
    }

    private fun card(content: LinearLayout, block: (LinearLayout) -> Unit) {
        val card = SettingsUi.card(this, colors)
        block(card)
        content.addView(card, cardParams())
    }

    private fun cardParams(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(10)
        }

    private fun addSwitch(
        card: LinearLayout,
        title: String,
        key: String?,
        default: Boolean,
        onChange: ((Boolean) -> Unit)? = null,
    ) {
        val checked = if (key == null) default else prefs.getBoolean(key, default)
        val view = SettingsUi.switchRow(this, title, checked, colors) { value ->
            if (key != null) prefs.edit().putBoolean(key, value).apply()
            onChange?.invoke(value)
        }
        SettingsUi.addRow(card, view, this, colors)
    }

    private fun addInfo(card: LinearLayout, text: String) {
        SettingsUi.addRow(card, SettingsUi.caption(this, text, colors), this, colors)
    }

    private fun titleFor(screen: String): String = when (screen) {
        "sound" -> "Звук и вибрация"
        "keys" -> "Клавиши"
        "text" -> "Ввод текста"
        "gestures" -> "Жесты и голос"
        "top_panel" -> "Верхняя панель"
        "personalization" -> "Персонализация"
        else -> "Настройки"
    }

    private fun dp(value: Int): Int = SettingsUi.dp(this, value)

    companion object {
        const val EXTRA_SCREEN = "screen"
    }
}
