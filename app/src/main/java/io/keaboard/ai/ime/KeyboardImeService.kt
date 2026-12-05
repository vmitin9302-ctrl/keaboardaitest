package io.keaboard.ai.ime

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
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
import io.keaboard.ai.engine.SpellCorrector
import io.keaboard.ai.engine.SwipeMatcher
import io.keaboard.ai.llm.ChatMessage
import io.keaboard.ai.llm.ChatRequestBuilder
import io.keaboard.ai.llm.OpenAiCompatibleClient
import io.keaboard.ai.llm.ProviderSettings
import io.keaboard.ai.llm.local.BundledModel
import io.keaboard.ai.llm.local.LocalEngine
import io.keaboard.ai.llm.local.ModelCatalog
import io.keaboard.ai.llm.local.ModelDownloader
import io.keaboard.ai.settings.SettingsActivity
import io.keaboard.ai.ui.AssistantMode
import io.keaboard.ai.ui.KeyboardView
import io.keaboard.ai.ui.ThemeResolver
import io.keaboard.ai.ui.Themes

/**
 * IME-сервис: связывает системный InputMethodService с нашим View.
 *
 * Здесь же живёт «мозг» этапа 2: словари, подсказки, автокоррекция и личная модель.
 * Тяжёлое (LLM, сеть) сюда не кладём — для этого на следующих этапах появится
 * отдельный процесс.
 */
class KeyboardImeService : InputMethodService(), KeyboardView.Listener {

    private var keyboardView: KeyboardView? = null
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
    private var appliedThemeId: String? = null
    private var sensitiveInput = false
    private var clipboardListener: ClipboardManager.OnPrimaryClipChangedListener? = null
    private var assistantSource: String? = null
    private var assistantReplace = false
    private var assistantOpen = false

    private val settingsPrefs by lazy {
        getSharedPreferences("keaboard_settings", Context.MODE_PRIVATE)
    }

