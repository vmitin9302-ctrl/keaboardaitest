package io.keaboard.ai.ime

import android.Manifest
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.View
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import io.keaboard.ai.clipboard.ClipboardStore
import io.keaboard.ai.engine.Dictionaries
import io.keaboard.ai.engine.Lexicon
import io.keaboard.ai.engine.PersonalModel
import io.keaboard.ai.engine.SentenceCase
import io.keaboard.ai.engine.SpellCorrector
import io.keaboard.ai.engine.SwipeMatcher
import io.keaboard.ai.llm.AssistantContext
import io.keaboard.ai.llm.AssistantInsertPolicy
import io.keaboard.ai.llm.AssistantSource
import io.keaboard.ai.llm.ChatMessage
import io.keaboard.ai.llm.ChatRequestBuilder
import io.keaboard.ai.llm.OpenAiCompatibleClient
import io.keaboard.ai.llm.ProviderSettings
import io.keaboard.ai.llm.local.BundledModel
import io.keaboard.ai.llm.local.LocalEngine
import io.keaboard.ai.llm.local.LocalModel
import io.keaboard.ai.llm.local.ModelCatalog
import io.keaboard.ai.llm.local.ModelDownloader
import io.keaboard.ai.settings.SettingsActivity
import io.keaboard.ai.settings.ThemeGalleryActivity
import io.keaboard.ai.ui.AssistantMode
import io.keaboard.ai.ui.KeyboardRootLayout
import io.keaboard.ai.ui.KeyboardView
import io.keaboard.ai.ui.ThemeResolver
import io.keaboard.ai.ui.Themes
import java.io.File

/**
 * IME-сервис: связывает системный InputMethodService с нашим View.
 *
 * Здесь же живёт «мозг» этапа 2: словари, подсказки, автокоррекция и личная модель.
 * Тяжёлое (LLM, сеть) сюда не кладём — для этого на следующих этапах появится
 * отдельный процесс.
 */
class KeyboardImeService : InputMethodService(), KeyboardView.Listener {

    private var keyboardView: KeyboardView? = null
    private var keyboardRoot: KeyboardRootLayout? = null
    private lateinit var clipboardStore: ClipboardStore
    private lateinit var personal: PersonalModel
    private lateinit var providerSettings: ProviderSettings
    private lateinit var localEngine: LocalEngine
    private var llmClient: OpenAiCompatibleClient? = null

    private val lexicons = HashMap<String, Lexicon>()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var russian = true
    private var dictionariesLoading = false
    private var speechRecognizer: SpeechRecognizer? = null
    private var appliedAppearance: String? = null
    private var sensitiveInput = false
    private var clipboardListener: ClipboardManager.OnPrimaryClipChangedListener? = null
    private var assistantContext: AssistantContext? = null
    private var assistantOpen = false
    private var composingWord = ""
    private var composingActive = false
    private var lastOriginal: String? = null
    private var lastCorrected: String? = null
    private var undoUntil = 0L
    private var swipeWord: String? = null
    private var swipeAlternatives: List<String> = emptyList()

    private val settingsPrefs by lazy {
        getSharedPreferences("keaboard_settings", Context.MODE_PRIVATE)
    }

    override fun onCreate() {
        super.onCreate()
        russian = settingsPrefs.getBoolean(PREF_REMEMBER_LANGUAGE, true) &&
            settingsPrefs.getBoolean(PREF_LAST_RUSSIAN, true)
        clipboardStore = ClipboardStore(this)
        personal = PersonalModel(this)
        providerSettings = ProviderSettings(this)
        localEngine = LocalEngine(this)
        prepareBundledModelIfNeeded()
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val listener = ClipboardManager.OnPrimaryClipChangedListener { captureClipboard() }
        clipboardListener = listener
        clipboard.addPrimaryClipChangedListener(listener)
        loadDictionaries()
    }

    // ------------------------------------------------------------------ словари

