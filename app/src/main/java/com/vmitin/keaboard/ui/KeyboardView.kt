package com.vmitin.keaboard.ui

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
import com.vmitin.keaboard.R
import com.vmitin.keaboard.clipboard.ClipboardStore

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
    }

    var listener: Listener? = null
    var clipboardStore: ClipboardStore? = null

    private val prefs: SharedPreferences =
        context.getSharedPreferences("keaboard_settings", Context.MODE_PRIVATE)
    private val body = LinearLayout(context)
    private val hintView = TextView(context)
    private val handler = Handler(Looper.getMainLooper())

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

    fun showHint(text: String) {
        hintView.text = text
        handler.removeCallbacksAndMessages(HINT_TOKEN)
        handler.postAtTime(
            { if (hintView.text == text) hintView.text = DEFAULT_HINT },
            HINT_TOKEN,
            android.os.SystemClock.uptimeMillis() + 2500,
        )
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

        hintView.text = DEFAULT_HINT
        hintView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        hintView.setTextColor(context.getColor(R.color.kb_text))
        hintView.isSingleLine = true
        hintView.ellipsize = TextUtils.TruncateAt.END
        hintView.setPadding(dp(10), 0, dp(10), 0)
        bar.addView(hintView, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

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
            showHint(DEFAULT_HINT)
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
