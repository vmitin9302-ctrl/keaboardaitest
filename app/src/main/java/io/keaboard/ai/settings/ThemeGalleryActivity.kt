package io.keaboard.ai.settings

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.keaboard.ai.ui.ThemePreviewView
import io.keaboard.ai.ui.ThemeResolver
import io.keaboard.ai.ui.Themes

/** Галерея тем: карточки с превью, выбор в один тап. */
class ThemeGalleryActivity : Activity() {

    private lateinit var prefs: android.content.SharedPreferences
    private lateinit var colors: UiColors
    private val checks = mutableListOf<Pair<String, TextView>>()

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

        content.addView(SettingsUi.caption(this, "10 премиум-тем с фонами и 4 классические палитры", colors))
        content.addView(
            SettingsUi.button(this, "Фото на фон / своё фото или GIF", colors) {
                startActivity(Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_TAB, 1))
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
                bottomMargin = dp(12)
            },
        )

        val grid = LinearLayout(this)
        grid.orientation = LinearLayout.VERTICAL
        content.addView(grid)

        val all = Themes.all
        all.chunked(2).forEach { pair ->
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            grid.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(10)
            })
            pair.forEach { theme ->
                row.addView(themeCard(theme), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(5)
                    marginStart = dp(5)
                })
            }
            if (pair.size == 1) {
                row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            }
        }

        val customPath = prefs.getString(ThemeResolver.PREF_CUSTOM_BG, null)
        if (!customPath.isNullOrBlank()) {
            val custom = ThemeResolver.customTheme(this)
            content.addView(
                SettingsUi.caption(this, "СВОЁ ФОТО", colors),
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(8)
                },
            )
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.addView(themeCard(custom), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(5)
            })
            row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            content.addView(row)
        }

        setContentView(root)
        SettingsUi.applyNavigationInsets(this, root)
        refreshChecks()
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
        val label = TextView(this)
        label.text = "Темы"
        label.textSize = 22f
        label.typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
        label.setTextColor(colors.text)
        bar.addView(label, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        return bar
    }

    private fun themeCard(theme: io.keaboard.ai.ui.KeyTheme): View {
        val card = SettingsUi.card(this, colors)
        val preview = ThemePreviewView(this)
        preview.showTheme(theme, maxWidth = 480)
        card.addView(preview, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(92)))

        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(0, dp(6), 0, 0)
        val title = TextView(this)
        title.text = theme.title
        title.textSize = 12.5f
        title.setTextColor(colors.text)
        title.maxLines = 2
        row.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val check = TextView(this)
        check.textSize = 18f
        check.setTextColor(colors.accent)
        row.addView(check, LinearLayout.LayoutParams(dp(24), LinearLayout.LayoutParams.WRAP_CONTENT))
        card.addView(row)
        checks.add(theme.id to check)

        card.isClickable = true
        card.contentDescription = "Тема ${theme.title}"
        card.setOnClickListener {
            prefs.edit().putString(Themes.PREF_THEME, theme.id).apply()
            refreshChecks()
        }
        return card
    }

    private fun refreshChecks() {
        val selected = prefs.getString(Themes.PREF_THEME, Themes.AUTO) ?: Themes.AUTO
        checks.forEach { (id, check) ->
            check.text = if (id == selected) "✓" else ""
            check.contentDescription = if (id == selected) "Выбрано" else ""
        }
    }

    private fun dp(value: Int): Int = SettingsUi.dp(this, value)
}
