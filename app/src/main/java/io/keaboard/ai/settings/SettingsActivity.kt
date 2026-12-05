package io.keaboard.ai.settings

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import io.keaboard.ai.R
import io.keaboard.ai.clipboard.ClipboardStore
import io.keaboard.ai.engine.PersonalModel
import io.keaboard.ai.llm.ChatMessage
import io.keaboard.ai.llm.ChatRequestBuilder
import io.keaboard.ai.llm.CloudProviders
import io.keaboard.ai.llm.LlmClient
import io.keaboard.ai.llm.OpenAiCompatibleClient
import io.keaboard.ai.llm.ProviderSettings
import io.keaboard.ai.llm.local.BundledModel
import io.keaboard.ai.llm.local.LlamaBridge
import io.keaboard.ai.llm.local.ModelCatalog
import io.keaboard.ai.llm.local.ModelDownloader
import io.keaboard.ai.ui.Themes
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Locale

/**
 * Настройки: клавиатура, темы, провайдер LLM, промпты, локальная модель.
 *
 * Экран собран из карточек: у карточки скруглённый фон и тонкие разделители
 * между строками. Цвета берутся из системной темы (светлая/тёмная), без AndroidX.
 */
class SettingsActivity : Activity() {

    private lateinit var prefs: SharedPreferences
    private lateinit var provider: ProviderSettings
    private lateinit var root: LinearLayout

    private var dark = false

    @Volatile
    private var destroyed = false

    private var micStatusView: TextView? = null
    private var providerStatus: TextView? = null
    private var connectionStatus: TextView? = null
    private var customStatus: TextView? = null
    private var checkClient: LlmClient? = null
    private var ggufBusy = false

    private val refreshers = mutableListOf<() -> Unit>()

    private val textColor: Int
        get() = if (dark) 0xFFECEDEF.toInt() else 0xFF1B1C1E.toInt()

    private val secondaryColor: Int
        get() = if (dark) 0xFF9AA0A6.toInt() else 0xFF6B7076.toInt()

    private val accentColor: Int
        get() = if (dark) 0xFF5B8CFF.toInt() else 0xFF2B6EF3.toInt()

    private val cardColor: Int
        get() = if (dark) 0xFF1E1F22.toInt() else 0xFFFFFFFF.toInt()

    private val windowColor: Int
        get() = if (dark) 0xFF121316.toInt() else 0xFFF4F5F7.toInt()

    private val dividerColor: Int
        get() = if (dark) 0xFF2C2E33.toInt() else 0xFFE6E8EB.toInt()

    private val successColor: Int
        get() = if (dark) 0xFF81C995.toInt() else 0xFF188038.toInt()

