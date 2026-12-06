package io.keaboard.ai.settings

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.keaboard.ai.R

/**
 * Главный экран настроек в духе обычной клавиатуры: поиск, популярные
 * переключатели и список разделов. Без AndroidX и фрагментов.
 */
class SettingsHomeActivity : Activity() {

    private lateinit var colors: UiColors
    private lateinit var prefs: android.content.SharedPreferences
    private val searchTargets = mutableListOf<Pair<View, String>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        colors = SettingsUi.colors(this)
        prefs = getSharedPreferences("keaboard_settings", MODE_PRIVATE)
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(colors.window))

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(colors.window)
        root.setPadding(dp(16), dp(16), dp(16), dp(8))

        root.addView(SettingsUi.title(this, "Keaboard AI", colors))
        root.addView(SettingsUi.caption(this, "Клавиатура с локальной LLM", colors))

        val search = EditText(this)
        search.hint = "Поиск настроек"
        search.setTextSize(14f)
        search.setTextColor(colors.text)
        search.setHintTextColor(colors.secondary)
        search.setPadding(dp(12), dp(8), dp(12), dp(8))
        search.background = SettingsUi.cardBackground(this, colors)
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = filter(s?.toString().orEmpty())
        })
        root.addView(search, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44)).apply {
            topMargin = dp(8)
            bottomMargin = dp(12)
        })

        val scroll = ScrollView(this)
        scroll.isFillViewport = true
        val content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        content.addView(SettingsUi.caption(this, "ПОПУЛЯРНЫЕ НАСТРОЙКИ", colors))
        val popular = LinearLayout(this)
        popular.orientation = LinearLayout.VERTICAL
        addPopularRow(
            popular,
            popularCard("Цифровой ряд", "Над буквами", "number_row", false),
            popularCard("Редактор", "Выделение и курсор", "editor_enabled", true),
        )
        addPopularRow(
            popular,
            popularCard("Превью", "Буква над клавишей", "key_preview", true),
            popularCard("Заглавные", "После точки", "autocap", true),
        )
        content.addView(popular)

        content.addView(SettingsUi.caption(this, "НАСТРОЙКИ", colors))
        val sections = SettingsUi.card(this, colors)
        addSection(sections, R.drawable.ic_kb_clipboard, "Клавиатура", "Раскладка, буфер, голос") {
            openAdvanced(0)
        }
        addSection(sections, R.drawable.ic_kb_globe, "Языки", "Русский и English") {
            startActivity(Intent(this, LanguagesActivity::class.java))
        }
        addSection(sections, R.drawable.ic_kb_palette, "Темы", "10 премиум-тем и фон") {
            startActivity(Intent(this, ThemeGalleryActivity::class.java))
        }
        addSection(sections, R.drawable.ic_kb_palette, "Внешний вид", "Высота, стиль клавиш, фото") {
            openAdvanced(1)
        }
        addSection(sections, R.drawable.ic_kb_mic, "Звук и вибрация", "Отклик и звук клавиш") {
            openDetail("sound")
        }
        addSection(sections, R.drawable.ic_kb_shift, "Клавиши", "Курсор, превью, цифры") {
            openDetail("keys")
        }
        addSection(sections, R.drawable.ic_kb_edit, "Ввод текста", "Автокоррекция и свайп") {
            openDetail("text")
        }
        addSection(sections, R.drawable.ic_kb_mic, "Жесты и голос", "Пробел, голос, подсказки") {
            openDetail("gestures")
        }
        addSection(sections, R.drawable.ic_kb_sparkles, "Верхняя панель", "Подсказки и превью") {
            openDetail("top_panel")
        }
        addSection(sections, R.drawable.ic_kb_settings, "Персонализация", "Словарь и облако") {
            openDetail("personalization")
        }
        addSection(sections, R.drawable.ic_kb_sparkles, "Нейросеть", "Провайдер, промпты, роли") {
            openAdvanced(2)
        }
        addSection(sections, R.drawable.ic_kb_stop, "Модели", "Локальная LLM и GGUF") {
            openAdvanced(3)
        }
        addSection(sections, R.drawable.ic_kb_settings, "О приложении", "Версия и лицензии") {
            startActivity(Intent(this, AboutActivity::class.java))
        }
        content.addView(sections)

        content.addView(
            SettingsUi.caption(this, "Изменения применяются при следующем показе клавиатуры.", colors),
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
                bottomMargin = dp(16)
            },
        )

        SettingsUi.applyNavigationInsets(this, root)
        setContentView(root)
    }

    private fun filter(query: String) {
        val needle = query.trim().lowercase()
        searchTargets.forEach { (view, text) ->
            view.visibility = if (needle.isEmpty() || text.lowercase().contains(needle)) {
                View.VISIBLE
            } else {
                View.GONE
            }
        }
    }

    private fun addPopularRow(container: LinearLayout, left: View, right: View) {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        val params = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        params.bottomMargin = dp(8)
        container.addView(row, params)
        row.addView(left, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(6)
        })
        row.addView(right, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(6)
        })
    }

    private fun popularCard(title: String, subtitle: String, key: String, default: Boolean): View {
        val card = SettingsUi.card(this, colors)
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val text = LinearLayout(this)
        text.orientation = LinearLayout.VERTICAL
        val titleView = TextView(this)
        titleView.text = title
        titleView.textSize = 14f
        titleView.setTextColor(colors.text)
        val subtitleView = TextView(this)
        subtitleView.text = subtitle
        subtitleView.textSize = 11f
        subtitleView.setTextColor(colors.secondary)
        text.addView(titleView)
        text.addView(subtitleView)
        row.addView(text, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val toggle = android.widget.Switch(this)
        toggle.isChecked = prefs.getBoolean(key, default)
        toggle.buttonTintList = android.content.res.ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(colors.accent, colors.secondary),
        )
        toggle.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean(key, checked).apply()
        }
        row.addView(toggle, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36)))
        card.addView(row)
        searchTargets.add(card to "$title $subtitle")
        return card
    }

    private fun addSection(
        card: LinearLayout,
        icon: Int,
        title: String,
        subtitle: String,
        onClick: () -> Unit,
    ) {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(0, dp(10), 0, dp(10))
        row.isClickable = true
        val iconView = ImageView(this)
        iconView.setImageResource(icon)
        iconView.imageTintList = android.content.res.ColorStateList.valueOf(colors.accent)
        iconView.scaleType = ImageView.ScaleType.CENTER_INSIDE
        iconView.setPadding(dp(4), dp(4), dp(4), dp(4))
        row.addView(iconView, LinearLayout.LayoutParams(dp(32), dp(32)))
        val text = LinearLayout(this)
        text.orientation = LinearLayout.VERTICAL
        text.setPadding(dp(10), 0, dp(6), 0)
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
        val arrow = TextView(this)
        arrow.text = "›"
        arrow.textSize = 20f
        arrow.gravity = Gravity.CENTER
        arrow.setTextColor(colors.secondary)
        row.addView(arrow, LinearLayout.LayoutParams(dp(24), dp(32)))
        row.setOnClickListener { onClick() }
        SettingsUi.addRow(card, row, this, colors)
        searchTargets.add(row to "$title $subtitle")
    }

    private fun openDetail(screen: String) {
        startActivity(
            Intent(this, SettingsDetailActivity::class.java).putExtra(SettingsDetailActivity.EXTRA_SCREEN, screen),
        )
    }

    private fun openAdvanced(tab: Int) {
        startActivity(Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_TAB, tab))
    }

    private fun dp(value: Int): Int = SettingsUi.dp(this, value)
}