    override fun onCreate() {
        super.onCreate()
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
    private fun createKeyboardView(): KeyboardView {
        val theme = ThemeResolver.resolve(
            this,
            settingsPrefs.getString(Themes.PREF_THEME, Themes.AUTO),
        )
        val view = KeyboardView(this, theme, russian)
        view.listener = this
        view.clipboardStore = clipboardStore
        keyboardView = view
        appliedThemeId = theme.id
        return view
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        sensitiveInput = isSensitiveInput(info)
        val theme = ThemeResolver.resolve(
            this,
            settingsPrefs.getString(Themes.PREF_THEME, Themes.AUTO),
        )
        if (theme.id != appliedThemeId) {
            setInputView(createKeyboardView())
        }
        keyboardView?.rebuild()
        updateSuggestions()
    }

    /** Пароли и поля с запретом обучения: не учим слова, не подсказываем, не пишем в буфер. */
    private fun isSensitiveInput(info: EditorInfo?): Boolean {
        if (info == null) return false
        val isText = info.inputType and EditorInfo.TYPE_MASK_CLASS == EditorInfo.TYPE_CLASS_TEXT
        val variation = info.inputType and EditorInfo.TYPE_MASK_VARIATION
        val password = isText && (
            variation == EditorInfo.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == EditorInfo.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == EditorInfo.TYPE_TEXT_VARIATION_WEB_PASSWORD
            )
        val noLearning = info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
        return password || noLearning
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        stopVoice()
        onAssistantClose()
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
        updateSuggestions()
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onFinishInput() {
        super.onFinishInput()
        stopVoice()
        onAssistantClose()
    }

    override fun onDestroy() {
        stopVoice()
        onAssistantClose()
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboardListener?.let { clipboard.removePrimaryClipChangedListener(it) }
        clipboardListener = null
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
        connection.commitText(text, 1)
        updateSuggestions()
    }

    override fun onDeleteBackward() {
        val connection = currentInputConnection ?: return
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
    }

    override fun onEnter() {
        val connection = currentInputConnection ?: return
        val current = currentWordBefore(connection)
        if (current.isNotEmpty()) personal.recordWord(current)
        if (!sendDefaultEditorAction(true)) {
            connection.commitText("\n", 1)
        }
        updateSuggestions()
    }

    override fun onSuggestionPicked(word: String) {
        val connection = currentInputConnection ?: return
        val current = currentWordBefore(connection)
        if (current.isNotEmpty()) {
            connection.deleteSurroundingText(current.length, 0)
        }
        connection.commitText(word, 1)
        if (!sensitiveInput) personal.recordWord(word)
        updateSuggestions()
    }

    override fun onLanguageChanged(russian: Boolean) {
        this.russian = russian
        loadDictionaries()
        updateSuggestions()
    }

    // ------------------------------------------------------- свайп и курсор

    override fun onSwipeGesture(sequence: String) {
        val language = if (russian) Dictionaries.RU else Dictionaries.EN
        val lexicon = lexicons[language] ?: return
        val word = SwipeMatcher.bestMatch(sequence, lexicon) ?: return
        currentInputConnection?.commitText("$word ", 1)
        personal.recordWord(word)
        updateSuggestions()
    }

    override fun onMoveCursor(delta: Int) {
        val connection = currentInputConnection ?: return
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
        assistantSource = null
        keyboardView?.showAssistantPanel(sourceText().take(160))
    }

    override fun onAssistantRequest(mode: String) {
        val view = keyboardView ?: return
        val text = sourceText()
        if (text.isBlank()) {
            view.assistantFailed("Нет текста: наберите или выделите его")
            return
        }

        val instruction = when (mode) {
            AssistantMode.CONTINUE ->
                "Продолжи текст одной короткой фразой на том же языке. Верни только продолжение, без пояснений."

            AssistantMode.TRANSLATE ->
                "Переведи текст: если он на русском — на английский, иначе на русский. " +
                    "Верни только перевод, без пояснений."

            else ->
                "Перепиши текст короче и естественнее, сохрани язык и смысл. " +
                    "Верни только переписанный текст, без пояснений."
        }

        llmClient?.cancel()
        localEngine.cancel()
        view.assistantClear()
        assistantSource = text
        assistantReplace = mode != AssistantMode.CONTINUE

        if (providerSettings.localEnabled) {
            generateLocally(view, instruction, text)
            return
        }

        if (!providerSettings.isConfigured()) {
            view.assistantFailed("Ключ API не задан — откройте Настройки")
            return
        }

        val body = ChatRequestBuilder(providerSettings.model)
            .build(listOf(ChatMessage("user", "$instruction\n\n$text")))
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
    private fun generateLocally(view: KeyboardView, instruction: String, text: String) {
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
                    generateLocally(view, instruction, text)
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
            prompt = ModelCatalog.buildChatPrompt("$instruction\n\n$text"),
            maxTokens = LOCAL_MAX_TOKENS,
            onToken = { token -> view.assistantAppend(token) },
            onDone = { view.assistantDone() },
            onError = { message -> view.assistantFailed(message) },
        )
    }

    override fun onAssistantInsert() {
        val text = keyboardView?.assistantText()?.trim().orEmpty()
        if (text.isEmpty()) return
        val connection = currentInputConnection
        if (connection != null) {
            val source = assistantSource
            if (assistantReplace && !source.isNullOrEmpty()) {
                // «Переписать»/«Перевести» заменяют исходный фрагмент, а не дописывают после него.
                val before = connection.getTextBeforeCursor(source.length, 0)?.toString()
                if (before == source) {
                    connection.deleteSurroundingText(source.length, 0)
                }
            }
            connection.commitText(text, 1)
        }
        assistantSource = null
        onAssistantClose()
        keyboardView?.rebuild()
        updateSuggestions()
    }

    override fun onAssistantClose() {
        llmClient?.cancel()
        llmClient = null
        if (::localEngine.isInitialized) localEngine.cancel()
        assistantOpen = false
    }

    override fun onStopVoiceInput() {
        stopVoice()
    }

    /** Выделенный текст или всё до курсора, но не больше лимита: длинный промпт = OOM. */
    private fun sourceText(): String {
        val connection = currentInputConnection ?: return ""
        val selected = connection.getSelectedText(0)?.toString()
        if (!selected.isNullOrBlank()) return selected.trim().take(MAX_SOURCE_CHARS)
        return connection.getTextBeforeCursor(MAX_SOURCE_CHARS, 0)?.toString().orEmpty().trim()
    }

    // -------------------------------------------------------------- подсказки

    private fun updateSuggestions() {
        val view = keyboardView ?: return
        if (sensitiveInput) {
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
        val before = connection.getTextBeforeCursor(64, 0)?.toString().orEmpty()
        val current = before.takeLastWhile { isWordChar(it) }
        val previous = before.dropLastWhile { isWordChar(it) }.trimEnd().takeLastWhile { isWordChar(it) }

        if (current.isNotEmpty() && !sensitiveInput) {
            val fixed = corrector()?.correct(current, personal)
            if (fixed != null && !fixed.equals(current, ignoreCase = true)) {
                connection.deleteSurroundingText(current.length, 0)
                connection.commitText(fixed, 1)
                personal.recordWord(fixed)
                personal.recordPair(previous, fixed)
                keyboardView?.showHint("Исправлено: $fixed")
            } else {
                personal.recordWord(current)
                personal.recordPair(previous, current)
            }
        }

        connection.commitText(" ", 1)
        updateSuggestions()
    }

    private fun currentWordBefore(connection: InputConnection): String =
        connection.getTextBeforeCursor(64, 0)?.toString().orEmpty().takeLastWhile { isWordChar(it) }

    private fun isWordChar(char: Char): Boolean =
        char.isLetter() || char == '\'' || char == '’' || char == '-'

    // -------------------------------------------------------------- буфер обмена

    private fun captureClipboard() {
        if (sensitiveInput) return
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = clipboard.primaryClip ?: return
        if (clip.itemCount == 0) return
        val text = clip.getItemAt(0).coerceToText(this)?.toString() ?: return
        if (text.isBlank()) return
        clipboardStore.add(text)
        keyboardView?.showHint("Скопировано в историю")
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
        const val LOCAL_MAX_TOKENS = 160
        const val MAX_SOURCE_CHARS = 1500
    }
}