    private val errorColor: Int
        get() = if (dark) 0xFFF28B82.toInt() else 0xFFD93025.toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        destroyed = false
        prefs = getSharedPreferences("keaboard_settings", MODE_PRIVATE)
        provider = ProviderSettings(this)
        dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        window.setBackgroundDrawable(ColorDrawable(windowColor))

        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(16), dp(16), dp(16), dp(24))
        root.setBackgroundColor(windowColor)

        root.addView(title("Keaboard AI"))
        root.addView(caption("Локальная клавиатура с on-device LLM: раскладка, подсказки, буфер, голос и помощник."))

        buildKeyboardCard()
        buildThemeCard()
        buildBehaviorCard()
        buildSizesCard()
        buildDictionaryCard()
        buildMicCard()
        buildClipboardCard()
        buildProviderCard()
        buildPromptCard()
        buildGenerationCard()
        buildLocalSettingsCard()
        buildModelCards()
        buildCustomModelCard()

        root.addView(caption("• поиск GIF и стикеров\n• трассировка свайпа по координатам\n• вынос локальной модели в отдельный процесс"))
        root.addView(button("О программе") { startActivity(Intent(this, AboutActivity::class.java)) })

        val scroll = ScrollView(this)
        scroll.addView(root)
        setContentView(scroll)
    }

    override fun onDestroy() {
        destroyed = true
        checkClient?.cancel()
        checkClient = null
        super.onDestroy()
    }

    // ------------------------------------------------------------------ карточки

    private fun buildKeyboardCard() {
        card("Клавиатура") { c ->
            row(c, button("Включить клавиатуру в системе") {
                startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            })
            row(c, button("Выбрать текущую клавиатуру") {
                val manager = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                manager.showInputMethodPicker()
            })
            row(c, switchRow("Цифровой ряд над буквами", prefs.getBoolean("number_row", false)) { checked ->
                prefs.edit().putBoolean("number_row", checked).apply()
            })
        }
    }

    private fun buildThemeCard() {
        card("Тема") { c ->
            val themePrefs = getSharedPreferences("keaboard_settings", MODE_PRIVATE)
            val current = themePrefs.getString(Themes.PREF_THEME, Themes.AUTO) ?: Themes.AUTO
            val options = listOf("Авто (по системе)" to Themes.AUTO) +
                Themes.all.map { it.title to it.id }
            choice(c, "Тема", options, current) { id ->
                themePrefs.edit().putString(Themes.PREF_THEME, id).apply()
            }
            row(c, caption("Тема применится при следующем показе клавиатуры."))
        }
    }

    private fun buildBehaviorCard() {
        card("Поведение") { c ->
            listOf(
                "Автокоррекция при пробеле" to ("autocorrect" to true),
                "Автокапитализация в начале предложения" to ("autocap" to true),
                "Виброотклик клавиш" to ("haptics" to true),
                "Показывать букву над клавишей" to ("key_preview" to true),
                "Звук клавиш" to ("sound" to false),
                "Свайп-ввод" to ("swipe_enabled" to true),
                "Двойной пробел → точка" to ("double_space_period" to true),
                "Запоминать язык" to ("remember_language" to true),
                "Сохранять историю копирований" to ("clipboard_enabled" to true),
            ).forEach { (titleText, setting) ->
                val (key, default) = setting
                row(c, switchRow(titleText, prefs.getBoolean(key, default)) { checked ->
                    prefs.edit().putBoolean(key, checked).apply()
                })
            }
        }
    }

    private fun buildSizesCard() {
        card("Размеры и паузы") { c ->
            choice(
                c,
                "Высота клавиш",
                listOf("Компактная" to "compact", "Обычная" to "normal", "Высокая" to "tall"),
                prefs.getString("keyboard_height", "normal") ?: "normal",
            ) { value -> prefs.edit().putString("keyboard_height", value).apply() }

            choice(
                c,
                "Долгое нажатие",
                listOf("250 мс" to "250", "380 мс" to "380", "500 мс" to "500"),
                prefs.getString("long_press_ms", "380") ?: "380",
            ) { value -> prefs.edit().putString("long_press_ms", value).apply() }

            choice(
                c,
                "Буфер: время жизни",
                listOf("15 минут" to "15", "1 час" to "60", "1 день" to "1440", "Не удалять" to "0"),
                prefs.getString("clipboard_ttl_minutes", "60") ?: "60",
            ) { value -> prefs.edit().putString("clipboard_ttl_minutes", value).apply() }
        }
    }

    private fun buildDictionaryCard() {
        card("Личный словарь") { c ->
            val personalModel = PersonalModel(this)
            val stats = caption("")
            fun renderStats() {
                val (words, pairs) = personalModel.stats()
                stats.text = getString(R.string.dictionary_stats, words, pairs)
            }
            renderStats()
            row(c, stats)
            row(c, button("Сбросить личный словарь") {
                AlertDialog.Builder(this)
                    .setMessage("Удалить выученные слова и связки?")
                    .setPositiveButton("Сбросить") { _, _ ->
                        personalModel.clear()
                        renderStats()
                    }
                    .setNegativeButton("Отмена", null)
                    .show()
            })
        }
    }

    private fun buildMicCard() {
        card("Микрофон") { c ->
            val micStatus = caption("")
            micStatusView = micStatus
            updateMicStatus(micStatus)
            row(c, micStatus)
            row(c, button("Разрешить микрофон") {
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MIC)
            })
            row(c, caption("Нужен для голосового ввода по долгому нажатию на пробел."))
        }
    }

    private fun buildClipboardCard() {
        card("Буфер обмена") { c ->
            val clipboard = ClipboardStore(this)
            val clipStatus = caption("Записей в истории: ${clipboard.items().size}")
            row(c, clipStatus)
            row(c, button("Очистить историю") {
                clipboard.clear()
                clipStatus.text = "Записей в истории: 0"
            })
        }
    }

    // ------------------------------------------------------------- провайдер LLM

    private fun buildProviderCard() {
        card("Провайдер LLM") { c ->
            val baseUrlField = input("Base URL", provider.baseUrl)
            row(c, baseUrlField)

            val modelField = input("Модель", provider.model)
            row(c, modelField)

            val keyField = input("API-ключ", "", password = true)
            keyField.hint =
                if (provider.hasApiKey()) "ключ сохранён — введите новый, чтобы заменить"
                else "sk-or-…"
            row(c, keyField)

            val statusView = caption("")
            providerStatus = statusView
            fun renderProviderStatus() {
                statusView.text =
                    if (provider.isConfigured()) {
                        "Статус: настроено · ${provider.model}"
                    } else {
                        "Статус: ключ не задан"
                    }
            }
            renderProviderStatus()
            row(c, statusView)

            row(c, button("Выбрать готовый сервис") {
                val presets = CloudProviders.all
                AlertDialog.Builder(this)
                    .setTitle("Готовый сервис")
                    .setItems(presets.map { it.title }.toTypedArray()) { _, which ->
                        val preset = presets[which]
                        baseUrlField.setText(preset.baseUrl)
                        modelField.setText(preset.model)
                        provider.baseUrl = preset.baseUrl
                        provider.model = preset.model
                        keyField.hint =
                            if (preset.requiresKey) "Ключ ${preset.title}"
                            else "Для Ollama ключ не нужен"
                        renderProviderStatus()
                    }
                    .show()
            })

            row(c, button("Сохранить провайдера") {
                provider.baseUrl = baseUrlField.text.toString()
                provider.model = modelField.text.toString()
                val newKey = keyField.text.toString()
                if (newKey.isNotBlank()) {
                    provider.apiKey = newKey
                    keyField.setText("")
                }
                renderProviderStatus()
            })

            val checkStatus = status("Проверка не запускалась")
            connectionStatus = checkStatus
            row(c, button("Проверить подключение") {
                checkConnection(
                    baseUrl = baseUrlField.text.toString(),
                    model = modelField.text.toString(),
                    typedKey = keyField.text.toString(),
                )
            })
            row(c, checkStatus)
            row(c, caption("Ключ шифруется ключом AndroidKeyStore; в код и логи не попадает."))
        }
    }

    /**
     * Тестовый запрос: тот же клиент и формат, что у помощника, но короткий
     * и с temperature = 0. Результат показываем в карточке, а не в тосте.
     */
    private fun checkConnection(baseUrl: String, model: String, typedKey: String) {
        val base = baseUrl.trim().ifEmpty { provider.baseUrl }
        val modelName = model.trim().ifEmpty { provider.model }
        val key = typedKey.trim().ifEmpty { provider.apiKey }
        val localEndpoint = base.startsWith("http://localhost") ||
            base.startsWith("http://127.0.0.1") ||
            base.startsWith("http://[::1]")
        val statusView = connectionStatus ?: return

        checkClient?.cancel()
        checkClient = null

        if (modelName.isBlank()) {
            statusView.text = "Ошибка: не указана модель"
            statusView.setTextColor(errorColor)
            return
        }
        if (!localEndpoint && key.isBlank()) {
            statusView.text = "Ошибка: сначала укажите API-ключ"
            statusView.setTextColor(errorColor)
            return
        }

        statusView.text = "Проверяю подключение…"
        statusView.setTextColor(secondaryColor)

        val requestBody = ChatRequestBuilder(modelName, 0.0, 12)
            .build(listOf(ChatMessage("user", "Ответь одним словом: OK")))
        val client = OpenAiCompatibleClient(base, key)
        checkClient = client
        val answer = StringBuilder()

        client.stream(
            requestBody = requestBody,
            onDelta = { delta -> if (!destroyed) answer.append(delta) },
            onDone = {
                if (!destroyed) {
                    checkClient = null
                    val text = answer.toString().trim()
                    statusView.text = if (text.isEmpty()) "Подключено: пустой ответ" else "Подключено: $text"
                    statusView.setTextColor(successColor)
                }
            },
            onError = { message ->
                if (!destroyed) {
                    checkClient = null
                    statusView.text = "Ошибка: $message"
                    statusView.setTextColor(errorColor)
                }
            },
        )
    }

    // ----------------------------------------------------------------- промпты

    private fun buildPromptCard() {
        card("Нейросеть: промпты") { c ->
            row(c, fieldLabel("System prompt"))
            val systemPromptField = input("Системная инструкция", provider.systemPrompt, minLines = 2)
            row(c, systemPromptField)
            row(c, button("Сохранить system prompt") {
                provider.systemPrompt = systemPromptField.text.toString()
            })

            listOf(
                "Лаконичный" to "Отвечай максимально кратко, только по делу.",
                "Деловой" to "Отвечай в деловом тоне, без сленга и эмодзи.",
                "Дружелюбный" to "Отвечай дружелюбно и тепло, но без воды.",
                "Без объяснений" to "Возвращай только результат, без пояснений и вступлений.",
            ).chunked(2).forEach { pair ->
                val buttons = pair.map { (titleText, prompt) ->
                    button(titleText) {
                        provider.systemPrompt = prompt
                        systemPromptField.setText(prompt)
                    }
                }.toTypedArray()
                row(c, buttonRow(*buttons))
            }

            row(c, fieldLabel("«Переписать»"))
            val rewriteField = input("Инструкция для «Переписать»", provider.promptRewrite, minLines = 2)
            row(c, rewriteField)

            row(c, fieldLabel("«Продолжить»"))
            val continueField = input("Инструкция для «Продолжить»", provider.promptContinue, minLines = 2)
            row(c, continueField)

            row(c, fieldLabel("«Перевести»"))
            val translateField = input("Инструкция для «Перевести»", provider.promptTranslate, minLines = 2)
            row(c, translateField)

            row(c, fieldLabel("Свой пресет: название кнопки"))
            val customTitleField = input("Название", provider.customPresetTitle)
            row(c, customTitleField)

            row(c, fieldLabel("Свой пресет: инструкция"))
            val customInstructionField =
                input("Инструкция своего пресета", provider.customPresetInstruction, minLines = 2)
            row(c, customInstructionField)

            row(
                c,
                switchRow(
                    "«Свой промпт» заменяет исходный текст",
                    provider.customPromptReplace,
                ) { checked -> provider.customPromptReplace = checked },
            )

            val promptStatus = status("Изменения сохраняются кнопкой ниже")
            row(c, button("Сохранить инструкции") {
                provider.promptRewrite = rewriteField.text.toString()
                provider.promptContinue = continueField.text.toString()
                provider.promptTranslate = translateField.text.toString()
                provider.customPresetTitle = customTitleField.text.toString()
                provider.customPresetInstruction = customInstructionField.text.toString()

                // Пустые поля настройки возвращают к стандарту — показываем это в UI.
                rewriteField.setText(provider.promptRewrite)
                continueField.setText(provider.promptContinue)
                translateField.setText(provider.promptTranslate)
                customTitleField.setText(provider.customPresetTitle)
                customInstructionField.setText(provider.customPresetInstruction)
                promptStatus.text = "Инструкции сохранены"
                promptStatus.setTextColor(successColor)
            })

            row(c, button("Сбросить к стандартным") {
                AlertDialog.Builder(this)
                    .setMessage("Вернуть инструкции кнопок и свой пресет к стандартным?")
                    .setPositiveButton("Сбросить") { _, _ ->
                        provider.promptRewrite = ProviderSettings.DEFAULT_PROMPT_REWRITE
                        provider.promptContinue = ProviderSettings.DEFAULT_PROMPT_CONTINUE
                        provider.promptTranslate = ProviderSettings.DEFAULT_PROMPT_TRANSLATE
                        provider.customPresetTitle = ProviderSettings.DEFAULT_CUSTOM_TITLE
                        provider.customPresetInstruction = ProviderSettings.DEFAULT_CUSTOM_INSTRUCTION

                        rewriteField.setText(provider.promptRewrite)
                        continueField.setText(provider.promptContinue)
                        translateField.setText(provider.promptTranslate)
                        customTitleField.setText(provider.customPresetTitle)
                        customInstructionField.setText(provider.customPresetInstruction)
                        promptStatus.text = "Сброшено к стандартным"
                        promptStatus.setTextColor(successColor)
                    }
                    .setNegativeButton("Отмена", null)
                    .show()
            })
            row(c, promptStatus)
        }
    }

    private fun buildGenerationCard() {
        card("Параметры генерации") { c ->
            choice(
                c,
                "Температура",
                listOf("0.1" to "0.1", "0.3" to "0.3", "0.7" to "0.7", "1.0" to "1.0"),
                provider.temperature.toString(),
            ) { value -> provider.temperature = value.toFloat() }

            choice(
                c,
                "Макс. токенов",
                listOf("128" to "128", "256" to "256", "512" to "512", "1024" to "1024"),
                provider.maxTokens.toString(),
            ) { value -> provider.maxTokens = value.toInt() }

            choice(
                c,
                "Контекст из поля",
                listOf("500" to "500", "1500" to "1500", "3000" to "3000"),
                provider.contextChars.toString(),
            ) { value -> provider.contextChars = value.toInt() }
        }
    }

    // --------------------------------------------------------- локальная модель

    private fun buildLocalSettingsCard() {
        card("Локальная модель") { c ->
            row(
                c,
                caption(
                    if (LlamaBridge.isAvailable()) "Ядро llama.cpp загружено (arm64)"
                    else "Нативное ядро недоступно: локальный режим не заработает",
                ),
            )
            row(
                c,
                switchRow("Отвечать локально, без интернета", provider.localEnabled) { checked ->
                    provider.localEnabled = checked
                },
            )

            choice(
                c,
                "Контекст (n_ctx)",
                listOf("1024" to "1024", "2048" to "2048", "4096" to "4096"),
                provider.localContextSize.toString(),
            ) { value -> provider.localContextSize = value.toInt() }

            choice(
                c,
                "Потоки CPU",
                listOf("Авто" to "0", "2" to "2", "4" to "4", "6" to "6"),
                provider.localThreads.toString(),
            ) { value -> provider.localThreads = value.toInt() }

            row(c, caption("n_ctx — верхняя граница контекста; потоки влияют на скорость генерации."))
        }
    }

    private fun buildModelCards() {
        val downloader = ModelDownloader(this)
        refreshers.clear()

        ModelCatalog.models.forEach { model ->
            val bundled = BundledModel.isBundled(this, model)
            val state = status("")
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
            refreshers.add(refreshState)
            refreshState()

            val titleText = buildString {
                append(model.title)
                append(" · ")
                append(model.sizeLabel)
                if (bundled) append(" · в приложении")
            }
            card(titleText) { c ->
                row(c, caption(model.description))
                row(c, state)
                row(c, button("Выбрать") {
                    provider.localModelId = model.id
                    refreshAll()
                })
                if (bundled) {
                    row(c, button("Подготовить сейчас") {
                        state.text = "Копирование модели…"
                        BundledModel.prepare(this, model) { ok ->
                            if (!destroyed) {
                                refreshState()
                                if (!ok) state.text = "Не удалось подготовить модель"
                            }
                        }
                    })
                }
                row(c, button("Скачать / удалить") {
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
                                if (!destroyed) state.text = getString(R.string.loading_percent, percent)
                            },
                            onDone = { if (!destroyed) refreshState() },
                            onError = { message ->
                                if (!destroyed) state.text = getString(R.string.error_prefix, message)
                            },
                        )
                    }
                })
            }
        }
    }

    private fun buildCustomModelCard() {
        card("Свой GGUF") { c ->
            val state = status(customStatusText())
            customStatus = state
            refreshers.add { state.text = customStatusText() }
            row(c, state)
            row(c, button("Выбрать свой .gguf файл") { pickGguf() })
            row(c, button("Выбрать этот файл") {
                val path = provider.customModelPath
                if (path == null || !File(path).isFile) {
                    state.text = "Сначала выберите файл .gguf"
                } else {
                    provider.localModelId = ProviderSettings.CUSTOM_MODEL_ID
                    refreshAll()
                }
            })
            row(c, button("Удалить свой файл") { confirmDeleteCustom() })
            row(c, caption("Файл копируется во внутреннюю папку приложения, оригинал не трогаем."))
        }
    }

    private fun customStatusText(): String {
        val path = provider.customModelPath ?: return "Файл не выбран"
        val file = File(path)
        if (!file.isFile) return "Файл не найден: ${file.name}"
        val selected = provider.localModelId == ProviderSettings.CUSTOM_MODEL_ID
        return buildString {
            append(file.name)
            append(" · ")
            append(formatSize(file.length()))
            if (selected) append(" · выбран")
        }
    }

    private fun refreshAll() {
        refreshers.forEach { it() }
    }

    private fun confirmDeleteCustom() {
        val path = provider.customModelPath ?: return
        AlertDialog.Builder(this)
            .setMessage("Удалить свой GGUF из внутренней папки приложения?")
            .setPositiveButton("Удалить") { _, _ ->
                File(path).delete()
                provider.customModelPath = null
                if (provider.localModelId == ProviderSettings.CUSTOM_MODEL_ID) {
                    provider.localModelId = ModelCatalog.DEFAULT_ID
                }
                refreshAll()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    // ------------------------------------------------------------- импорт GGUF

    private fun pickGguf() {
        if (ggufBusy) return
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        try {
            startActivityForResult(intent, REQUEST_GGUF)
        } catch (e: Exception) {
            customStatus?.text = "Не удалось открыть выбор файла: ${e.message}"
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_GGUF && resultCode == RESULT_OK) {
            data?.data?.let { importGguf(it) }
        }
    }

    private fun importGguf(uri: Uri) {
        if (ggufBusy) return
        ggufBusy = true
        customStatus?.text = "Проверяю файл…"

        Thread {
            val dir = File(filesDir, "models/custom")
            val target = File(dir, "custom.gguf")
            val part = File(dir, "custom.gguf.part")
            try {
                if (!dir.exists() && !dir.mkdirs()) {
                    throw IllegalStateException("Не удалось создать папку модели")
                }
                val expected = contentSize(uri)
                if (expected != null && expected > 0 && dir.usableSpace < expected + 16L * 1024 * 1024) {
                    throw IllegalStateException("Мало места на диске")
                }

                contentResolver.openInputStream(uri).use { input ->
                    if (input == null) throw IllegalStateException("Не удалось открыть файл")
                    if (!hasGgufHeader(input)) {
                        throw IllegalArgumentException("Это не GGUF-файл (нет заголовка GGUF)")
                    }

                    FileOutputStream(part).use { output ->
                        var copied = 4L
                        val buffer = ByteArray(1 shl 20)
                        var lastReport = 0L
                        output.write(GGUF_MAGIC)
                        while (true) {
                            if (destroyed) throw IllegalStateException("Импорт отменён")
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            copied += read
                            if (copied - lastReport >= 32L * 1024 * 1024) {
                                lastReport = copied
                                val progress = if (expected != null && expected > 0) {
                                    "Копирую: ${copied * 100 / expected}%"
                                } else {
                                    "Копирую: ${formatSize(copied)}"
                                }
                                publishCustom(progress)
                            }
                        }
                        output.flush()
                    }
                }

                if (part.length() <= 4) throw IllegalStateException("Файл пустой")
                if (target.exists() && !target.delete()) {
                    throw IllegalStateException("Не удалось заменить старый файл")
                }
                if (!part.renameTo(target)) {
                    throw IllegalStateException("Не удалось сохранить файл")
                }

                runOnUiThread {
                    if (!destroyed) {
                        provider.customModelPath = target.absolutePath
                        provider.localModelId = ProviderSettings.CUSTOM_MODEL_ID
                        ggufBusy = false
                        refreshAll()
                    }
                }
            } catch (e: Exception) {
                part.delete()
                runOnUiThread {
                    if (!destroyed) {
                        ggufBusy = false
                        customStatus?.text = "Ошибка: ${e.message ?: "не удалось импортировать файл"}"
                    }
                }
            }
        }.apply {
            isDaemon = true
            name = "keaboard-gguf-import"
        }.start()
    }

    private fun hasGgufHeader(input: InputStream): Boolean {
        val header = ByteArray(4)
        var read = 0
        while (read < 4) {
            val count = input.read(header, read, 4 - read)
            if (count < 0) break
            read += count
        }
        return read == 4 &&
            header[0] == GGUF_MAGIC[0] &&
            header[1] == GGUF_MAGIC[1] &&
            header[2] == GGUF_MAGIC[2] &&
            header[3] == GGUF_MAGIC[3]
    }

    private fun contentSize(uri: Uri): Long? = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
        }
    } catch (e: Exception) {
        null
    }

    private fun publishCustom(text: String) {
        runOnUiThread {
            if (!destroyed) customStatus?.text = text
        }
    }

    // ------------------------------------------------------------------ helpers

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

    private fun card(titleText: String, block: (LinearLayout) -> Unit) {
        val card = LinearLayout(this)
        card.orientation = LinearLayout.VERTICAL
        card.background = cardBackground()
        card.setPadding(dp(14), dp(14), dp(14), dp(14))

        if (titleText.isNotEmpty()) card.addView(cardTitle(titleText))
        block(card)

        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        )
        params.bottomMargin = dp(10)
        root.addView(card, params)
    }

    private fun row(card: LinearLayout, view: View) {
        if (card.childCount > 0) card.addView(divider())
        card.addView(
            view,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    private fun divider(): View = View(this).apply {
        setBackgroundColor(dividerColor)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(1),
        ).apply {
            topMargin = dp(2)
            bottomMargin = dp(2)
        }
    }

    private fun cardTitle(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 15f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(accentColor)
        setPadding(0, 0, 0, dp(8))
    }

    private fun title(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 24f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(textColor)
        setPadding(0, 0, 0, dp(6))
    }

    private fun caption(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 12.5f
        setTextColor(secondaryColor)
        setPadding(0, dp(6), 0, dp(2))
    }

    private fun status(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 13f
        setTextColor(secondaryColor)
        setPadding(0, dp(8), 0, dp(6))
    }

    private fun fieldLabel(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 14f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(textColor)
        setPadding(0, dp(10), 0, dp(4))
    }

    private fun switchRow(
        text: String,
        checked: Boolean,
        onChange: (Boolean) -> Unit,
    ): Switch = Switch(this).apply {
        this.text = text
        textSize = 15f
        setTextColor(textColor)
        isChecked = checked
        setPadding(0, dp(7), 0, dp(7))
        buttonTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(accentColor, secondaryColor),
        )
        setOnCheckedChangeListener { _, value -> onChange(value) }
    }

    private fun choice(
        card: LinearLayout,
        title: String,
        options: List<Pair<String, String>>,
        current: String,
        onPick: (String) -> Unit,
    ): TextView {
        val label = TextView(this)
        label.textSize = 15f
        label.setTextColor(textColor)
        label.setPadding(0, dp(10), 0, dp(8))
        var value = current

        fun render() {
            val shown = options.firstOrNull { it.second == value }?.first ?: value
            label.text = getString(R.string.setting_choice, title, shown)
        }
        render()

        label.isClickable = true
        label.setOnClickListener {
            val index = options.indexOfFirst { it.second == value }
            AlertDialog.Builder(this)
                .setTitle(title)
                .setSingleChoiceItems(
                    options.map { it.first }.toTypedArray(),
                    index,
                ) { dialog, which ->
                    value = options[which].second
                    onPick(value)
                    render()
                    dialog.dismiss()
                }
                .show()
        }
        row(card, label)
        return label
    }

    private fun input(
        hint: String,
        value: String,
        password: Boolean = false,
        minLines: Int = 1,
    ): EditText = EditText(this).apply {
        this.hint = hint
        setText(value)
        textSize = 14f
        setTextColor(textColor)
        setHintTextColor(secondaryColor)
        setPadding(dp(10), dp(8), dp(10), dp(8))
        backgroundTintList = ColorStateList.valueOf(accentColor)
        if (password) {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        if (minLines > 1) {
            this.minLines = minLines
            maxLines = minLines + 4
            setSingleLine(false)
            gravity = Gravity.TOP or Gravity.START
        }
    }

    private fun button(text: String, onClick: () -> Unit): Button = Button(this).apply {
        this.text = text
        isAllCaps = false
        textSize = 14f
        setTextColor(accentColor)
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        setPadding(dp(12), dp(8), dp(12), dp(8))
        minHeight = dp(42)
        backgroundTintList = null
        background = buttonBackground()
        stateListAnimator = null
        setOnClickListener { onClick() }
    }

    private fun buttonRow(vararg views: Button): LinearLayout {
        val line = LinearLayout(this)
        line.orientation = LinearLayout.HORIZONTAL
        views.forEachIndexed { index, view ->
            val params = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            if (index > 0) params.marginStart = dp(6)
            line.addView(view, params)
        }
        return line
    }

    private fun cardBackground(): GradientDrawable = GradientDrawable().apply {
        cornerRadius = dp(12).toFloat()
        setColor(cardColor)
        setStroke(dp(1), dividerColor)
    }

    private fun buttonBackground(): RippleDrawable {
        val shape = GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            setColor(if (dark) 0xFF26282D.toInt() else 0xFFF1F3F6.toInt())
            setStroke(dp(1), dividerColor)
        }
        return RippleDrawable(
            ColorStateList.valueOf(withAlpha(accentColor, 40)),
            shape,
            null,
        )
    }

    private fun formatSize(bytes: Long): String = when {
        bytes >= 1L shl 30 -> String.format(Locale.forLanguageTag("ru-RU"), "%.1f ГБ", bytes / 1073741824.0)
        bytes >= 1L shl 20 -> String.format(Locale.forLanguageTag("ru-RU"), "%.0f МБ", bytes / 1048576.0)
        else -> "${bytes / 1024} КБ"
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val REQUEST_MIC = 1001
        const val REQUEST_GGUF = 1002
        val GGUF_MAGIC = byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte())
    }
}
