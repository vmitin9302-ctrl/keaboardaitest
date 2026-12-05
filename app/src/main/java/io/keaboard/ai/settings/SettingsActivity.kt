package io.keaboard.ai.settings

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.keaboard.ai.R
import io.keaboard.ai.clipboard.ClipboardStore
import io.keaboard.ai.engine.PersonalModel
import io.keaboard.ai.llm.ProviderSettings
import io.keaboard.ai.llm.local.BundledModel
import io.keaboard.ai.llm.local.LlamaBridge
import io.keaboard.ai.llm.local.ModelCatalog
import io.keaboard.ai.llm.local.ModelDownloader
import io.keaboard.ai.ui.Themes

/**
 * Настройки этапа 1. Позже сюда приедут: темы, размеры, провайдеры LLM/API,
 * локальная модель, языки и автозамена.
 */
class SettingsActivity : Activity() {

    private lateinit var prefs: SharedPreferences
    private var micStatusView: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("keaboard_settings", MODE_PRIVATE)

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(20), dp(20), dp(20), dp(20))

        root.addView(title("Keaboard AI"))
        root.addView(caption("Локальная клавиатура с on-device LLM. Этап 1: раскладка, цифровой ряд, буфер обмена, голос."))

        val enableButtons = LinearLayout(this)
        enableButtons.orientation = LinearLayout.VERTICAL
        enableButtons.addView(button("Включить клавиатуру в системе") {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        })
        enableButtons.addView(button("Выбрать текущую клавиатуру") {
            val manager = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            manager.showInputMethodPicker()
        })
        root.addView(enableButtons)

        root.addView(section("Раскладка"))

        val numberRow = CheckBox(this)
        numberRow.text = "Цифровой ряд над буквами"
        numberRow.isChecked = prefs.getBoolean("number_row", false)
        numberRow.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean("number_row", checked).apply()
        }
        root.addView(numberRow)

        root.addView(section("Тема"))

        val themePrefs = getSharedPreferences("keaboard_settings", MODE_PRIVATE)
        val themeStatus = caption("")
        fun refreshThemeLabel() {
            val preference = themePrefs.getString(Themes.PREF_THEME, Themes.AUTO)
            themeStatus.text =
                if (preference == null || preference == Themes.AUTO) "Сейчас: авто (по системе)"
                else "Сейчас: ${Themes.byId(preference).title}"
        }
        root.addView(button("Авто (по системе)") {
            themePrefs.edit().putString(Themes.PREF_THEME, Themes.AUTO).apply()
            refreshThemeLabel()
        })
        Themes.all.forEach { theme ->
            root.addView(button(theme.title) {
                themePrefs.edit().putString(Themes.PREF_THEME, theme.id).apply()
                refreshThemeLabel()
            })
        }
        refreshThemeLabel()
        root.addView(themeStatus)
        root.addView(caption("Тема применится при следующем показе клавиатуры."))

        root.addView(section("Поведение"))

        val behavior = getSharedPreferences("keaboard_settings", MODE_PRIVATE)
        listOf(
            "autocorrect" to "Автокоррекция при пробеле",
            "autocap" to "Автокапитализация в начале предложения",
            "haptics" to "Виброотклик клавиш",
            "key_preview" to "Показывать букву над клавишей",
        ).forEach { (key, title) ->
            val toggle = CheckBox(this)
            toggle.text = title
            toggle.isChecked = behavior.getBoolean(key, true)
            toggle.setOnCheckedChangeListener { _, checked ->
                behavior.edit().putBoolean(key, checked).apply()
            }
            root.addView(toggle)
        }

        root.addView(section("Ещё настройки"))

        fun toggleRow(title: String, key: String, default: Boolean) {
            val toggle = CheckBox(this)
            toggle.text = title
            toggle.isChecked = behavior.getBoolean(key, default)
            toggle.setOnCheckedChangeListener { _, checked -> behavior.edit().putBoolean(key, checked).apply() }
            root.addView(toggle)
        }

        fun choiceRow(title: String, key: String, options: List<Pair<String, String>>, default: String) {
            val label = TextView(this)
            label.textSize = 15f
            label.setPadding(0, dp(8), 0, dp(4))
            var current = behavior.getString(key, default) ?: default
            fun render() {
                val text = options.firstOrNull { it.second == current }?.first ?: current
                label.text = getString(R.string.setting_choice, title, text)
            }
            render()
            label.isClickable = true
            label.setOnClickListener {
                AlertDialog.Builder(this)
                    .setTitle(title)
                    .setItems(options.map { it.first }.toTypedArray()) { _, which ->
                        current = options[which].second
                        behavior.edit().putString(key, current).apply()
                        render()
                    }
                    .show()
            }
            root.addView(label)
        }

        toggleRow("Звук клавиш", "sound", false)
        toggleRow("Свайп-ввод", "swipe_enabled", true)
        toggleRow("Двойной пробел → точка", "double_space_period", true)
        toggleRow("Запоминать язык", "remember_language", true)
        toggleRow("Сохранять историю копирований", "clipboard_enabled", true)

        choiceRow(
            "Высота клавиш",
            "keyboard_height",
            listOf("Компактная" to "compact", "Обычная" to "normal", "Высокая" to "tall"),
            "normal",
        )
        choiceRow(
            "Долгое нажатие",
            "long_press_ms",
            listOf("250 мс" to "250", "380 мс" to "380", "500 мс" to "500"),
            "380",
        )
        choiceRow(
            "Буфер: время жизни",
            "clipboard_ttl_minutes",
            listOf("15 минут" to "15", "1 час" to "60", "1 день" to "1440", "Не удалять" to "0"),
            "60",
        )

        val personalModel = PersonalModel(this)
        val dictionaryStats = caption("")
        fun renderStats() {
            val (words, pairs) = personalModel.stats()
            dictionaryStats.text = getString(R.string.dictionary_stats, words, pairs)
        }
        renderStats()
        root.addView(dictionaryStats)
        root.addView(button("Сбросить личный словарь") {
            AlertDialog.Builder(this)
                .setMessage("Удалить выученные слова и связки?")
                .setPositiveButton("Сбросить") { _, _ ->
                    personalModel.clear()
                    renderStats()
                }
                .setNegativeButton("Отмена", null)
                .show()
        })
        root.addView(section("Микрофон"))

        val micStatus = caption("")
        micStatusView = micStatus
        updateMicStatus(micStatus)
        root.addView(micStatus)
        root.addView(button("Разрешить микрофон") {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MIC)
        })
        root.addView(caption("Нужен для голосового ввода по долгому нажатию на пробел."))

        root.addView(section("Буфер обмена"))
        val clipboard = ClipboardStore(this)
        val clipStatus = caption("Записей в истории: ${clipboard.items().size}")
        root.addView(clipStatus)
        root.addView(button("Очистить историю") {
            clipboard.clear()
            clipStatus.text = "Записей в истории: 0"
        })

        root.addView(section("Провайдер LLM"))

        val provider = ProviderSettings(this)
        val baseUrlField = input("Base URL", provider.baseUrl)
        root.addView(baseUrlField)
        val modelField = input("Модель", provider.model)
        root.addView(modelField)
        val keyField = input("API-ключ", "", password = true)
        keyField.hint =
            if (provider.hasApiKey()) "ключ сохранён — введите новый, чтобы заменить"
            else "sk-or-…"
        root.addView(keyField)

        val providerStatus = caption(
            if (provider.isConfigured()) "Статус: настроено, ключ в Keystore"
            else "Статус: ключ не задан",
        )
        root.addView(providerStatus)
        root.addView(button("Сохранить провайдера") {
            provider.baseUrl = baseUrlField.text.toString()
            provider.model = modelField.text.toString()
            val newKey = keyField.text.toString()
            if (newKey.isNotBlank()) {
                provider.apiKey = newKey
                keyField.setText("")
            }
            providerStatus.text =
                if (provider.isConfigured()) "Статус: настроено, ключ в Keystore"
                else "Статус: ключ не задан"
        })
        root.addView(caption("Ключ шифруется ключом AndroidKeyStore; в код и логи не попадает."))

        root.addView(section("Нейросеть: правила и промпты"))

        fun providerChoice(
            title: String,
            currentLabel: String,
            options: List<Pair<String, String>>,
            onPick: (String) -> Unit,
        ) {
            val label = TextView(this)
            label.textSize = 15f
            label.setPadding(0, dp(8), 0, dp(4))
            var current = currentLabel
            fun render() {
                label.text = getString(R.string.setting_choice, title, current)
            }
            render()
            label.isClickable = true
            label.setOnClickListener {
                AlertDialog.Builder(this)
                    .setTitle(title)
                    .setItems(options.map { it.first }.toTypedArray()) { _, which ->
                        current = options[which].first
                        onPick(options[which].second)
                        render()
                    }
                    .show()
            }
            root.addView(label)
        }

        val systemPromptField = input("System prompt", provider.systemPrompt)
        systemPromptField.minLines = 2
        root.addView(systemPromptField)
        root.addView(button("Сохранить промпт") {
            provider.systemPrompt = systemPromptField.text.toString()
        })

        listOf(
            "Лаконичный" to "Отвечай максимально кратко, только по делу.",
            "Деловой" to "Отвечай в деловом тоне, без сленга и эмодзи.",
            "Дружелюбный" to "Отвечай дружелюбно и тепло, но без воды.",
            "Без объяснений" to "Возвращай только результат, без пояснений и вступлений.",
        ).forEach { (title, prompt) ->
            root.addView(button(title) {
                provider.systemPrompt = prompt
                systemPromptField.setText(prompt)
            })
        }

        providerChoice("Температура", provider.temperature.toString(), listOf("0.1" to "0.1", "0.3" to "0.3", "0.7" to "0.7", "1.0" to "1.0")) {
            provider.temperature = it.toFloat()
        }
        providerChoice("Макс. токенов", provider.maxTokens.toString(), listOf("128" to "128", "256" to "256", "512" to "512", "1024" to "1024")) {
            provider.maxTokens = it.toInt()
        }
        providerChoice("Контекст из поля", provider.contextChars.toString(), listOf("500" to "500", "1500" to "1500", "3000" to "3000")) {
            provider.contextChars = it.toInt()
        }

        val replaceToggle = CheckBox(this)
        replaceToggle.text = "«Свой промпт» заменяет исходный текст"
        replaceToggle.isChecked = provider.customPromptReplace
        replaceToggle.setOnCheckedChangeListener { _, checked -> provider.customPromptReplace = checked }
        root.addView(replaceToggle)
        root.addView(section("Локальная модель (офлайн)"))

        val downloader = ModelDownloader(this)
        root.addView(
            caption(
                if (LlamaBridge.isAvailable()) "Ядро llama.cpp загружено (arm64)"
                else "Нативное ядро недоступно: локальный режим не заработает",
            ),
        )

        val localToggle = CheckBox(this)
        localToggle.text = "Отвечать локально, без интернета"
        localToggle.isChecked = provider.localEnabled
        localToggle.setOnCheckedChangeListener { _, checked -> provider.localEnabled = checked }
        root.addView(localToggle)

        val refreshAll = mutableListOf<() -> Unit>()

        ModelCatalog.models.forEach { model ->
            val bundled = BundledModel.isBundled(this, model)
            root.addView(
                caption(
                    "${model.title} · ${model.sizeLabel}" +
                        if (bundled) " · встроена в приложение" else "",
                ),
            )
            root.addView(caption(model.description))

            val state = caption("")
            val refreshState: () -> Unit = {
                val ready = downloader.isDownloaded(model)
                val selected = provider.localModelId == model.id
                state.text = when {
                    ready && selected -> "Готова и выбрана"
                    ready -> "Готова"
                    bundled -> "Встроена: подготовится при первом запросе"
                    selected -> "Не готова (выбрана)"
                    else -> "Не скачана"
                }
            }
            refreshAll.add(refreshState)
            refreshState()
            root.addView(state)

            root.addView(button("Выбрать") {
                provider.localModelId = model.id
                refreshAll.forEach { it() }
            })

            if (bundled) {
                root.addView(button("Подготовить сейчас") {
                    state.text = "Копирование модели…"
                    BundledModel.prepare(this, model) { ok ->
                        refreshState()
                        if (!ok) state.text = "Не удалось подготовить модель"
                    }
                })
            }

            root.addView(button("Скачать / удалить") {
                if (downloader.isDownloaded(model)) {
                    downloader.delete(model)
                    refreshState()
                } else if (bundled) {
                    state.text = "Встроена — скачивать не нужно"
                } else {
                    state.text = getString(R.string.loading_percent, 0)
                    downloader.download(
                        model = model,
                        onProgress = { percent ->
                            state.text = getString(R.string.loading_percent, percent)
                        },
                        onDone = { refreshState() },
                        onError = { message ->
                            state.text = getString(R.string.error_prefix, message)
                        },
                    )
                }
            })
        }

        root.addView(section("Дальше"))
        root.addView(caption("• поиск GIF и стикеров\n• полноценная трассировка свайпа (сейчас — по пройденным клавишам)\n• вынос локальной модели в отдельный процесс"))
        root.addView(button("О программе") {
            startActivity(Intent(this, AboutActivity::class.java))
        })

        val scroll = ScrollView(this)
        scroll.addView(root)
        setContentView(scroll)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_MIC) {
            micStatusView?.let { updateMicStatus(it) }
        }
    }

    private fun updateMicStatus(view: TextView) {
        val granted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        view.text = if (granted) "Статус: доступ есть" else "Статус: доступа нет"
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
        return view
    }

    private fun input(hint: String, value: String, password: Boolean = false): EditText {
        val view = EditText(this)
        view.hint = hint
        view.setText(value)
        view.textSize = 14f
        if (password) {
            view.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        return view
    }

    private fun button(text: String, onClick: () -> Unit): Button {
        val view = Button(this)
        view.text = text
        view.gravity = Gravity.START or Gravity.CENTER_VERTICAL
        view.setOnClickListener { onClick() }
        return view
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val REQUEST_MIC = 1001
    }
}
