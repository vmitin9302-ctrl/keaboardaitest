package io.keaboard.ai.settings

import android.app.Activity
import android.content.SharedPreferences
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Экран «Языки»: активная раскладка и запоминание последнего языка. */
class LanguagesActivity : Activity() {

    private lateinit var prefs: SharedPreferences
    private lateinit var colors: UiColors
    private val checks = mutableListOf<Pair<Boolean, TextView>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("keaboard_settings", MODE_PRIVATE)
        colors = SettingsUi.colors(this)
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(colors.window))

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(colors.window)
        root.addView(buildToolbar())

        val scroll = ScrollView(this)
        val content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(dp(16), dp(8), dp(16), dp(24))
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        content.addView(SettingsUi.title(this, "Языки", colors))
        content.addView(SettingsUi.caption(this, "Активная раскладка применяется к клавиатуре", colors))

        content.addView(SettingsUi.caption(this, "ДОБАВЛЕННЫЕ", colors))
        val languages = SettingsUi.card(this, colors)
        addLanguage(languages, "Русский", "ЙЦУКЕН", true)
        addLanguage(languages, "English", "QWERTY", false)
        content.addView(languages, cardParams())

        val behavior = SettingsUi.card(this, colors, "Поведение")
        SettingsUi.addRow(
            behavior,
            SettingsUi.switchRow(
                this,
                "Запоминать последний язык",
                prefs.getBoolean("remember_language", true),
                colors,
            ) { checked ->
                prefs.edit().putBoolean("remember_language", checked).apply()
            },
            this,
            colors,
        )
        SettingsUi.addRow(
            behavior,
            SettingsUi.caption(this, "Кнопка с глобусом переключает RU/EN во время ввода.", colors),
            this,
            colors,
        )
        content.addView(behavior, cardParams())

        SettingsUi.applyNavigationInsets(this, root)
        setContentView(root)
        refreshChecks()
    }

    private fun addLanguage(card: LinearLayout, title: String, subtitle: String, russian: Boolean) {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(0, dp(10), 0, dp(10))
        row.isClickable = true
        val text = LinearLayout(this)
        text.orientation = LinearLayout.VERTICAL
        val titleView = TextView(this)
        titleView.text = title
        titleView.textSize = 15f
        titleView.setTextColor(colors.text)
        val subtitleView = TextView(this)
        subtitleView.text = subtitle
        subtitleView.textSize = 12f
        subtitleView.setTextColor(colors.secondary)
        text.addView(titleView)
        text.addView(subtitleView)
        row.addView(text, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val check = TextView(this)
        check.textSize = 20f
        check.setTextColor(colors.accent)
        row.addView(check, LinearLayout.LayoutParams(dp(28), LinearLayout.LayoutParams.WRAP_CONTENT))
        row.setOnClickListener {
            prefs.edit()
                .putBoolean("remember_language", true)
                .putBoolean("last_russian", russian)
                .apply()
            refreshChecks()
        }
        SettingsUi.addRow(card, row, this, colors)
        checks.add(russian to check)
    }

    private fun refreshChecks() {
        val current = prefs.getBoolean("last_russian", true)
        checks.forEach { (russian, check) ->
            check.text = if (russian == current) "✓" else ""
            check.contentDescription = if (russian == current) "Выбрано" else ""
        }
    }

    private fun buildToolbar(): View {
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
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
        val title = TextView(this)
        title.text = "Языки"
        title.textSize = 22f
        title.typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
        title.setTextColor(colors.text)
        bar.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        return bar
    }

    private fun cardParams(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(10)
        }

    private fun dp(value: Int): Int = SettingsUi.dp(this, value)
}
