package io.keaboard.ai.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.keaboard.ai.clipboard.ClipboardStore
import kotlin.math.abs

/** Действия панели помощника. */
object AssistantMode {
    const val REWRITE = "rewrite"
    const val CONTINUE = "continue"
    const val TRANSLATE = "translate"
    const val INSERT = "insert"
}

/**
 * Вся клавиатура строится программно.
 *
 * Внутри: раскладки RU/EN/символы, цифровой ряд, строка подсказок, панель буфера,
 * панель эмодзи и каомодзи, панель помощника, темы, свайп-ввод по буквам,
 * перетаскивание курсора по пробелу и голосовой ввод по долгому нажатию.
 */
class KeyboardView(context: Context) : LinearLayout(context) {

    interface Listener {
        fun onCommit(text: String)
        fun onDeleteBackward()
        fun onEnter()
        fun onStartVoiceInput()
        fun onOpenSettings()
        fun onSuggestionPicked(word: String)
        fun onLanguageChanged(russian: Boolean)
        fun onOpenAssistant()
        fun onAssistantRequest(mode: String)
        fun onAssistantInsert()
        fun onAssistantClose()
        fun onMoveCursor(delta: Int)
        fun onSwipeGesture(sequence: String)
    }

    var listener: Listener? = null
    var clipboardStore: ClipboardStore? = null

    private val prefs: SharedPreferences =
        context.getSharedPreferences("keaboard_settings", Context.MODE_PRIVATE)
    private val body = LinearLayout(context)
    private val suggestionRow = LinearLayout(context)
    private val handler = Handler(Looper.getMainLooper())

    private var theme: KeyTheme = Themes.light
    private var topBar: View? = null

    private var suggestions: List<String> = emptyList()
    private var hintText: String? = null

    private var shifted = false
    private var capsLock = false
    private var symbolsPage = false
    private var russian = true

    private var longPressRunnable: Runnable? = null
    private var spaceConsumedByVoice = false

    private val assistantOutput = StringBuilder()
    private var assistantOutputView: TextView? = null
    private var assistantStatusView: TextView? = null

    private val keyViews = ArrayList<Pair<View, String>>()
    private var swipeStartX = 0f
    private var swipeStartY = 0f
    private var swipeActive = false
    private var swipeDownOnSpace = false
    private val swipeSequence = StringBuilder()