    /** Встроенную в APK модель готовим заранее, чтобы первый запрос не ждал копирования. */
    private fun prepareBundledModelIfNeeded() {
        if (!providerSettings.localEnabled) return
        if (providerSettings.localModelId == ProviderSettings.CUSTOM_MODEL_ID) return
        val model = ModelCatalog.byId(providerSettings.localModelId)
        BundledModel.prepare(this, model) { }
    }

    private fun loadDictionaries() {
        if (lexicons.containsKey(Dictionaries.RU) && lexicons.containsKey(Dictionaries.EN)) return
        if (dictionariesLoading) return
        dictionariesLoading = true
        Thread {
            val loaded = hashMapOf(
                Dictionaries.RU to Dictionaries.load(this, Dictionaries.RU),
                Dictionaries.EN to Dictionaries.load(this, Dictionaries.EN),
            )
            mainHandler.post {
                lexicons.putAll(loaded)
                dictionariesLoading = false
                updateSuggestions()
            }
        }.apply { isDaemon = true }.start()
    }

    private fun corrector(): SpellCorrector? {
        val language = if (russian) Dictionaries.RU else Dictionaries.EN
        return lexicons[language]?.let { SpellCorrector(it) }
    }

    // ------------------------------------------------------------------ жизненный цикл

    override fun onCreateInputView(): View = createKeyboardView()

