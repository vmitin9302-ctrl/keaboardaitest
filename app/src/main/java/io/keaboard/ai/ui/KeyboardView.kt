package io.keaboard.ai.ui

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
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.keaboard.ai.R
import io.keaboard.ai.clipboard.ClipboardStore

/** Режимы кнопок панели помощника. */
object AssistantMode {
    const val REWRITE = "rewrite"
    const val CONTINUE = "continue"
    const val INSERT = "insert"
}

/**
 * Вся клавиатура строится программно: так проще держать один источник правды
 * по раскладкам и не тянуть XML-иерархию на каждое нажатие.
 *
 * Этап 1: 4 ряда (цифровой ряд опционально), shift/caps, RU/EN, страница символов,
 * долгое нажатие на пробел -> голосовой ввод, панель истории буфера обмена.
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
    }

    var listener: Listener? = null
    var clipboardStore: ClipboardStore? = null

    private val assistantOutput = StringBuilder()
    private var assistantOutputView: TextView? = null
    private var assistantStatusView: TextView? = null

    private val prefs: SharedPreferences =
        context.getSharedPreferences("keaboard_settings", Context.MODE_PRIVATE)
    private val body = LinearLayout(context)
    private val suggestionRow = LinearLayout(context)
    private val handler = Handler(Looper.getMainLooper())

    private var suggestions: List<String> = emptyList()
    private var hintText: String? = null

    private var shifted = false
    private var capsLock = false
    private var symbolsPage = false
    private var russian = true
    private var longPressRunnable: Runnable? = null
    private var spaceConsumedByVoice = false

    init {
        orientation = VERTICAL
        setBackgroundColor(context.getColor(R.color.kb_background))
        addView(buildTopBar(), LayoutParams(LayoutParams.MATCH_PARENT, dp(42)))
        body.orientation = VERTICAL
        addView(body, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        rebuild()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        rebuild()
    }

    /** Короткое сообщение вместо подсказок: «Исправлено: привет». */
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

    /** Подсказки слов из движка; пустой список возвращает строку-подсказку. */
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
            hint.setTextColor(context.getColor(R.color.kb_text))
            hint.isSingleLine = true
            hint.ellipsize = TextUtils.TruncateAt.END
            hint.setPadding(dp(10), 0, dp(10), 0)
            hint.gravity = Gravity.CENTER_VERTICAL
            suggestionRow.addView(hint, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            return
        }

        suggestions.take(3).forEach { word ->
            val chip = TextView(context)
            chip.text = word
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            chip.setTextColor(context.getColor(R.color.kb_accent))
            chip.gravity = Gravity.CENTER
            chip.isSingleLine = true
            chip.ellipsize = TextUtils.TruncateAt.END
            chip.isClickable = true
            chip.setOnClickListener { listener?.onSuggestionPicked(word) }
            suggestionRow.addView(chip, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        }
    }

    // ---------------------------------------------------------------- верхняя панель

    private fun buildTopBar(): View {
        val bar = LinearLayout(context)
        bar.orientation = HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(dp(6), 0, dp(6), 0)

        val clipboardKey = makeChip("📋")
        clipboardKey.setOnClickListener { showClipboardPanel() }
        bar.addView(clipboardKey, LayoutParams(dp(40), dp(30)))

        val assistantKey = makeChip("✨")
        assistantKey.setOnClickListener { listener?.onOpenAssistant() }
        bar.addView(assistantKey, LayoutParams(dp(40), dp(30)))

        suggestionRow.orientation = HORIZONTAL
        suggestionRow.gravity = Gravity.CENTER_VERTICAL
        bar.addView(suggestionRow, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        renderSuggestions()

        val micKey = makeChip("🎤")
        micKey.setOnClickListener { listener?.onStartVoiceInput() }
        bar.addView(micKey, LayoutParams(dp(40), dp(30)))

        val settingsKey = makeChip("⚙")
        settingsKey.setOnClickListener { listener?.onOpenSettings() }
        bar.addView(settingsKey, LayoutParams(dp(40), dp(30)))

        return bar
    }

    private fun makeChip(label: String): TextView {
        val view = TextView(context)
        view.text = label
        view.gravity = Gravity.CENTER
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        view.setTextColor(context.getColor(R.color.kb_text))
        view.isClickable = true
        view.isFocusable = false
        return view
    }

    // --------------------------------------------------------------------- клавиши

    fun rebuild() {
        body.removeAllViews()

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
            addRow(
                body,
                row.map { KeySpec(if (upper) it.uppercase() else it) },
            )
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

            if (spec.label == SPACE) {
                attachSpaceLongPress(key)
            } else {
                key.setOnClickListener { onKey(spec.label) }
            }
        }
    }

    private fun makeKey(spec: KeySpec): TextView {
        val key = TextView(context)
        key.text = displayLabel(spec.label)
        key.gravity = Gravity.CENTER
        key.setTextSize(
            TypedValue.COMPLEX_UNIT_SP,
            if (spec.label.length > 2) 12f else 18f,
        )
        key.setTextColor(
            context.getColor(if (spec.accent) android.R.color.white else R.color.kb_text),
        )
        key.isClickable = true
        key.isFocusable = false
        key.isSoundEffectsEnabled = false

        val background = GradientDrawable()
        background.cornerRadius = dp(9).toFloat()
        background.setColor(
            context.getColor(
                when {
                    spec.accent -> R.color.kb_accent
                    spec.active -> R.color.kb_accent
                    spec.special -> R.color.kb_key_special
                    else -> R.color.kb_key
                },
            ),
        )
        key.background = background
        if (spec.active && !spec.accent) {
            key.setTextColor(context.getColor(android.R.color.white))
        }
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
     * Долгое нажатие на пробел = голосовой ввод, короткое = обычный пробел.
     * Порог 350 мс: успевает сработать и не мешает быстрой печати.
     */
    private fun attachSpaceLongPress(key: View) {
        key.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    view.isPressed = true
                    spaceConsumedByVoice = false
                    val runnable = Runnable {
                        spaceConsumedByVoice = true
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        showHint("Говорите…")
                        listener?.onStartVoiceInput()
                    }
                    longPressRunnable = runnable
                    handler.postDelayed(runnable, VOICE_HOLD_MS)
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    longPressRunnable?.let { handler.removeCallbacks(it) }
                    longPressRunnable = null
                    view.isPressed = false
                    if (event.actionMasked == MotionEvent.ACTION_UP && !spaceConsumedByVoice) {
                        listener?.onCommit(" ")
                    }
                    spaceConsumedByVoice = false
                    true
                }

                else -> {
                    view.isPressed = true
                    true
                }
            }
        }
    }

    // ------------------------------------------------------------- панель буфера

    private fun showClipboardPanel() {
        body.removeAllViews()

        val header = LinearLayout(context)
        header.orientation = HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(dp(8), 0, dp(8), 0)

        val title = TextView(context)
        title.text = "История копирований"
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        header.addView(title, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        val clear = makeChip("Очистить")
        clear.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        clear.setOnClickListener {
            clipboardStore?.clear()
            showClipboardPanel()
        }
        header.addView(clear, LayoutParams(LayoutParams.WRAP_CONTENT, dp(28)))

        val close = makeChip("Готово")
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        close.setOnClickListener {
            rebuild()
            showHint(null)
        }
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
            empty.setPadding(dp(12), dp(10), dp(12), dp(10))
            list.addView(empty)
            return
        }

        items.take(40).forEach { item ->
            val row = TextView(context)
            row.text = item.replace("\n", " ").take(80)
            row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            row.setPadding(dp(10), dp(8), dp(10), dp(8))
            val params = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            params.setMargins(dp(6), dp(2), dp(6), dp(2))
            row.layoutParams = params
            val background = GradientDrawable()
            background.cornerRadius = dp(8).toFloat()
            background.setColor(context.getColor(R.color.kb_key))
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
        assistantOutput.setLength(0)

        val header = LinearLayout(context)
        header.orientation = HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(dp(8), 0, dp(8), 0)

        val titleView = TextView(context)
        titleView.text = "✨ Помощник"
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        header.addView(titleView, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        val close = makeChip("Готово")
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        close.setOnClickListener {
            listener?.onAssistantClose()
            rebuild()
            showHint(null)
        }
        header.addView(close, LayoutParams(LayoutParams.WRAP_CONTENT, dp(28)))
        body.addView(header, LayoutParams(LayoutParams.MATCH_PARENT, dp(34)))

        val previewView = TextView(context)
        previewView.text = if (preview.isBlank()) "Нет текста под курсором" else preview
        previewView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        previewView.setTextColor(context.getColor(R.color.kb_text))
        previewView.alpha = 0.6f
        previewView.isSingleLine = true
        previewView.ellipsize = TextUtils.TruncateAt.END
        previewView.setPadding(dp(10), 0, dp(10), dp(2))
        body.addView(previewView, LayoutParams(LayoutParams.MATCH_PARENT, dp(22)))

        val scroll = ScrollView(context)
        val outputView = TextView(context)
        outputView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        outputView.setPadding(dp(10), dp(6), dp(10), dp(6))
        val outputBackground = GradientDrawable()
        outputBackground.cornerRadius = dp(8).toFloat()
        outputBackground.setColor(context.getColor(R.color.kb_key))
        outputView.background = outputBackground
        scroll.addView(outputView)
        body.addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, dp(132)))
        assistantOutputView = outputView

        val statusView = TextView(context)
        statusView.text = "Выберите действие"
        statusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        statusView.alpha = 0.7f
        statusView.setPadding(dp(10), dp(2), dp(10), dp(2))
        body.addView(statusView, LayoutParams(LayoutParams.MATCH_PARENT, dp(20)))
        assistantStatusView = statusView

        val actions = LinearLayout(context)
        actions.orientation = HORIZONTAL
        val actionsParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(KEY_HEIGHT_DP))
        actionsParams.topMargin = dp(4)
        body.addView(actions, actionsParams)

        listOf(
            "Переписать" to AssistantMode.REWRITE,
            "Продолжить" to AssistantMode.CONTINUE,
            "Вставить" to AssistantMode.INSERT,
        )
            .forEachIndexed { index, (label, mode) ->
                val key = makeKey(
                    KeySpec(label, special = mode == AssistantMode.INSERT, accent = mode == AssistantMode.INSERT),
                )
                val params = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
                params.setMargins(dp(2), 0, dp(2), 0)
                key.layoutParams = params
                key.setOnClickListener {
                    when (mode) {
                        AssistantMode.INSERT -> listener?.onAssistantInsert()
                        else -> listener?.onAssistantRequest(mode)
                    }
                }
                actions.addView(key)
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
        assistantStatusView?.text = "Готово. «Вставить» — в текст, «Переписать» — заново"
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
        const val DEFAULT_HINT = "Удерживайте пробел — голосовой ввод"
        val HINT_TOKEN = Any()

        const val SPACE = "SPACE"
        const val SHIFT = "SHIFT"
        const val BACKSPACE = "BACKSPACE"
        const val ENTER = "ENTER"
        const val GLOBE = "GLOBE"
        const val SYM = "SYM"
        const val ABC = "ABC"
    }
}