    init {
        orientation = VERTICAL
        theme = resolveTheme()
        setBackgroundColor(theme.background)
        installTopBar()
        body.orientation = VERTICAL
        addView(body, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        rebuild()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val updated = resolveTheme()
        if (updated != theme) {
            theme = updated
            setBackgroundColor(theme.background)
            installTopBar()
        }
        rebuild()
    }

    private fun resolveTheme(): KeyTheme =
        ThemeResolver.resolve(context, prefs.getString(Themes.PREF_THEME, Themes.AUTO))

    private fun installTopBar() {
        topBar?.let { removeView(it) }
        val bar = buildTopBar()
        topBar = bar
        addView(bar, 0, LayoutParams(LayoutParams.MATCH_PARENT, dp(44)))
    }

    // ---------------------------------------------------------------- верхняя панель

    private fun buildTopBar(): View {
        val bar = LinearLayout(context)
        bar.orientation = HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(dp(4), 0, dp(4), 0)

        bar.addView(topChip("📋") { showClipboardPanel() }, chipParams())
        bar.addView(topChip("😊") { showEmojiPanel() }, chipParams())
        bar.addView(topChip("✨") { listener?.onOpenAssistant() }, chipParams())

        suggestionRow.orientation = HORIZONTAL
        suggestionRow.gravity = Gravity.CENTER_VERTICAL
        bar.addView(suggestionRow, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        renderSuggestions()

        bar.addView(topChip("🎤") { listener?.onStartVoiceInput() }, chipParams())
        bar.addView(topChip("⚙") { listener?.onOpenSettings() }, chipParams())
        return bar
    }

    private fun chipParams(): LayoutParams = LayoutParams(dp(36), dp(30))

    private fun topChip(label: String, onClick: () -> Unit): TextView {
        val view = TextView(context)
        view.text = label
        view.gravity = Gravity.CENTER
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        view.setTextColor(theme.text)
        view.isClickable = true
        view.isFocusable = false
        view.setOnClickListener { onClick() }
        return view
    }

    fun showHint(text: String?) {
        hintText = text
        renderSuggestions()
        handler.removeCallbacksAndMessages(HINT_TOKEN)
        if (!text.isNullOrEmpty()) {
            handler.postAtTime(
                {
                    hintText = null
                    renderSuggestions()
                },
                HINT_TOKEN,
                android.os.SystemClock.uptimeMillis() + 2500,
            )
        }
    }

    fun setSuggestions(words: List<String>) {
        suggestions = words
        renderSuggestions()
    }

    private fun renderSuggestions() {
        suggestionRow.removeAllViews()
        val transient = hintText
        if (transient != null || suggestions.isEmpty()) {
            val hint = TextView(context)
            hint.text = transient ?: DEFAULT_HINT
            hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            hint.setTextColor(theme.text)
            hint.alpha = 0.75f
            hint.isSingleLine = true
            hint.ellipsize = TextUtils.TruncateAt.END
            hint.setPadding(dp(8), 0, dp(8), 0)
            hint.gravity = Gravity.CENTER_VERTICAL
            suggestionRow.addView(
                hint,
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
            )
            return
        }

        suggestions.take(3).forEach { word ->
            val chip = TextView(context)
            chip.text = word
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            chip.setTextColor(theme.accent)
            chip.gravity = Gravity.CENTER
            chip.isSingleLine = true
            chip.ellipsize = TextUtils.TruncateAt.END
            chip.isClickable = true
            chip.setOnClickListener { listener?.onSuggestionPicked(word) }
            suggestionRow.addView(chip, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        }
    }

    // --------------------------------------------------------------------- клавиши

    fun rebuild() {
        body.removeAllViews()
        keyViews.clear()

        if (prefs.getBoolean(PREF_NUMBER_ROW, false) && !symbolsPage) {
            addRow(body, KeyboardLayouts.NUMBERS.map { KeySpec(it, special = true) })
        }

        val rows: List<List<String>> = when {
            symbolsPage -> KeyboardLayouts.SYM
            russian -> KeyboardLayouts.RU
            else -> KeyboardLayouts.EN
        }
        val upper = shifted || capsLock
        rows.forEach { row ->
            addRow(body, row.map { KeySpec(if (upper) it.uppercase() else it) })
        }
        addRow(
            body,
            bottomRow(),
            weights = listOf(1f, 1f, 1.1f, 1f, 3.4f, 1f, 1.1f, 1.2f),
        )
    }

    private fun bottomRow(): List<KeySpec> = listOf(
        KeySpec(SHIFT, special = true, active = shifted || capsLock),
        KeySpec(GLOBE, special = true),
        KeySpec(SYM, special = true),
        KeySpec(",", special = false),
        KeySpec(SPACE, special = true),
        KeySpec(".", special = false),
        KeySpec(BACKSPACE, special = true),
        KeySpec(ENTER, special = true, accent = true),
    )

    private data class KeySpec(
        val label: String,
        val special: Boolean = false,
        val active: Boolean = false,
        val accent: Boolean = false,
    )

    private fun addRow(container: LinearLayout, keys: List<KeySpec>, weights: List<Float>? = null) {
        val row = LinearLayout(context)
        row.orientation = HORIZONTAL
        val rowParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(KEY_HEIGHT_DP))
        rowParams.topMargin = dp(4)
        container.addView(row, rowParams)

        keys.forEachIndexed { index, spec ->
            val key = makeKey(spec)
            val weight = weights?.getOrNull(index) ?: 1f
            val params = LayoutParams(0, LayoutParams.MATCH_PARENT, weight)
            params.setMargins(dp(2), 0, dp(2), 0)
            key.layoutParams = params
            row.addView(key)
            keyViews.add(key to spec.label)

            if (spec.label == SPACE) {
                attachSpaceGesture(key)
            } else {
                key.setOnClickListener { onKey(spec.label) }
            }
        }
    }

    private fun makeKey(spec: KeySpec): TextView {
        val key = TextView(context)
        key.text = displayLabel(spec.label)
        key.gravity = Gravity.CENTER
        key.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (spec.label.length > 2) 12f else 18f)
        key.isClickable = true
        key.isFocusable = false
        key.isSoundEffectsEnabled = false

        val accent = spec.accent || spec.active
        key.setTextColor(if (accent) theme.onAccent else theme.text)

        val background = GradientDrawable()
        background.cornerRadius = dp(9).toFloat()
        background.setColor(
            when {
                accent -> theme.accent
                spec.special -> theme.keySpecial
                else -> theme.key
            },
        )
        key.background = background
        return key
    }

    private fun displayLabel(label: String): String = when (label) {
        SPACE -> "пробел"
        GLOBE -> if (russian) "EN" else "RU"
        SHIFT -> if (capsLock) "⇪" else "⇧"
        SYM -> if (symbolsPage) "АБВ" else "?123"
        BACKSPACE -> "⌫"
        ENTER -> "⏎"
        else -> label
    }

    private fun onKey(label: String) {
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        when (label) {
            SHIFT -> {
                when {
                    !shifted && !capsLock -> shifted = true
                    shifted -> {
                        shifted = false
                        capsLock = true
                    }
                    else -> capsLock = false
                }
                rebuild()
            }

            GLOBE -> {
                russian = !russian
                symbolsPage = false
                shifted = false
                capsLock = false
                rebuild()
                listener?.onLanguageChanged(russian)
            }

            SYM -> {
                symbolsPage = !symbolsPage
                shifted = false
                capsLock = false
                rebuild()
            }

            SPACE -> listener?.onCommit(" ")
            BACKSPACE -> listener?.onDeleteBackward()
            ENTER -> listener?.onEnter()

            else -> {
                listener?.onCommit(label)
                if (shifted && !capsLock) {
                    shifted = false
                    rebuild()
                }
            }
        }
    }

    /**
     * Пробел: удержание — голос, ведение пальцем в сторону — перемещение курсора,
     * обычное нажатие — пробел.
     *
     * Accessibility: жест намеренно не вызывает performClick, потому что пробел
     * имеет три разных исхода; клик-обработчик здесь не нужен.
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun attachSpaceGesture(key: View) {
        var downX = 0f
        var moved = false
        var lastSteps = 0

        key.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    view.isPressed = true
                    spaceConsumedByVoice = false
                    moved = false
                    lastSteps = 0
                    downX = event.rawX
                    longPressRunnable = Runnable {
                        spaceConsumedByVoice = true
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        showHint("Говорите…")
                        listener?.onStartVoiceInput()
                    }.also { handler.postDelayed(it, VOICE_HOLD_MS) }
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val delta = event.rawX - downX
                    if (abs(delta) > dp(CURSOR_START_DP)) {
                        longPressRunnable?.let { handler.removeCallbacks(it) }
                        longPressRunnable = null
                        spaceConsumedByVoice = false
                        moved = true
                        val steps = (abs(delta) / dp(CURSOR_STEP_DP)).toInt()
                        if (steps != lastSteps) {
                            repeat(abs(steps - lastSteps)) {
                                listener?.onMoveCursor(if (delta > 0) 1 else -1)
                            }
                            lastSteps = steps
                        }
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    longPressRunnable?.let { handler.removeCallbacks(it) }
                    longPressRunnable = null
                    view.isPressed = false
                    if (event.actionMasked == MotionEvent.ACTION_UP && !moved && !spaceConsumedByVoice) {
                        listener?.onCommit(" ")
                    }
                    spaceConsumedByVoice = false
                    true
                }

                else -> true
            }
        }
    }

    // ------------------------------------------------------------------ свайп-ввод

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                swipeStartX = event.rawX
                swipeStartY = event.rawY
                swipeActive = false
                swipeSequence.setLength(0)
                swipeDownOnSpace = keyAt(event.rawX, event.rawY) == SPACE
            }

            MotionEvent.ACTION_MOVE -> {
                if (!swipeActive && !swipeDownOnSpace && keyViews.isNotEmpty()) {
                    val dx = abs(event.rawX - swipeStartX)
                    val dy = abs(event.rawY - swipeStartY)
                    val threshold = dp(SWIPE_START_DP).toFloat()
                    if (dx > threshold || dy > threshold) {
                        swipeActive = true
                        addSwipePoint(event.rawX, event.rawY)
                        return true
                    }
                }
            }
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!swipeActive) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> addSwipePoint(event.rawX, event.rawY)
            MotionEvent.ACTION_UP -> {
                addSwipePoint(event.rawX, event.rawY)
                finishSwipe()
            }
            MotionEvent.ACTION_CANCEL -> swipeActive = false
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    private fun addSwipePoint(rawX: Float, rawY: Float) {
        val label = keyAt(rawX, rawY) ?: return
        if (label.length != 1) return
        val char = label.first().lowercaseChar()
        if (!char.isLetter()) return
        if (swipeSequence.isNotEmpty() && swipeSequence.last() == char) return
        swipeSequence.append(char)
    }

    private fun finishSwipe() {
        val sequence = swipeSequence.toString()
        swipeActive = false
        swipeSequence.setLength(0)
        if (sequence.length >= 3) {
            listener?.onSwipeGesture(sequence)
        }
    }

    private fun keyAt(rawX: Float, rawY: Float): String? {
        val location = IntArray(2)
        for ((view, label) in keyViews) {
            if (view.visibility != View.VISIBLE) continue
            view.getLocationOnScreen(location)
            val left = location[0].toFloat()
            val top = location[1].toFloat()
            if (rawX >= left && rawX <= left + view.width &&
                rawY >= top && rawY <= top + view.height
            ) {
                return label
            }
        }
        return null
    }

    // ------------------------------------------------------------- панель эмодзи

    private fun showEmojiPanel() {
        body.removeAllViews()
        keyViews.clear()

        val header = LinearLayout(context)
        header.orientation = HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(dp(8), 0, dp(8), 0)

        val title = TextView(context)
        title.text = "😊 Эмодзи и каомодзи"
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        title.setTextColor(theme.text)
        header.addView(title, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        val close = topChip("Готово") {
            rebuild()
            showHint(null)
        }
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        header.addView(close, LayoutParams(LayoutParams.WRAP_CONTENT, dp(28)))
        body.addView(header, LayoutParams(LayoutParams.MATCH_PARENT, dp(34)))

        val scroll = ScrollView(context)
        val container = LinearLayout(context)
        container.orientation = VERTICAL
        scroll.addView(container)
        body.addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, dp(236)))

        EmojiData.groups.forEach { (name, items) ->
            container.addView(panelCaption(name))
            addEmojiGrid(container, items)
        }
        container.addView(panelCaption("Каомодзи"))
        addKaomojiGrid(container, EmojiData.kaomoji)
    }

    private fun panelCaption(text: String): TextView {
        val view = TextView(context)
        view.text = text
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        view.setTextColor(theme.text)
        view.alpha = 0.6f
        view.setPadding(dp(10), dp(6), dp(10), dp(2))
        return view
    }

    private fun addEmojiGrid(container: LinearLayout, items: List<String>) {
        items.chunked(EMOJI_PER_ROW).forEach { chunk ->
            val row = LinearLayout(context)
            row.orientation = HORIZONTAL
            container.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, dp(40)))
            chunk.forEach { emoji ->
                val cell = TextView(context)
                cell.text = emoji
                cell.gravity = Gravity.CENTER
                cell.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                cell.setOnClickListener {
                    listener?.onCommit(emoji)
                    showHint(emoji)
                }
                row.addView(cell, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            }
            repeat(EMOJI_PER_ROW - chunk.size) {
                row.addView(View(context), LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            }
        }
    }

    private fun addKaomojiGrid(container: LinearLayout, items: List<String>) {
        items.chunked(2).forEach { chunk ->
            val row = LinearLayout(context)
            row.orientation = HORIZONTAL
            container.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, dp(42)))
            chunk.forEach { kaomoji ->
                val cell = TextView(context)
                cell.text = kaomoji
                cell.gravity = Gravity.CENTER
                cell.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                cell.setTextColor(theme.text)
                cell.setPadding(dp(4), 0, dp(4), 0)
                cell.setOnClickListener {
                    listener?.onCommit(kaomoji)
                    showHint(kaomoji)
                }
                row.addView(cell, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            }
            if (chunk.size < 2) {
                row.addView(View(context), LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            }
        }
    }

    // ------------------------------------------------------------- панель буфера

    private fun showClipboardPanel() {
        body.removeAllViews()
        keyViews.clear()

        val header = LinearLayout(context)
        header.orientation = HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(dp(8), 0, dp(8), 0)

        val title = TextView(context)
        title.text = "История копирований"
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        title.setTextColor(theme.text)
        header.addView(title, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        val clear = topChip("Очистить") {
            clipboardStore?.clear()
            showClipboardPanel()
        }
        clear.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        header.addView(clear, LayoutParams(LayoutParams.WRAP_CONTENT, dp(28)))

        val close = topChip("Готово") {
            rebuild()
            showHint(null)
        }
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        header.addView(close, LayoutParams(LayoutParams.WRAP_CONTENT, dp(28)))
        body.addView(header, LayoutParams(LayoutParams.MATCH_PARENT, dp(34)))

        val scroll = ScrollView(context)
        val list = LinearLayout(context)
        list.orientation = VERTICAL
        scroll.addView(list)
        body.addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, dp(170)))

        val items = clipboardStore?.items().orEmpty()
        if (items.isEmpty()) {
            val empty = TextView(context)
            empty.text = "Пусто. Скопируйте текст — он появится здесь."
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            empty.setTextColor(theme.text)
            empty.setPadding(dp(12), dp(10), dp(12), dp(10))
            list.addView(empty)
            return
        }

        items.take(40).forEach { item ->
            val row = TextView(context)
            row.text = item.replace("\n", " ").take(80)
            row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            row.setTextColor(theme.text)
            row.setPadding(dp(10), dp(8), dp(10), dp(8))
            val params = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            params.setMargins(dp(6), dp(2), dp(6), dp(2))
            row.layoutParams = params
            val background = GradientDrawable()
            background.cornerRadius = dp(8).toFloat()
            background.setColor(theme.key)
            row.background = background
            row.setOnClickListener {
                listener?.onCommit(item)
                rebuild()
                showHint("Вставлено из истории")
            }
            row.setOnLongClickListener {
                clipboardStore?.remove(item)
                showClipboardPanel()
                true
            }
            list.addView(row)
        }
    }

    // ------------------------------------------------------------- помощник LLM

    fun showAssistantPanel(preview: String) {
        body.removeAllViews()
        keyViews.clear()
        assistantOutput.setLength(0)

        val header = LinearLayout(context)
        header.orientation = HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(dp(8), 0, dp(8), 0)

        val titleView = TextView(context)
        titleView.text = "✨ Помощник"
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        titleView.setTextColor(theme.text)
        header.addView(titleView, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        val close = topChip("Готово") {
            listener?.onAssistantClose()
            rebuild()
            showHint(null)
        }
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        header.addView(close, LayoutParams(LayoutParams.WRAP_CONTENT, dp(28)))
        body.addView(header, LayoutParams(LayoutParams.MATCH_PARENT, dp(34)))

        val previewView = TextView(context)
        previewView.text = if (preview.isBlank()) "Нет текста под курсором" else preview
        previewView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        previewView.setTextColor(theme.text)
        previewView.alpha = 0.6f
        previewView.isSingleLine = true
        previewView.ellipsize = TextUtils.TruncateAt.END
        previewView.setPadding(dp(10), 0, dp(10), dp(2))
        body.addView(previewView, LayoutParams(LayoutParams.MATCH_PARENT, dp(22)))

        val scroll = ScrollView(context)
        val outputView = TextView(context)
        outputView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        outputView.setTextColor(theme.text)
        outputView.setPadding(dp(10), dp(6), dp(10), dp(6))
        val outputBackground = GradientDrawable()
        outputBackground.cornerRadius = dp(8).toFloat()
        outputBackground.setColor(theme.key)
        outputView.background = outputBackground
        scroll.addView(outputView)
        body.addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, dp(120)))
        assistantOutputView = outputView

        val statusView = TextView(context)
        statusView.text = "Выберите действие"
        statusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        statusView.setTextColor(theme.text)
        statusView.alpha = 0.7f
        statusView.setPadding(dp(10), dp(2), dp(10), dp(2))
        body.addView(statusView, LayoutParams(LayoutParams.MATCH_PARENT, dp(20)))
        assistantStatusView = statusView

        addActionRow(
            listOf(
                "Переписать" to AssistantMode.REWRITE,
                "Продолжить" to AssistantMode.CONTINUE,
            ),
        )
        addActionRow(
            listOf(
                "Перевести" to AssistantMode.TRANSLATE,
                "Вставить" to AssistantMode.INSERT,
            ),
        )
    }

    private fun addActionRow(actions: List<Pair<String, String>>) {
        val row = LinearLayout(context)
        row.orientation = HORIZONTAL
        val params = LayoutParams(LayoutParams.MATCH_PARENT, dp(44))
        params.topMargin = dp(4)
        body.addView(row, params)

        actions.forEach { (label, mode) ->
            val accent = mode == AssistantMode.INSERT
            val key = makeKey(KeySpec(label, special = !accent, accent = accent))
            val keyParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
            keyParams.setMargins(dp(2), 0, dp(2), 0)
            key.layoutParams = keyParams
            key.setOnClickListener {
                if (mode == AssistantMode.INSERT) {
                    listener?.onAssistantInsert()
                } else {
                    listener?.onAssistantRequest(mode)
                }
            }
            row.addView(key)
        }
    }

    fun assistantClear() {
        assistantOutput.setLength(0)
        assistantOutputView?.text = ""
        assistantStatusView?.text = "Генерация…"
    }

    fun assistantAppend(delta: String) {
        assistantOutput.append(delta)
        assistantOutputView?.text = assistantOutput.toString()
    }

    fun assistantDone() {
        assistantStatusView?.text = "Готово. «Вставить» — в текст, кнопки сверху — заново"
    }

    fun assistantFailed(message: String) {
        assistantStatusView?.text = message
    }

    fun assistantText(): String = assistantOutput.toString()

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val PREF_NUMBER_ROW = "number_row"
        const val KEY_HEIGHT_DP = 50
        const val VOICE_HOLD_MS = 350L
        const val CURSOR_START_DP = 20
        const val CURSOR_STEP_DP = 14
        const val SWIPE_START_DP = 24
        const val EMOJI_PER_ROW = 8
        const val DEFAULT_HINT = "Свайп по буквам, удержание пробела — голос"
        val HINT_TOKEN = Any()

        const val SPACE = "SPACE"
        const val SHIFT = "SHIFT"
        const val BACKSPACE = "BACKSPACE"
        const val ENTER = "ENTER"
        const val GLOBE = "GLOBE"
        const val SYM = "SYM"
    }
}