    /** Тема применяется через ContextThemeWrapper: View и его дети читают атрибуты стиля. */
    private fun createKeyboardView(): View {
        val theme = ThemeResolver.resolve(
            this,
            settingsPrefs.getString(Themes.PREF_THEME, Themes.AUTO),
        )
        val view = KeyboardView(this, theme, russian)
        view.listener = this
        view.clipboardStore = clipboardStore

        // Фон и живой эффект — отдельный слой под клавиатурой.
        val root = KeyboardRootLayout(this, theme)
        root.setContent(view)

        keyboardView = view
        keyboardRoot = root
        appliedAppearance = ThemeResolver.appearanceSignature(this, theme)
        return root
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        currentInputConnection?.finishComposingText()
        composingWord = ""
        composingActive = false
        if (settingsPrefs.getBoolean(PREF_REMEMBER_LANGUAGE, true)) {
            val savedRussian = settingsPrefs.getBoolean(PREF_LAST_RUSSIAN, true)
            if (savedRussian != russian) {
                russian = savedRussian
                keyboardView?.setLanguage(savedRussian)
            }
        }
        sensitiveInput = isSensitiveInput(info)
        val theme = ThemeResolver.resolve(
            this,
            settingsPrefs.getString(Themes.PREF_THEME, Themes.AUTO),
        )
        if (ThemeResolver.appearanceSignature(this, theme) != appliedAppearance) {
            setInputView(createKeyboardView())
        }
        keyboardRoot?.resumeLive()
        keyboardView?.setInputType(info?.inputType ?: 0)
        keyboardView?.setImeAction(
            (info?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION,
        )
        keyboardView?.rebuild()
        updateSuggestions()
        requestAutoShift()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val theme = ThemeResolver.resolve(
            this,
            settingsPrefs.getString(Themes.PREF_THEME, Themes.AUTO),
        )
        if (ThemeResolver.appearanceSignature(this, theme) != appliedAppearance) {
            setInputView(createKeyboardView())
        }
    }

    /** Пароли и поля с запретом обучения: не учим слова, не подсказываем, не пишем в буфер. */
    private fun isSensitiveInput(info: EditorInfo?): Boolean {
        if (info == null) return false
        val inputClass = info.inputType and EditorInfo.TYPE_MASK_CLASS
        val variation = info.inputType and EditorInfo.TYPE_MASK_VARIATION

        val textPassword = inputClass == EditorInfo.TYPE_CLASS_TEXT && (
            variation == EditorInfo.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == EditorInfo.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == EditorInfo.TYPE_TEXT_VARIATION_WEB_PASSWORD
            )
        val numberPassword = inputClass == EditorInfo.TYPE_CLASS_NUMBER &&
            variation == EditorInfo.TYPE_NUMBER_VARIATION_PASSWORD
        val noLearning = info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
        return textPassword || numberPassword || noLearning
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        currentInputConnection?.let { finishComposing(it) }
        keyboardView?.clearEffects()
        keyboardRoot?.pauseLive()
        super.onFinishInputView(finishingInput)
        stopVoice()
        onAssistantClose()
        personal.flush()
    }

    override fun onWindowHidden() {
        keyboardView?.clearEffects()
        keyboardRoot?.pauseLive()
        super.onWindowHidden()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && keyboardView?.closePanel() == true) {
            onAssistantClose()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        if (composingActive) currentInputConnection?.let { composingIsValid(it) }
        updateSuggestions()
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onFinishInput() {
        super.onFinishInput()
        stopVoice()
        onAssistantClose()
    }

    override fun onDestroy() {
        keyboardRoot?.pauseLive()
        keyboardRoot = null
        stopVoice()
        onAssistantClose()
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboardListener?.let { clipboard.removePrimaryClipChangedListener(it) }
        clipboardListener = null
        personal.flush()
        if (::localEngine.isInitialized) localEngine.unload()
        super.onDestroy()
    }

    // ------------------------------------------------------------ действия клавиш

    override fun onCommit(text: String) {
        val connection = currentInputConnection ?: return
        if (text == " ") {
            commitSpace(connection)
            return
        }
        if (text.length == 1 && isWordChar(text[0])) {
            composeLetter(connection, text)
        } else {
            finishComposing(connection)
            connection.commitText(text, 1)
        }
        updateSuggestions()
        requestAutoShift()
    }

    /**
     * Буква идёт в composing region, а не сразу в текст. Так системные поля
     * корректно показывают подчёркнутое слово, а подсказки не дублируют его.
     */
    private fun composeLetter(connection: InputConnection, letter: String) {
        if (!composingIsValid(connection)) {
            composingWord = ""
            composingActive = false
        }
        composingWord += letter
        composingActive = true
        connection.setComposingText(composingWord, 1)
    }

    private fun composingIsValid(connection: InputConnection): Boolean {
        if (!composingActive) return false
        val before = connection.getTextBeforeCursor(composingWord.length, 0)?.toString()
        if (before == composingWord) return true
        composingWord = ""
        composingActive = false
        return false
    }

    private fun finishComposing(connection: InputConnection) {
        if (!composingActive) return
        connection.finishComposingText()
        composingWord = ""
        composingActive = false
    }

    override fun onDeleteBackward() {
        val connection = currentInputConnection ?: return

        if (composingActive && composingIsValid(connection)) {
            val next = composingWord.dropLast(1)
            if (next.isEmpty()) {
                connection.setComposingText("", 1)
                connection.finishComposingText()
                composingWord = ""
                composingActive = false
            } else {
                composingWord = next
                connection.setComposingText(next, 1)
            }
            updateSuggestions()
            requestAutoShift()
            return
        }
        finishComposing(connection)

        // Откат автокоррекции: сразу после исправления Backspace возвращает как было.
        val original = lastOriginal
        val corrected = lastCorrected
        if (original != null && corrected != null && System.currentTimeMillis() < undoUntil) {
            val expected = "$corrected "
            val before = connection.getTextBeforeCursor(expected.length, 0)?.toString()
            if (before == expected) {
                connection.deleteSurroundingText(expected.length, 0)
                connection.commitText(original, 1)
                lastOriginal = null
                lastCorrected = null
                updateSuggestions()
                return
            }
        }
        lastOriginal = null
        lastCorrected = null

        val selected = connection.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            connection.commitText("", 1)
        } else {
            // Эмодзи занимает два Char: иначе останется битый суррогат.
            val before = connection.getTextBeforeCursor(2, 0)?.toString().orEmpty()
            val count = if (before.length == 2 &&
                Character.isHighSurrogate(before[0]) &&
                Character.isLowSurrogate(before[1])
            ) {
                2
            } else {
                1
            }
            connection.deleteSurroundingText(count, 0)
        }
        updateSuggestions()
        requestAutoShift()
    }

    override fun onEnter() {
        val connection = currentInputConnection ?: return
        finishComposing(connection)
        val current = currentWordBefore(connection)
        if (current.isNotEmpty() && learnEnabled()) personal.recordWord(current)
        if (!sendDefaultEditorAction(true)) {
            connection.commitText("\n", 1)
        }
        updateSuggestions()
    }

    override fun onSuggestionPicked(word: String) {
        val connection = currentInputConnection ?: return
        finishComposing(connection)

        // Подсказка после свайпа заменяет только что вставленное слово целиком.
        val swapped = swipeWord
        if (swapped != null && word in swipeAlternatives) {
            val expected = "$swapped "
            val before = connection.getTextBeforeCursor(expected.length, 0)?.toString()
            if (before == expected) {
                connection.deleteSurroundingText(expected.length, 0)
                connection.commitText("$word ", 1)
                swipeWord = null
                swipeAlternatives = emptyList()
                if (learnEnabled()) personal.recordWord(word)
                return
            }
        }
        swipeWord = null
        swipeAlternatives = emptyList()

        val current = currentWordBefore(connection)
        if (current.isNotEmpty()) {
            connection.deleteSurroundingText(current.length, 0)
        }
        connection.commitText(word, 1)
        if (learnEnabled()) personal.recordWord(word)
        updateSuggestions()
    }

    override fun onLanguageChanged(russian: Boolean) {
        this.russian = russian
        currentInputConnection?.let { finishComposing(it) }
        if (settingsPrefs.getBoolean(PREF_REMEMBER_LANGUAGE, true)) {
            settingsPrefs.edit().putBoolean(PREF_LAST_RUSSIAN, russian).apply()
        }
        loadDictionaries()
        updateSuggestions()
    }

    // ------------------------------------------------------- свайп и курсор

    override fun onSwipeGesture(sequence: String) {
        val language = if (russian) Dictionaries.RU else Dictionaries.EN
        val lexicon = lexicons[language] ?: return
        val matches = SwipeMatcher.topMatches(sequence, lexicon, SWIPE_ALTERNATIVES)
        val word = matches.firstOrNull() ?: return
        val connection = currentInputConnection ?: return
        finishComposing(connection)
        connection.commitText("$word ", 1)
        if (learnEnabled()) personal.recordWord(word)
        swipeWord = word
        swipeAlternatives = matches
        keyboardView?.setSuggestions(matches)
        requestAutoShift()
    }

    override fun onMoveCursor(delta: Int) {
        val connection = currentInputConnection ?: return
        finishComposing(connection)
        val keyCode = if (delta > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
        connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }

    override fun onOpenSettings() {
        val intent = Intent(this, SettingsActivity::class.java)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
    }

    // ------------------------------------------------------------------ помощник

    override fun onOpenAssistant() {
        llmClient?.cancel()
        localEngine.cancel()
        assistantOpen = true
        val context = captureSource()
        assistantContext = context
        keyboardView?.showAssistantPanel(
            context,
            providerSettings.localEnabled,
            providerSettings.customPresetTitle,
            hasClipboard(),
        )
    }

    override fun onAssistantRequest(mode: String) {
        val view = keyboardView ?: return
        val context = assistantContext ?: captureSource().also { assistantContext = it }
        val text = context.text
        if (text.isBlank()) {
            view.assistantFailed("Нет текста: наберите, выделите или возьмите из буфера")
            return
        }

        val instruction = when (mode) {
            AssistantMode.CONTINUE -> providerSettings.promptContinue

            AssistantMode.TRANSLATE -> providerSettings.promptTranslate

            AssistantMode.PROMPT -> ""

            AssistantMode.CUSTOM -> providerSettings.customPresetInstruction

            else -> providerSettings.promptRewrite
        }

        llmClient?.cancel()
        localEngine.cancel()
        view.assistantClear()
        assistantContext = context
        val userPrompt = if (instruction.isBlank()) text else "$instruction\n\n$text"

        if (providerSettings.localEnabled) {
            generateLocally(view, userPrompt, text)
            return
        }

        if (!providerSettings.isConfigured()) {
            view.assistantFailed("Ключ API не задан — откройте Настройки")
            return
        }

        val messages = ArrayList<ChatMessage>()
        if (providerSettings.systemPrompt.isNotBlank()) {
            messages.add(ChatMessage("system", providerSettings.systemPrompt))
        }
        messages.add(ChatMessage("user", userPrompt))
        val body = ChatRequestBuilder(
            providerSettings.model,
            providerSettings.temperature.toDouble(),
            providerSettings.maxTokens,
        ).build(messages)
        val client = OpenAiCompatibleClient(providerSettings.baseUrl, providerSettings.apiKey)
        llmClient = client
        client.stream(
            requestBody = body,
            onDelta = { delta -> view.assistantAppend(delta) },
            onDone = { view.assistantDone() },
            onError = { message -> view.assistantFailed(message) },
        )
    }

    /** Офлайн-ветка: та же логика, но модель работает на устройстве. */
    private fun generateLocally(view: KeyboardView, userPrompt: String, text: String) {
        if (providerSettings.localModelId == ProviderSettings.CUSTOM_MODEL_ID) {
            val file = providerSettings.customModelPath?.let { File(it) }
            if (file == null || !file.isFile) {
                view.assistantFailed("Свой GGUF не выбран — Настройки → Локальная модель")
                return
            }
            if (!localEngine.isAvailable()) {
                view.assistantFailed("Нативное ядро недоступно на этом устройстве")
                return
            }
            // Свой файл уже лежит во внутренней папке: проверки каталога и assets не нужны.
            localEngine.generate(
                model = LocalModel(
                    id = ProviderSettings.CUSTOM_MODEL_ID,
                    title = file.nameWithoutExtension,
                    fileName = file.name,
                    url = "",
                    sizeBytes = file.length(),
                    description = "Свой GGUF",
                ),
                prompt = ModelCatalog.buildChatPrompt(userPrompt, providerSettings.systemPrompt),
                maxTokens = providerSettings.maxTokens,
                temperature = providerSettings.temperature,
                onToken = { token -> view.assistantAppend(token) },
                onDone = { view.assistantDone() },
                onError = { message -> view.assistantFailed(message) },
            )
            return
        }

        val model = ModelCatalog.byId(providerSettings.localModelId)
        val ready = ModelDownloader(this).isDownloaded(model) || BundledModel.isReady(this, model)

        if (!ready) {
            if (!BundledModel.isBundled(this, model)) {
                view.assistantFailed("Модель не скачана — Настройки → Локальная модель")
                return
            }
            view.assistantFailed("Готовим встроенную модель…")
            BundledModel.prepare(this, model) { ok ->
                if (ok) {
                    generateLocally(view, userPrompt, text)
                } else {
                    view.assistantFailed("Не удалось подготовить встроенную модель")
                }
            }
            return
        }

        if (!localEngine.isAvailable()) {
            view.assistantFailed("Нативное ядро недоступно на этом устройстве")
            return
        }
        localEngine.generate(
            model = model,
            prompt = ModelCatalog.buildChatPrompt(userPrompt, providerSettings.systemPrompt),
            maxTokens = providerSettings.maxTokens,
            temperature = providerSettings.temperature,
            onToken = { token -> view.assistantAppend(token) },
            onDone = { view.assistantDone() },
            onError = { message -> view.assistantFailed(message) },
        )
    }

    override fun onAssistantInsert(replace: Boolean) {
        val view = keyboardView ?: return
        val result = view.assistantText().trim()
        if (result.isEmpty()) return
        val connection = currentInputConnection
        val context = assistantContext ?: captureSource()

        if (connection != null) {
            finishComposing(connection)
            if (replace && AssistantInsertPolicy.canReplace(context)) {
                if (context.fromSelection) {
                    // Если выделение ещё живо, commitText сам заменит его.
                    connection.commitText(result, 1)
                } else {
                    val raw = context.rawBeforeCursor
                    val before = connection.getTextBeforeCursor(raw.length, 0)?.toString()
                    if (before == raw) {
                        connection.deleteSurroundingText(raw.length, 0)
                        connection.commitText(AssistantInsertPolicy.withIndent(raw, result), 1)
                    } else {
                        view.assistantFailed("Текст поля изменился — замена отменена")
                        return
                    }
                }
            } else {
                // «Добавить»/«Продолжить»: выделение снимаем в его конец,
                // иначе commitText затрёт выделенный фрагмент.
                val selected = connection.getSelectedText(0)
                if (!selected.isNullOrEmpty()) {
                    connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
                    connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT))
                }
                connection.commitText(result, 1)
            }
        }

        assistantContext = null
        onAssistantClose()
        keyboardView?.rebuild()
        updateSuggestions()
    }

    override fun onAssistantUseClipboard() {
        val clip = clipboardStore.entries().firstOrNull { it.text.isNotBlank() } ?: return
        val context = AssistantContext(
            text = clip.text.take(providerSettings.contextChars),
            rawBeforeCursor = "",
            fromSelection = false,
            fromClipboard = true,
        )
        assistantContext = context
        keyboardView?.showAssistantPanel(
            context,
            providerSettings.localEnabled,
            providerSettings.customPresetTitle,
            hasClipboard(),
        )
    }

    override fun onAssistantStop() {
        llmClient?.cancel()
        llmClient = null
        if (::localEngine.isInitialized) localEngine.cancel()
        keyboardView?.assistantFailed("Остановлено")
    }

    override fun onAssistantModeToggle() {
        providerSettings.localEnabled = !providerSettings.localEnabled
        val context = assistantContext ?: captureSource().also { assistantContext = it }
        keyboardView?.showAssistantPanel(
            context,
            providerSettings.localEnabled,
            providerSettings.customPresetTitle,
            hasClipboard(),
        )
    }

    override fun onAssistantRole(title: String, instruction: String) {
        providerSettings.customPresetTitle = title
        providerSettings.customPresetInstruction = instruction
        val context = assistantContext ?: captureSource().also { assistantContext = it }
        keyboardView?.showAssistantPanel(
            context,
            providerSettings.localEnabled,
            title,
            hasClipboard(),
        )
        if (context.text.isBlank()) {
            keyboardView?.assistantFailed("Роль «$title» выбрана — наберите текст")
            return
        }
        onAssistantRequest(AssistantMode.CUSTOM)
    }

    override fun onAssistantClose() {
        llmClient?.cancel()
        llmClient = null
        if (::localEngine.isInitialized) localEngine.cancel()
        assistantOpen = false
        assistantContext = null
    }

    override fun onStopVoiceInput() {
        stopVoice()
    }

    override fun onEditorCommand(command: String, shift: Boolean) {
        val connection = currentInputConnection ?: return
        finishComposing(connection)
        when (command) {
            "select_all" -> connection.performContextMenuAction(android.R.id.selectAll)
            "copy" -> connection.performContextMenuAction(android.R.id.copy)
            "cut" -> connection.performContextMenuAction(android.R.id.cut)
            "paste" -> connection.performContextMenuAction(android.R.id.paste)
            "home" -> sendEditorKey(connection, KeyEvent.KEYCODE_MOVE_HOME, shift)
            "left" -> sendEditorKey(connection, KeyEvent.KEYCODE_DPAD_LEFT, shift)
            "up" -> sendEditorKey(connection, KeyEvent.KEYCODE_DPAD_UP, shift)
            "down" -> sendEditorKey(connection, KeyEvent.KEYCODE_DPAD_DOWN, shift)
            "right" -> sendEditorKey(connection, KeyEvent.KEYCODE_DPAD_RIGHT, shift)
            "end" -> sendEditorKey(connection, KeyEvent.KEYCODE_MOVE_END, shift)
            "delete_word" -> {
                val before = connection.getTextBeforeCursor(64, 0)?.toString().orEmpty()
                val count = before.takeLastWhile { !it.isWhitespace() }.length
                if (count > 0) connection.deleteSurroundingText(count, 0)
            }
        }
        updateSuggestions()
    }

    private fun sendEditorKey(connection: InputConnection, keyCode: Int, shift: Boolean) {
        val meta = if (shift) KeyEvent.META_SHIFT_ON else 0
        connection.sendKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, keyCode, 0, meta))
        connection.sendKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, keyCode, 0, meta))
    }

    override fun onHideKeyboard() {
        requestHideSelf(0)
    }

    override fun onOpenThemeGallery() {
        val intent = Intent(this, ThemeGalleryActivity::class.java)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
    }

    /** Источник: выделение → сырой текст до курсора → первый непустой буфер. */
    private fun captureSource(): AssistantContext {
        val connection = currentInputConnection
        val limit = providerSettings.contextChars
        val selected = connection?.getSelectedText(0)?.toString()
        val before = connection?.getTextBeforeCursor(limit, 0)?.toString()
        val clip = clipboardStore.entries().firstOrNull { it.text.isNotBlank() }?.text
        return AssistantSource.capture(selected, before, clip, limit)
    }

    private fun hasClipboard(): Boolean =
        clipboardStore.entries().any { it.text.isNotBlank() }

    // -------------------------------------------------------------- подсказки

    private fun updateSuggestions() {
        val view = keyboardView ?: return
        if (!settingsPrefs.getBoolean(PREF_SUGGESTIONS, true) || sensitiveInput) {
            view.setSuggestions(emptyList())
            return
        }
        val connection = currentInputConnection
        if (connection == null) {
            view.setSuggestions(emptyList())
            return
        }
        val before = connection.getTextBeforeCursor(64, 0)?.toString().orEmpty()
        val current = before.takeLastWhile { isWordChar(it) }
        val engine = corrector()

        val result = when {
            current.isNotEmpty() ->
                engine?.suggestions(current, SUGGESTION_LIMIT, personal)
                    ?: personal.withPrefix(current, SUGGESTION_LIMIT)

            else -> {
                val previous = before
                    .dropLastWhile { isWordChar(it) }
                    .trimEnd()
                    .takeLastWhile { isWordChar(it) }
                if (previous.isEmpty()) emptyList() else personal.nextWords(previous, SUGGESTION_LIMIT)
            }
        }
        view.setSuggestions(result)
    }

    private fun commitSpace(connection: InputConnection) {
        finishComposing(connection)
        val before = connection.getTextBeforeCursor(64, 0)?.toString().orEmpty()

        // Двойной пробел после буквы или цифры превращается в «. ».
        val sentence = if (settingsPrefs.getBoolean(PREF_DOUBLE_SPACE, true)) {
            SentenceCase.doubleSpaceReplacement(before)
        } else {
            null
        }
        if (sentence != null && !sensitiveInput) {
            connection.deleteSurroundingText(1, 0)
            connection.commitText(sentence, 1)
            updateSuggestions()
            requestAutoShift()
            return
        }

        val current = before.takeLastWhile { isWordChar(it) }
        val previous = before.dropLastWhile { isWordChar(it) }.trimEnd().takeLastWhile { isWordChar(it) }

        if (current.isNotEmpty() && learnEnabled()) {
            val fixed = if (autocorrectEnabled()) corrector()?.correct(current, personal) else null
            if (fixed != null && !fixed.equals(current, ignoreCase = true)) {
                connection.deleteSurroundingText(current.length, 0)
                connection.commitText(fixed, 1)
                personal.recordWord(fixed)
                personal.recordPair(previous, fixed)
                keyboardView?.showHint("Исправлено: $fixed")
                lastOriginal = current
                lastCorrected = fixed
                undoUntil = System.currentTimeMillis() + UNDO_WINDOW_MS
            } else {
                personal.recordWord(current)
                personal.recordPair(previous, current)
            }
        }

        connection.commitText(" ", 1)
        updateSuggestions()
        requestAutoShift()
    }

    private fun autocorrectEnabled(): Boolean = settingsPrefs.getBoolean(PREF_AUTOCORRECT, true)

    private fun learnEnabled(): Boolean = !sensitiveInput && settingsPrefs.getBoolean(PREF_LEARN_INPUT, true)

    private fun autocapEnabled(): Boolean = settingsPrefs.getBoolean(PREF_AUTOCAP, true)

    /** Держим Shift включённым в начале предложения, если поле это просит. */
    private fun requestAutoShift() {
        val view = keyboardView ?: return
        val info = currentInputEditorInfo
        if (sensitiveInput || !autocapEnabled() || info == null) {
            view.setAutoShift(false)
            return
        }
        val flags = info.inputType and EditorInfo.TYPE_MASK_CLASS
        if (flags != EditorInfo.TYPE_CLASS_TEXT) {
            view.setAutoShift(false)
            return
        }
        val capSentences = info.inputType and EditorInfo.TYPE_TEXT_FLAG_CAP_SENTENCES != 0
        val capWords = info.inputType and EditorInfo.TYPE_TEXT_FLAG_CAP_WORDS != 0
        if (!capSentences && !capWords) {
            view.setAutoShift(false)
            return
        }
        val before = currentInputConnection?.getTextBeforeCursor(64, 0)?.toString().orEmpty()
        view.setAutoShift(SentenceCase.shouldCapitalize(before))
    }

    private fun currentWordBefore(connection: InputConnection): String =
        connection.getTextBeforeCursor(64, 0)?.toString().orEmpty().takeLastWhile { isWordChar(it) }

    private fun isWordChar(char: Char): Boolean =
        char.isLetter() || char == '\'' || char == '’' || char == '-'

    // -------------------------------------------------------------- буфер обмена

    private fun captureClipboard() {
        if (sensitiveInput) return
        if (!settingsPrefs.getBoolean(PREF_CLIPBOARD_ENABLED, true)) return
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = clipboard.primaryClip ?: return
        if (clip.itemCount == 0) return
        if (isSensitiveClip(clip)) return
        val text = clip.getItemAt(0).coerceToText(this)?.toString() ?: return
        if (text.isBlank()) return
        clipboardStore.add(text)
        keyboardView?.showHint("Скопировано в историю")
    }

    /** Менеджеры паролей помечают 2FA-коды и пароли флагом SENSITIVE. */
    private fun isSensitiveClip(clip: ClipData): Boolean {
        val extras = clip.description.extras ?: return false
        val key = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ClipDescription.EXTRA_IS_SENSITIVE
        } else {
            LEGACY_SENSITIVE_KEY
        }
        return extras.getBoolean(key, false)
    }

    // ------------------------------------------------------------------ голос

    override fun onStartVoiceInput() {
        startVoice()
    }

    private fun startVoice() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            keyboardView?.showHint("Нет доступа к микрофону — откройте Настройки")
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            keyboardView?.showHint("Распознавание речи недоступно")
            return
        }

        stopVoice()
        val recognizer = SpeechRecognizer.createSpeechRecognizer(this)
        speechRecognizer = recognizer
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onPartialResults(partialResults: Bundle?) = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit

            override fun onError(error: Int) {
                keyboardView?.showHint("Не распознано (код $error)")
            }

            override fun onResults(results: Bundle?) {
                val text = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                if (!text.isNullOrBlank()) {
                    onCommit(text)
                    keyboardView?.showHint(text)
                }
            }
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (russian) "ru-RU" else "en-US")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        recognizer.startListening(intent)
        keyboardView?.showHint("Говорите…")
    }

    private fun stopVoice() {
        speechRecognizer?.destroy()
        speechRecognizer = null
    }

    private companion object {
        const val SUGGESTION_LIMIT = 3
        const val MAX_SOURCE_CHARS = 1500
        const val SWIPE_ALTERNATIVES = 3
        const val UNDO_WINDOW_MS = 4000L
        const val PREF_AUTOCORRECT = "autocorrect"
        const val PREF_LEARN_INPUT = "learn_input"
        const val PREF_SUGGESTIONS = "suggestions_enabled"
        const val PREF_AUTOCAP = "autocap"
        const val PREF_DOUBLE_SPACE = "double_space_period"
        const val PREF_CLIPBOARD_ENABLED = "clipboard_enabled"
        const val PREF_LAST_RUSSIAN = "last_russian"
        const val PREF_REMEMBER_LANGUAGE = "remember_language"
        const val LEGACY_SENSITIVE_KEY = "android.content.extra.IS_SENSITIVE"
    }
}
