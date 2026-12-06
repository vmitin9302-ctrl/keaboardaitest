package io.keaboard.ai.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.media.AudioManager
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import io.keaboard.ai.R
import io.keaboard.ai.clipboard.ClipEntry
import io.keaboard.ai.clipboard.ClipboardStore
import io.keaboard.ai.llm.AiRoles
import io.keaboard.ai.llm.AssistantContext
import kotlin.math.abs

/** Действия панели помощника. */
object AssistantMode {
    const val REWRITE = "rewrite"
    const val CONTINUE = "continue"
    const val TRANSLATE = "translate"
    const val INSERT = "insert"
    const val PROMPT = "prompt"
    const val CUSTOM = "custom"
}

/**
 * Клавиатура строится программно, оформление берётся из темы (атрибуты `kb*` и
 * drawable-фоны). Иконки — монохромные векторы, красятся через imageTintList,
 * поэтому одна и та же графика работает во всех палитрах.
 *
 * Превью нажатия рисуется на холсте, а не через PopupWindow: у IME отдельное окно,
 * и всплывающее окно поверх него ведёт себя непредсказуемо (фокус, мигание, позиция).
 */
@SuppressLint("ViewConstructor")
class KeyboardView(
    context: Context,
    theme: KeyTheme,
    initialRussian: Boolean = true,
) : LinearLayout(context) {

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
        fun onAssistantInsert(replace: Boolean)
        fun onAssistantUseClipboard()
        fun onAssistantClose()
        fun onMoveCursor(delta: Int)
        fun onSwipeGesture(sequence: String)
        fun onStopVoiceInput()
        fun onAssistantModeToggle()
        fun onAssistantStop()
        fun onAssistantRole(title: String, instruction: String)
        fun onEditorCommand(command: String, shift: Boolean)
        fun onHideKeyboard()
        fun onOpenThemeGallery()
    }

    var listener: Listener? = null
    var clipboardStore: ClipboardStore? = null

    private val ui: Context = ContextThemeWrapper(context, theme.styleRes)
    private val colors: Colors = readColors(ui, theme)
    private val keyStyle: KeyStyle = ThemeResolver.keyStyle(context, theme)
    private val keyRadiusDp: Int = ThemeResolver.keyRadiusDp(context)
    private val keyOpacity: Float = ThemeResolver.keyOpacity(context, theme)
    private val liveEffect: LiveEffect = ThemeResolver.liveEffect(context, theme)

    private val prefs: SharedPreferences =
        context.getSharedPreferences("keaboard_settings", Context.MODE_PRIVATE)
    private val effectsEnabled: Boolean = prefs.getBoolean(ThemeResolver.PREF_KEY_EFFECTS, true)
    private val effects = KeaboardCanvasEffects(this, colors.accent, colors.trail)
    private val body = LinearLayout(ui)
    private val suggestionRow = LinearLayout(ui)
    private val handler = Handler(Looper.getMainLooper())

    private var topBar: View? = null
    private var editorShift = false

    private var suggestions: List<String> = emptyList()
    private var hintText: String? = null

    private var shifted = false
    private var capsLock = false
    private var symbolsPage = false
    private var russian = initialRussian

    private var longPressRunnable: Runnable? = null
    private var spaceConsumedByVoice = false

    private val assistantOutput = StringBuilder()
    private var assistantOutputView: TextView? = null
    private var assistantStatusView: TextView? = null
    private var assistantContext = AssistantContext("", "", false, false)
    private var assistantClipboardAvailable = false
    private var assistantLocalMode = false
    private var assistantCustomTitle = "Короче"

    private val keyViews = ArrayList<Pair<View, String>>()
    private val letterKeys = ArrayList<Pair<TextView, String>>()
    private var shiftKey: ImageView? = null

    private var panelOpen = false
    private var isNumeric = false
    private var imeAction = EditorInfo.IME_ACTION_NONE
    private var holdDeleting = false
    private var lastFeedbackAt = 0L

    private var swipeStartX = 0f
    private var swipeStartY = 0f
    private var swipeActive = false
    private var swipeDownOnSpace = false
    private val swipeSequence = StringBuilder()
    private var originX = 0f
    private var originY = 0f

    private var previewLabel: String? = null
    private val previewRect = RectF()

    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val trailPath = Path()
    private val previewFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val previewStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val previewText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(
            if (theme.hasPhotoBackground || liveEffect != LiveEffect.NONE) {
                Color.TRANSPARENT
            } else {
                colors.background
            },
        )
        installTopBar()
        body.orientation = VERTICAL
        addView(body, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        rebuild()
    }

    /** Сменить язык без пересоздания IME: экран «Языки» в настройках. */
    fun setLanguage(russian: Boolean) {
        if (this.russian == russian) return
        this.russian = russian
        symbolsPage = false
        shifted = false
        capsLock = false
        rebuild()
    }

    /** Тип поля: для number/phone рисуем компактную цифровую сетку. */
    fun setInputType(inputType: Int) {
        val inputClass = inputType and EditorInfo.TYPE_MASK_CLASS
        val numeric = inputClass == EditorInfo.TYPE_CLASS_NUMBER ||
            inputClass == EditorInfo.TYPE_CLASS_PHONE
        if (numeric != isNumeric) {
            isNumeric = numeric
            rebuild()
        }
    }

    fun setImeAction(action: Int) {
        if (action != imeAction) {
            imeAction = action
            rebuild()
        }
    }

    /** Автокапитализация: включить Shift, если пользователь не в Caps Lock. */
    fun setAutoShift(on: Boolean) {
        if (capsLock || shifted == on) return
        shifted = on
        applyCase()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        rebuild()
    }

    override fun onDetachedFromWindow() {
        cancelPendingLongPress()
        stopDeleteRepeat()
        effects.clear()
        panelOpen = false
        previewLabel = null
        super.onDetachedFromWindow()
    }

    /** Останавливает эффекты свечения при скрытии клавиатуры. */
    fun clearEffects() {
        effects.clear()
    }

    /** Закрывает открытую панель по системной кнопке «Назад». */
    fun closePanel(): Boolean {
        if (!panelOpen) return false
        listener?.onAssistantClose()
        rebuild()
        showHint(null)
        return true
    }

    // ---------------------------------------------------------------- верхняя панель

    private fun installTopBar() {
        topBar?.let { removeView(it) }
        val wrapper = LinearLayout(ui)
        wrapper.orientation = VERTICAL

        val suggestions = buildSuggestionsBar()
        wrapper.addView(suggestions, LayoutParams(LayoutParams.MATCH_PARENT, dp(BAR_HEIGHT_DP)))

        val tools = buildToolsBar()
        wrapper.addView(tools, LayoutParams(LayoutParams.MATCH_PARENT, dp(TOOLS_HEIGHT_DP)))

        val divider = View(ui)
        divider.setBackgroundColor(withAlpha(colors.text, 24))
        wrapper.addView(divider, LayoutParams(LayoutParams.MATCH_PARENT, 1))

        topBar = wrapper
        addView(
            wrapper,
            0,
            LayoutParams(
                LayoutParams.MATCH_PARENT,
                dp(BAR_HEIGHT_DP) + dp(TOOLS_HEIGHT_DP) + 1,
            ),
        )
    }

    /** Строка подсказок: слова занимают всё место, справа — голос и настройки. */
    private fun buildSuggestionsBar(): View {
        val bar = LinearLayout(ui)
        bar.orientation = HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(dp(4), 0, dp(4), 0)

        suggestionRow.orientation = HORIZONTAL
        suggestionRow.gravity = Gravity.CENTER_VERTICAL
        suggestionRow.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        bar.addView(suggestionRow, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        renderSuggestions()

        bar.addView(iconChip(R.drawable.ic_kb_mic, "Голосовой ввод") { listener?.onStartVoiceInput() }, chipParams())
        bar.addView(iconChip(R.drawable.ic_kb_settings, "Настройки") { listener?.onOpenSettings() }, chipParams())
        return bar
    }

    /** Постоянная строка инструментов: меню больше не пропадает во время набора. */
    private fun buildToolsBar(): View {
        val tools = LinearLayout(ui)
        tools.orientation = HORIZONTAL
        tools.gravity = Gravity.CENTER_VERTICAL
        tools.setPadding(dp(2), 0, dp(2), 0)

        fun tool(icon: Int, description: String, onClick: () -> Unit) {
            val view = iconChip(icon, description, onClick)
            tools.addView(
                view,
                LayoutParams(0, LayoutParams.MATCH_PARENT, 1f),
            )
        }

        tool(R.drawable.ic_kb_hide, "Скрыть клавиатуру") { listener?.onHideKeyboard() }
        tool(R.drawable.ic_kb_clipboard, "Буфер обмена") { showClipboardPanel() }
        tool(R.drawable.ic_kb_emoji, "Эмодзи") { showEmojiPanel() }
        if (prefs.getBoolean(ThemeResolver.PREF_EDITOR_ENABLED, true)) {
            tool(R.drawable.ic_kb_edit, "Редактирование текста") { showEditorPanel() }
        }
        tool(R.drawable.ic_kb_sparkles, "Помощник") { listener?.onOpenAssistant() }
        tool(R.drawable.ic_kb_palette, "Темы") { listener?.onOpenThemeGallery() }
        return tools
    }

    private fun chipParams(): LayoutParams = LayoutParams(dp(38), dp(34))

    private fun iconChip(icon: Int, description: String, onClick: () -> Unit): ImageView {
        val view = ImageView(ui)
        view.setImageResource(icon)
        view.imageTintList = ColorStateList.valueOf(colors.text)
        view.scaleType = ImageView.ScaleType.CENTER_INSIDE
        view.setPadding(dp(9), dp(9), dp(9), dp(9))
        view.contentDescription = description
        view.isClickable = true
        view.isFocusable = false
        view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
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
            val hint = TextView(ui)
            hint.text = transient ?: DEFAULT_HINT
            hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            hint.setTextColor(colors.text)
            hint.alpha = 0.7f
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

        suggestions.take(3).forEachIndexed { index, word ->
            if (index > 0) {
                val divider = View(ui)
                divider.setBackgroundColor(withAlpha(colors.text, 40))
                val params = LayoutParams(1, dp(18))
                params.gravity = Gravity.CENTER_VERTICAL
                suggestionRow.addView(divider, params)
            }
            val chip = TextView(ui)
            chip.text = word
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            chip.setTextColor(if (index == 0) colors.accent else colors.text)
            chip.gravity = Gravity.CENTER
            chip.isSingleLine = true
            chip.ellipsize = TextUtils.TruncateAt.END
            chip.isClickable = true
            chip.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            chip.contentDescription = "Подсказка: $word"
            chip.setOnClickListener { listener?.onSuggestionPicked(word) }
            suggestionRow.addView(chip, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        }
    }

    // --------------------------------------------------------------------- клавиши

    fun rebuild() {
        panelOpen = false
        editorShift = false
        cancelPendingLongPress()
        stopDeleteRepeat()
        body.removeAllViews()
        keyViews.clear()
        letterKeys.clear()
        shiftKey = null
        previewLabel = null
        invalidate()

        if (isNumeric) {
            addNumericRows()
            return
        }

        if (prefs.getBoolean(PREF_NUMBER_ROW, false) && !symbolsPage) {
            val row = newRow(body, NUMBER_ROW_HEIGHT_DP)
            KeyboardLayouts.NUMBERS.forEach { label ->
                val key = makeTextKey(label, special = true, accent = false, sizeSp = 18f)
                addToRow(row, key, 1f)
                keyViews.add(key to label)
                key.setOnClickListener { onKey(label) }
            }
        }

        val rows: List<List<String>> = when {
            symbolsPage -> KeyboardLayouts.SYM
            russian -> KeyboardLayouts.RU
            else -> KeyboardLayouts.EN
        }

        addLetterRow(body, rows[0], rowIndex = 0)
        addLetterRow(body, rows[1], sideSpacerWeight = 0.5f, rowIndex = 1)
        addLetterRow(body, rows[2], withShift = !symbolsPage, withBackspace = true, rowIndex = 2)
        addBottomRow()
    }

    private fun newRow(container: LinearLayout, heightDp: Int = keyHeight()): LinearLayout {
        val row = LinearLayout(ui)
        row.orientation = HORIZONTAL
        val params = LayoutParams(LayoutParams.MATCH_PARENT, dp(heightDp))
        params.topMargin = dp(ROW_GAP_DP)
        container.addView(row, params)
        return row
    }

    private fun addToRow(row: LinearLayout, key: View, weight: Float) {
        val params = LayoutParams(0, LayoutParams.MATCH_PARENT, weight)
        params.setMargins(dp(KEY_MARGIN_DP), 0, dp(KEY_MARGIN_DP), 0)
        key.layoutParams = params
        row.addView(key)
    }

    private fun addLetterRow(
        container: LinearLayout,
        letters: List<String>,
        sideSpacerWeight: Float? = null,
        withShift: Boolean = false,
        withBackspace: Boolean = false,
        rowIndex: Int = 0,
    ) {
        val row = newRow(container)
        val upper = shifted || capsLock

        if (sideSpacerWeight != null) {
            addToRow(row, View(ui), sideSpacerWeight)
        } else if (withShift) {
            val shift = makeShiftKey()
            addToRow(row, shift, SHIFT_WEIGHT)
            shiftKey = shift
        }

        letters.forEachIndexed { index, base ->
            val key = makeTextKey(if (upper) base.uppercase() else base, special = false, accent = false, sizeSp = 20f)
            addToRow(row, key, 1f)
            keyViews.add(key to base)
            letterKeys.add(key to base)
            attachPreview(key, base)
            key.setOnClickListener { onKey(base) }

            val variant = variantFor(rowIndex, index, base)
            if (variant != null) {
                key.setOnLongClickListener {
                    listener?.onCommit(variant)
                    true
                }
            }
        }

        if (sideSpacerWeight == null && withBackspace) {
            val backspace = makeIconKey(
                R.drawable.ic_kb_backspace,
                accent = false,
                tint = colors.text,
                description = "Удалить",
            ) { onKey(BACKSPACE) }
            addToRow(row, backspace, SHIFT_WEIGHT)
            keyViews.add(backspace to BACKSPACE)
            attachBackspaceRepeat(backspace)
        }
    }

    /** Длинное нажатие: ё на «е» и цифры на верхнем ряду. */
    private fun variantFor(rowIndex: Int, index: Int, base: String): String? {
        if (symbolsPage) return null
        if (russian && base == "е") return "ё"
        if (rowIndex == 0 && index < DIGITS.length) return DIGITS[index].toString()
        return null
    }

    private fun addNumericRows() {
        val layout = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf("*", "0", "#"),
        )
        layout.forEach { labels ->
            val row = newRow(body)
            labels.forEach { label ->
                val key = makeTextKey(label, special = false, accent = false, sizeSp = 23f)
                addToRow(row, key, 1f)
                keyViews.add(key to label)
                key.setOnClickListener { onKey(label) }
            }
        }

        val bottom = newRow(body)
        val plus = makeTextKey("+", special = true, accent = false, sizeSp = 21f)
        addToRow(bottom, plus, 1f)
        keyViews.add(plus to "+")
        plus.setOnClickListener { onKey("+") }

        val backspace = makeIconKey(
            R.drawable.ic_kb_backspace,
            accent = false,
            tint = colors.text,
            description = "Удалить",
        ) { onKey(BACKSPACE) }
        addToRow(bottom, backspace, 1.4f)
        keyViews.add(backspace to BACKSPACE)
        attachBackspaceRepeat(backspace)

        val enter = makeEnterKey()
        addToRow(bottom, enter, 1.4f)
        keyViews.add(enter to ENTER)
    }

    /** Enter показывает действие поля: поиск, отправка, далее, готово. */
    private fun makeEnterKey(): View {
        val label = when (imeAction) {
            EditorInfo.IME_ACTION_SEARCH -> "Поиск"
            EditorInfo.IME_ACTION_SEND -> "Отпр."
            EditorInfo.IME_ACTION_NEXT -> "Далее"
            EditorInfo.IME_ACTION_DONE -> "Готово"
            else -> null
        }
        if (label != null) {
            val key = makeTextKey(label, special = false, accent = true, sizeSp = 15f)
            key.setOnClickListener { onKey(ENTER) }
            return key
        }
        val icon = makeIconKey(
            R.drawable.ic_kb_enter,
            accent = true,
            tint = colors.onAccent,
            description = "Ввод",
        ) { onKey(ENTER) }
        icon.elevation = dp(2).toFloat()
        return icon
    }

    private fun addBottomRow() {
        val row = newRow(body)

        val sym = makeTextKey(displayLabel(SYM), special = true, accent = false, sizeSp = 15f)
        addToRow(row, sym, 1.4f)
        keyViews.add(sym to SYM)
        sym.setOnClickListener { onKey(SYM) }

        val comma = makeTextKey(",", special = true, accent = false, sizeSp = 19f)
        addToRow(row, comma, 1f)
        keyViews.add(comma to ",")
        comma.setOnClickListener { onKey(",") }
        comma.setOnLongClickListener {
            listener?.onCommit("!")
            true
        }

        val globe = makeIconKey(
            R.drawable.ic_kb_globe,
            accent = false,
            tint = colors.text,
            description = "Сменить язык",
        ) { onKey(GLOBE) }
        addToRow(row, globe, 1.1f)
        keyViews.add(globe to GLOBE)

        val space = makeSpaceKey()
        addToRow(row, space, 4.3f)
        keyViews.add(space to SPACE)
        attachSpaceGesture(space)

        val dot = makeTextKey(".", special = true, accent = false, sizeSp = 19f)
        addToRow(row, dot, 1f)
        keyViews.add(dot to ".")
        dot.setOnClickListener { onKey(".") }
        dot.setOnLongClickListener {
            listener?.onCommit(",")
            true
        }

        val enter = makeEnterKey()
        addToRow(row, enter, 1.5f)
        keyViews.add(enter to ENTER)
    }

    private fun makeTextKey(label: String, special: Boolean, accent: Boolean, sizeSp: Float): TextView {
        val key = TextView(ui)
        key.text = label
        key.gravity = Gravity.CENTER
        key.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        key.typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        key.isClickable = true
        key.isFocusable = false
        key.isSoundEffectsEnabled = false
        key.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        key.contentDescription = label
        key.setTextColor(if (accent) colors.onAccent else colors.text)
        key.background = keyBackground(
            when {
                accent -> colors.accent
                special -> colors.special
                else -> colors.key
            },
        )
        return key
    }

    private fun makeIconKey(
        icon: Int,
        accent: Boolean,
        tint: Int,
        description: String,
        onClick: () -> Unit,
    ): ImageView {
        val view = ImageView(ui)
        view.setImageResource(icon)
        view.imageTintList = ColorStateList.valueOf(tint)
        view.scaleType = ImageView.ScaleType.CENTER_INSIDE
        view.setPadding(dp(12), dp(12), dp(12), dp(12))
        view.contentDescription = description
        view.isClickable = true
        view.isFocusable = false
        view.isSoundEffectsEnabled = false
        view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        view.background = keyBackground(if (accent) colors.accent else colors.special)
        view.setOnClickListener { onClick() }
        return view
    }

    private fun makeShiftKey(): ImageView {
        val view = ImageView(ui)
        view.scaleType = ImageView.ScaleType.CENTER_INSIDE
        view.setPadding(dp(12), dp(12), dp(12), dp(12))
        view.contentDescription = "Регистр"
        view.isClickable = true
        view.isFocusable = false
        view.isSoundEffectsEnabled = false
        view.setOnClickListener { onKey(SHIFT) }
        updateShiftAppearance(view)
        return view
    }

    private fun makeSpaceKey(): TextView {
        val space = TextView(ui)
        space.text = if (russian) "Русский" else "English"
        space.gravity = Gravity.CENTER
        space.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        space.typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        space.setTextColor(withAlpha(colors.text, 145))
        space.background = keyBackground(colors.key)
        space.isClickable = true
        space.isFocusable = false
        space.isSoundEffectsEnabled = false
        return space
    }

    private fun displayLabel(label: String): String = when (label) {
        SPACE -> if (russian) "Русский" else "English"
        GLOBE -> if (russian) "EN" else "RU"
        SHIFT -> if (capsLock) "⇪" else "⇧"
        SYM -> if (symbolsPage) "АБВ" else "?123"
        BACKSPACE -> "⌫"
        ENTER -> "⏎"
        else -> label
    }

    /** Отклик даём на ACTION_DOWN, а не на отпускание: клавиша ощущается быстрее. */
    private fun playKeyFeedback(target: View) {
        val now = SystemClock.uptimeMillis()
        if (now - lastFeedbackAt < 40) return
        lastFeedbackAt = now
        if (prefs.getBoolean(PREF_SOUND, false)) {
            val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            audio?.playSoundEffect(AudioManager.FX_KEYPRESS_STANDARD)
        }
        if (prefs.getBoolean(PREF_HAPTICS, true)) {
            target.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
    }

    private fun onKey(label: String) {
        if (SystemClock.uptimeMillis() - lastFeedbackAt > 120) playKeyFeedback(this)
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
                applyCase()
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
                val text = if ((shifted || capsLock) && label.length == 1 && label[0].isLetter()) {
                    label.uppercase()
                } else {
                    label
                }
                listener?.onCommit(text)
                if (shifted) {
                    shifted = false
                    capsLock = false
                    applyCase()
                }
            }
        }
    }

    /** Смена регистра без пересоздания клавиш: только текст и вид Shift. */
    private fun applyCase() {
        val upper = shifted || capsLock
        letterKeys.forEach { (view, base) ->
            view.text = if (upper) base.uppercase() else base
        }
        shiftKey?.let { updateShiftAppearance(it) }
    }

    private fun updateShiftAppearance(view: ImageView) {
        val active = shifted || capsLock
        view.setImageResource(
            when {
                capsLock -> R.drawable.ic_kb_caps
                shifted -> R.drawable.ic_kb_shift_filled
                else -> R.drawable.ic_kb_shift
            },
        )
        view.imageTintList = ColorStateList.valueOf(if (active) colors.onAccent else colors.text)
        view.background = keyBackground(if (active) colors.accent else colors.special)
    }

    /** Фон клавиши под текущий стиль, скругление и прозрачность. */
    private fun keyBackground(fill: Int): android.graphics.drawable.Drawable =
        KeyDrawableFactory.create(
            context = context,
            style = keyStyle,
            radiusDp = keyRadiusDp,
            opacity = keyOpacity,
            fillColor = fill,
            strokeColor = colors.stroke,
        )

    /** Автоповтор удаления: первое нажатие сразу, дальше каждые 55 мс после 380 мс. */
    @SuppressLint("ClickableViewAccessibility")
    private fun attachBackspaceRepeat(key: View) {
        key.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    view.isPressed = true
                    stopDeleteRepeat()
                    listener?.onDeleteBackward()
                    handler.postDelayed(deleteStart, longPressDelay())
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.isPressed = false
                    stopDeleteRepeat()
                    true
                }

                else -> true
            }
        }
    }

    private fun stopDeleteRepeat() {
        holdDeleting = false
        handler.removeCallbacks(deleteStart)
        handler.removeCallbacks(deleteRepeat)
    }

    private val deleteStart: Runnable = Runnable {
        holdDeleting = true
        handler.post(deleteRepeat)
    }

    private val deleteRepeat: Runnable = object : Runnable {
        override fun run() {
            if (!holdDeleting) return
            listener?.onDeleteBackward()
            handler.postDelayed(this, REPEAT_INTERVAL_MS)
        }
    }

    // ------------------------------------------------------------ превью нажатия

    @SuppressLint("ClickableViewAccessibility")
    private fun attachPreview(key: View, base: String) {
        key.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (prefs.getBoolean(PREF_PREVIEW, true)) {
                        showPreview(view, if (shifted || capsLock) base.uppercase() else base)
                    }
                    false
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    hidePreview()
                    false
                }

                else -> false
            }
        }
    }

    private fun showPreview(key: View, label: String) {
        val keyLocation = IntArray(2)
        key.getLocationOnScreen(keyLocation)
        val myLocation = IntArray(2)
        getLocationOnScreen(myLocation)

        val half = dp(PREVIEW_SIZE_DP) / 2f
        val rawCenterX = keyLocation[0] - myLocation[0] + key.width / 2f
        val centerX = rawCenterX.coerceIn(half, (width - half).coerceAtLeast(half))
        val topY = (keyLocation[1] - myLocation[1] - dp(PREVIEW_SIZE_DP) - dp(4)).toFloat()

        previewRect.set(centerX - half, topY, centerX + half, topY + dp(PREVIEW_SIZE_DP).toFloat())
        previewLabel = label
        invalidate()
    }

    private fun hidePreview() {
        if (previewLabel == null) return
        previewLabel = null
        invalidate()
    }

    // ------------------------------------------------------------- жесты пробела

    private fun cancelPendingLongPress() {
        longPressRunnable?.let { handler.removeCallbacks(it) }
        longPressRunnable = null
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
                    cancelPendingLongPress()
                    longPressRunnable = Runnable {
                        if (!prefs.getBoolean("voice_hold", true)) return@Runnable
                        spaceConsumedByVoice = true
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        showHint("Говорите…")
                        listener?.onStartVoiceInput()
                    }.also { handler.postDelayed(it, longPressDelay()) }
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val delta = event.rawX - downX
                    if (abs(delta) > dp(CURSOR_START_DP)) {
                        cancelPendingLongPress()
                        if (spaceConsumedByVoice) {
                            // Началось распознавание, но палец поехал — гасим микрофон.
                            listener?.onStopVoiceInput()
                            spaceConsumedByVoice = false
                        }
                        moved = true
                        if (prefs.getBoolean("space_cursor", true)) {
                            val steps = (abs(delta) / dp(CURSOR_STEP_DP)).toInt()
                            if (steps != lastSteps) {
                                repeat(abs(steps - lastSteps)) {
                                    listener?.onMoveCursor(if (delta > 0) 1 else -1)
                                }
                                lastSteps = steps
                            }
                        }
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    cancelPendingLongPress()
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
                trailPath.reset()
                val location = IntArray(2)
                getLocationOnScreen(location)
                originX = location[0].toFloat()
                originY = location[1].toFloat()
                val downLabel = keyAt(event.rawX, event.rawY)
                swipeDownOnSpace = downLabel == SPACE
                if (downLabel != null) {
                    keyViews.firstOrNull { it.second == downLabel }?.first?.let { playKeyFeedback(it) }
                }
                if (effectsEnabled) {
                    effects.beginSwipe(event.rawX - originX, event.rawY - originY)
                    emitKeyEffect(event.rawX, event.rawY)
                }
            }

            MotionEvent.ACTION_MOVE -> {
                if (!prefs.getBoolean(PREF_SWIPE, true)) return false
                if (!swipeActive && !swipeDownOnSpace && keyViews.isNotEmpty()) {
                    val dx = abs(event.rawX - swipeStartX)
                    val dy = abs(event.rawY - swipeStartY)
                    val threshold = dp(SWIPE_START_DP).toFloat()
                    if (dx > threshold || dy > threshold) {
                        swipeActive = true
                        hidePreview()
                        addSwipePoint(event)
                        return true
                    }
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!swipeActive) effects.endSwipe()
            }
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!swipeActive) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> addSwipePoint(event)
            MotionEvent.ACTION_UP -> {
                addSwipePoint(event)
                finishSwipe()
                effects.endSwipe()
            }
            MotionEvent.ACTION_CANCEL -> {
                swipeActive = false
                trailPath.reset()
                effects.endSwipe()
                invalidate()
            }
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)

        if (effectsEnabled) effects.draw(canvas)

        if (swipeActive && !trailPath.isEmpty) {
            trailPaint.strokeWidth = dp(4).toFloat()
            trailPaint.color = colors.trail
            canvas.drawPath(trailPath, trailPaint)
        }

        val label = previewLabel
        if (label != null) {
            previewFill.color = withAlpha(colors.key, (Color.alpha(colors.key) * keyOpacity).toInt())
            previewStroke.color = withAlpha(colors.text, 48)
            previewStroke.strokeWidth = dp(1).toFloat()
            canvas.drawRoundRect(previewRect, keyRadiusDp.toFloat(), keyRadiusDp.toFloat(), previewFill)
            canvas.drawRoundRect(previewRect, keyRadiusDp.toFloat(), keyRadiusDp.toFloat(), previewStroke)

            previewText.color = colors.text
            previewText.textSize = dp(24).toFloat()
            val baseline = previewRect.centerY() - (previewText.descent() + previewText.ascent()) / 2f
            canvas.drawText(label, previewRect.centerX(), baseline, previewText)
        }
    }

    private fun addSwipePoint(event: MotionEvent) {
        val x = event.rawX - originX
        val y = event.rawY - originY
        if (trailPath.isEmpty) trailPath.moveTo(x, y) else trailPath.lineTo(x, y)
        if (effectsEnabled) effects.swipeTo(x, y)
        invalidate()

        val label = keyAt(event.rawX, event.rawY) ?: return
        if (label.length != 1) return
        val char = label.first().lowercaseChar()
        if (!char.isLetter()) return
        if (swipeSequence.isNotEmpty() && swipeSequence.last() == char) return
        swipeSequence.append(char)
    }

    /** Свечение ровно по центру нажатой клавиши, в координатах KeyboardView. */
    private fun emitKeyEffect(rawX: Float, rawY: Float) {
        val label = keyAt(rawX, rawY) ?: return
        val key = keyViews.firstOrNull { it.second == label }?.first ?: return
        val keyLocation = IntArray(2)
        key.getLocationOnScreen(keyLocation)
        val myLocation = IntArray(2)
        getLocationOnScreen(myLocation)
        val centerX = keyLocation[0] - myLocation[0] + key.width / 2f
        val centerY = keyLocation[1] - myLocation[1] + key.height / 2f
        val radius = maxOf(key.width, key.height) * 0.55f
        effects.keyDown(centerX, centerY, radius)
    }

    private fun finishSwipe() {
        val sequence = swipeSequence.toString()
        swipeActive = false
        swipeSequence.setLength(0)
        trailPath.reset()
        invalidate()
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

    // ------------------------------------------------------------- панель редактирования

    private fun showEditorPanel() {
        panelOpen = true
        body.removeAllViews()
        keyViews.clear()
        letterKeys.clear()

        val header = LinearLayout(ui)
        header.orientation = HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(dp(8), 0, dp(8), 0)
        val title = TextView(ui)
        title.text = "✎ Редактирование"
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        title.setTextColor(colors.text)
        header.addView(title, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        body.addView(header, LayoutParams(LayoutParams.MATCH_PARENT, dp(34)))

        fun addRow(items: List<Triple<String, String, Boolean>>) {
            val row = LinearLayout(ui)
            row.orientation = HORIZONTAL
            val params = LayoutParams(LayoutParams.MATCH_PARENT, dp(40))
            params.topMargin = dp(3)
            body.addView(row, params)
            items.forEach { (label, command, accent) ->
                val key = makeTextKey(label, special = !accent, accent = accent, sizeSp = 11.5f)
                key.isSingleLine = true
                key.ellipsize = TextUtils.TruncateAt.END
                val keyParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
                keyParams.setMargins(dp(2), 0, dp(2), 0)
                key.layoutParams = keyParams
                key.setOnClickListener {
                    if (command == "done") {
                        editorShift = false
                        rebuild()
                        showHint(null)
                    } else if (command == "toggle_shift") {
                        editorShift = !editorShift
                        showEditorPanel()
                    } else {
                        listener?.onEditorCommand(command, editorShift)
                    }
                }
                row.addView(key)
            }
        }

        addRow(
            listOf(
                Triple("Выбрать всё", "select_all", false),
                Triple("Копировать", "copy", false),
                Triple("Вырезать", "cut", false),
                Triple("Вставить", "paste", false),
            ),
        )
        addRow(
            listOf(
                Triple("В начало", "home", false),
                Triple("◀", "left", false),
                Triple("▲", "up", false),
                Triple("▼", "down", false),
                Triple("▶", "right", false),
                Triple("В конец", "end", false),
            ),
        )
        addRow(
            listOf(
                Triple(if (editorShift) "Выделение: вкл" else "Выделение", "toggle_shift", editorShift),
                Triple("⌫ Слово", "delete_word", false),
                Triple("Готово", "done", true),
            ),
        )
    }

    // ------------------------------------------------------------- панель эмодзи

    private fun showEmojiPanel() {
        panelOpen = true
        body.removeAllViews()
        keyViews.clear()
        letterKeys.clear()

        val header = panelHeader("😊 Эмодзи и каомодзи") {
            rebuild()
            showHint(null)
        }
        body.addView(header, LayoutParams(LayoutParams.MATCH_PARENT, dp(34)))

        val scroll = ScrollView(ui)
        val container = LinearLayout(ui)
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

    private fun panelHeader(title: String, onClose: () -> Unit): View {
        val header = LinearLayout(ui)
        header.orientation = HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(dp(8), 0, dp(8), 0)

        val label = TextView(ui)
        label.text = title
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        label.setTextColor(colors.text)
        header.addView(label, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        val close = textChip("Готово") { onClose() }
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        header.addView(close, LayoutParams(LayoutParams.WRAP_CONTENT, dp(28)))
        return header
    }

    private fun textChip(label: String, onClick: () -> Unit): TextView {
        val view = TextView(ui)
        view.text = label
        view.gravity = Gravity.CENTER
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        view.setTextColor(colors.accent)
        view.isClickable = true
        view.isFocusable = false
        view.setPadding(dp(8), 0, dp(8), 0)
        view.setOnClickListener { onClick() }
        return view
    }

    private fun panelCaption(text: String): TextView {
        val view = TextView(ui)
        view.text = text
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        view.setTextColor(colors.text)
        view.alpha = 0.6f
        view.setPadding(dp(10), dp(6), dp(10), dp(2))
        return view
    }

    private fun addEmojiGrid(container: LinearLayout, items: List<String>) {
        items.chunked(EMOJI_PER_ROW).forEach { chunk ->
            val row = LinearLayout(ui)
            row.orientation = HORIZONTAL
            container.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, dp(40)))
            chunk.forEach { emoji ->
                val cell = TextView(ui)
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
                row.addView(View(ui), LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            }
        }
    }

    private fun addKaomojiGrid(container: LinearLayout, items: List<String>) {
        items.chunked(2).forEach { chunk ->
            val row = LinearLayout(ui)
            row.orientation = HORIZONTAL
            container.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, dp(42)))
            chunk.forEach { kaomoji ->
                val cell = TextView(ui)
                cell.text = kaomoji
                cell.gravity = Gravity.CENTER
                cell.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                cell.setTextColor(colors.text)
                cell.setPadding(dp(4), 0, dp(4), 0)
                cell.setOnClickListener {
                    listener?.onCommit(kaomoji)
                    showHint(kaomoji)
                }
                row.addView(cell, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            }
            if (chunk.size < 2) {
                row.addView(View(ui), LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            }
        }
    }

    // ------------------------------------------------------------- панель буфера

    private fun showClipboardPanel() {
        panelOpen = true
        body.removeAllViews()
        keyViews.clear()
        letterKeys.clear()

        val header = LinearLayout(ui)
        header.orientation = HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(dp(8), 0, dp(8), 0)

        val title = TextView(ui)
        title.text = "Буфер обмена"
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        title.setTextColor(colors.text)
        header.addView(title, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        val clear = textChip("Очистить недавние") {
            clipboardStore?.clearTemporary()
            showClipboardPanel()
        }
        clear.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        header.addView(clear, LayoutParams(LayoutParams.WRAP_CONTENT, dp(28)))

        val close = textChip("Готово") {
            rebuild()
            showHint(null)
        }
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        header.addView(close, LayoutParams(LayoutParams.WRAP_CONTENT, dp(28)))
        body.addView(header, LayoutParams(LayoutParams.MATCH_PARENT, dp(34)))

        val scroll = ScrollView(ui)
        val list = LinearLayout(ui)
        list.orientation = VERTICAL
        scroll.addView(list)
        body.addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, dp(190)))

        val entries = clipboardStore?.entries().orEmpty()
        if (entries.isEmpty()) {
            val empty = TextView(ui)
            empty.text = "Пусто. Скопируйте текст — он появится здесь."
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            empty.setTextColor(colors.text)
            empty.setPadding(dp(12), dp(10), dp(12), dp(10))
            list.addView(empty)
            return
        }

        val pinned = entries.filter { it.pinned }
        val recent = entries.filterNot { it.pinned }

        if (pinned.isNotEmpty()) {
            list.addView(panelCaption("Закреплённые · долгий буфер"))
            pinned.forEach { list.addView(clipboardRow(it)) }
        }
        if (recent.isNotEmpty()) {
            list.addView(panelCaption("Недавние · удалятся после вставки"))
            recent.forEach { list.addView(clipboardRow(it)) }
        }
    }

    private fun clipboardRow(entry: ClipEntry): View {
        val row = LinearLayout(ui)
        row.orientation = HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.background = keyBackground(colors.key)
        val params = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        params.setMargins(dp(6), dp(2), dp(6), dp(2))
        row.layoutParams = params

        val text = TextView(ui)
        text.text = entry.text.replace("\n", " ")
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        text.setTextColor(colors.text)
        text.maxLines = 2
        text.ellipsize = TextUtils.TruncateAt.END
        text.setPadding(dp(12), dp(10), dp(8), dp(10))
        text.setOnClickListener {
            listener?.onCommit(entry.text)
            if (!entry.pinned) clipboardStore?.remove(entry.text)
            rebuild()
            showHint(if (entry.pinned) "Вставлено из долгого буфера" else "Вставлено и удалено")
        }
        row.addView(text, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        val pin = clipboardIcon(
            if (entry.pinned) R.drawable.ic_kb_unpin else R.drawable.ic_kb_pin,
            if (entry.pinned) "Открепить" else "Закрепить",
        ) {
            if (entry.pinned) {
                clipboardStore?.unpin(entry.text)
            } else {
                clipboardStore?.pin(entry.text)
                showHint("Сохранено в долгий буфер")
            }
            showClipboardPanel()
        }
        row.addView(pin, LayoutParams(dp(32), dp(32)))

        val trash = clipboardIcon(R.drawable.ic_kb_trash, "Удалить") {
            clipboardStore?.remove(entry.text)
            showClipboardPanel()
        }
        row.addView(trash, LayoutParams(dp(32), dp(32)))

        val more = TextView(ui)
        more.text = "⋮"
        more.gravity = Gravity.CENTER
        more.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        more.setTextColor(colors.text)
        more.isClickable = true
        more.contentDescription = "Действия с записью"
        more.setOnClickListener { showClipboardMenu(more, entry) }
        row.addView(more, LayoutParams(dp(36), dp(40)))
        return row
    }

    private fun clipboardIcon(icon: Int, description: String, onClick: () -> Unit): ImageView {
        val view = ImageView(ui)
        view.setImageResource(icon)
        view.imageTintList = ColorStateList.valueOf(colors.text)
        view.scaleType = ImageView.ScaleType.CENTER_INSIDE
        view.setPadding(dp(7), dp(7), dp(7), dp(7))
        view.contentDescription = description
        view.isClickable = true
        view.isFocusable = false
        view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        view.setOnClickListener { onClick() }
        return view
    }

    private fun showClipboardMenu(anchor: View, entry: ClipEntry) {
        val popup = PopupMenu(ui, anchor)
        if (entry.pinned) {
            popup.menu.add(0, 1, 0, "Открепить")
            popup.menu.add(0, 2, 0, "Удалить")
        } else {
            popup.menu.add(0, 1, 0, "Сохранить в долгий")
            popup.menu.add(0, 2, 0, "Вставить и оставить")
            popup.menu.add(0, 3, 0, "Удалить")
        }
        popup.menu.findItem(1)?.setIcon(
            if (entry.pinned) R.drawable.ic_kb_unpin else R.drawable.ic_kb_pin,
        )
        popup.menu.findItem(if (entry.pinned) 2 else 3)?.setIcon(R.drawable.ic_kb_trash)
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> if (entry.pinned) {
                    clipboardStore?.unpin(entry.text)
                } else {
                    clipboardStore?.pin(entry.text)
                    showHint("Сохранено в долгий буфер")
                }

                2 -> if (entry.pinned) {
                    clipboardStore?.remove(entry.text)
                } else {
                    listener?.onCommit(entry.text)
                }

                else -> clipboardStore?.remove(entry.text)
            }
            showClipboardPanel()
            true
        }
        popup.show()
    }
    fun showAssistantPanel(
        context: AssistantContext,
        localMode: Boolean = false,
        customPresetTitle: String = "Короче",
        clipboardAvailable: Boolean = false,
    ) {
        panelOpen = true
        assistantContext = context
        assistantClipboardAvailable = clipboardAvailable
        assistantLocalMode = localMode
        assistantCustomTitle = customPresetTitle
        body.removeAllViews()
        keyViews.clear()
        letterKeys.clear()
        assistantOutput.setLength(0)

        val header = LinearLayout(ui)
        header.orientation = HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(dp(8), 0, dp(4), 0)

        val titleView = TextView(ui)
        titleView.text = "✨ Помощник"
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        titleView.setTextColor(colors.text)
        header.addView(titleView, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        val modeChip = textChip(if (localMode) "Локально" else "Облако") {
            listener?.onAssistantModeToggle()
        }
        modeChip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        header.addView(modeChip, LayoutParams(LayoutParams.WRAP_CONTENT, dp(28)))

        val rolesChip = textChip("Роли") { showAssistantRoles() }
        rolesChip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        header.addView(rolesChip, LayoutParams(LayoutParams.WRAP_CONTENT, dp(28)))

        val stopChip = iconChip(R.drawable.ic_kb_stop, "Остановить генерацию") {
            listener?.onAssistantStop()
        }
        stopChip.setPadding(dp(6), dp(6), dp(6), dp(6))
        header.addView(stopChip, LayoutParams(dp(30), dp(28)))

        val closeChip = textChip("Готово") {
            listener?.onAssistantClose()
            rebuild()
            showHint(null)
        }
        closeChip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        header.addView(closeChip, LayoutParams(LayoutParams.WRAP_CONTENT, dp(28)))
        body.addView(header, LayoutParams(LayoutParams.MATCH_PARENT, dp(34)))

        val sourceBadge = TextView(ui)
        sourceBadge.text = assistantSourceBadge(context)
        sourceBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        sourceBadge.setTextColor(colors.text)
        sourceBadge.alpha = 0.75f
        sourceBadge.isSingleLine = true
        sourceBadge.ellipsize = TextUtils.TruncateAt.END
        sourceBadge.setPadding(dp(10), 0, dp(10), dp(2))
        body.addView(sourceBadge, LayoutParams(LayoutParams.MATCH_PARENT, dp(22)))

        if (clipboardAvailable && !context.fromClipboard) {
            val clipboardRow = LinearLayout(ui)
            clipboardRow.orientation = HORIZONTAL
            clipboardRow.gravity = Gravity.START or Gravity.CENTER_VERTICAL
            clipboardRow.setPadding(dp(8), 0, dp(8), 0)
            val takeClipboard = textChip("📋 Взять из буфера") {
                listener?.onAssistantUseClipboard()
            }
            takeClipboard.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            clipboardRow.addView(takeClipboard, LayoutParams(LayoutParams.WRAP_CONTENT, dp(26)))
            body.addView(clipboardRow, LayoutParams(LayoutParams.MATCH_PARENT, dp(28)))
        }

        val scroll = ScrollView(ui)
        val outputView = TextView(ui)
        outputView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        outputView.setTextColor(colors.text)
        outputView.setPadding(dp(10), dp(6), dp(10), dp(6))
        outputView.background = keyBackground(colors.key)
        scroll.addView(outputView)
        body.addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, dp(120)))
        assistantOutputView = outputView

        val statusView = TextView(ui)
        statusView.text = "Выберите действие"
        statusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        statusView.setTextColor(colors.text)
        statusView.alpha = 0.7f
        statusView.setPadding(dp(10), dp(2), dp(10), dp(2))
        body.addView(statusView, LayoutParams(LayoutParams.MATCH_PARENT, dp(20)))
        assistantStatusView = statusView

        addActionRow(
            listOf(
                "Переписать" to AssistantMode.REWRITE,
                "Продолжить" to AssistantMode.CONTINUE,
                "Перевести" to AssistantMode.TRANSLATE,
            ),
        )
        addActionRow(
            listOf(
                "Свой промпт" to AssistantMode.PROMPT,
                customPresetTitle to AssistantMode.CUSTOM,
            ),
        )
        addInsertRow()
    }

    /** «Заменить» и «Добавить» — два разных действия, без скрытой эвристики. */
    private fun addInsertRow() {
        val row = LinearLayout(ui)
        row.orientation = HORIZONTAL
        val params = LayoutParams(LayoutParams.MATCH_PARENT, dp(40))
        params.topMargin = dp(4)
        body.addView(row, params)

        val actions = if (assistantContext.fromClipboard) {
            listOf("Вставить" to false)
        } else {
            listOf("Заменить" to true, "Добавить" to false)
        }
        actions.forEach { (label, replace) ->
            val key = makeTextKey(
                label,
                special = !replace,
                accent = replace || assistantContext.fromClipboard,
                sizeSp = 12.5f,
            )
            key.isSingleLine = true
            key.ellipsize = TextUtils.TruncateAt.END
            val keyParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
            keyParams.setMargins(dp(2), 0, dp(2), 0)
            key.layoutParams = keyParams
            key.setOnClickListener { listener?.onAssistantInsert(replace) }
            row.addView(key)
        }
    }

    private fun assistantSourceBadge(context: AssistantContext): String {
        val snippet = context.text.replace("\n", " ").take(80)
        return when {
            context.fromSelection -> "📌 Выделено: ${snippet.ifBlank { "…" }}"
            context.fromClipboard -> "📋 Из буфера: ${snippet.ifBlank { "…" }}"
            context.text.isNotBlank() -> "📝 Текст поля: $snippet"
            else -> "Нет текста и пустой буфер"
        }
    }

    /** 10 ролей — прямо в body панели помощника, без AlertDialog. */
    private fun showAssistantRoles() {
        panelOpen = true
        body.removeAllViews()
        keyViews.clear()
        letterKeys.clear()

        val header = LinearLayout(ui)
        header.orientation = HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(dp(8), 0, dp(4), 0)

        val titleView = TextView(ui)
        titleView.text = "✨ Роли"
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        titleView.setTextColor(colors.text)
        header.addView(titleView, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        val back = textChip("Назад") {
            showAssistantPanel(
                assistantContext,
                assistantLocalMode,
                assistantCustomTitle,
                assistantClipboardAvailable,
            )
        }
        back.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        header.addView(back, LayoutParams(LayoutParams.WRAP_CONTENT, dp(28)))

        val close = textChip("Готово") {
            listener?.onAssistantClose()
            rebuild()
            showHint(null)
        }
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        header.addView(close, LayoutParams(LayoutParams.WRAP_CONTENT, dp(28)))
        body.addView(header, LayoutParams(LayoutParams.MATCH_PARENT, dp(34)))

        val scroll = ScrollView(ui)
        val list = LinearLayout(ui)
        list.orientation = VERTICAL
        list.setPadding(dp(6), dp(4), dp(6), dp(4))
        scroll.addView(list)
        body.addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, dp(220)))

        val roles = AiRoles.load(context)
        if (roles.isEmpty()) {
            val empty = TextView(ui)
            empty.text = "Роли не найдены в assets/ai_roles.json"
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            empty.setTextColor(colors.text)
            empty.setPadding(dp(10), dp(10), dp(10), dp(10))
            list.addView(empty)
            return
        }

        roles.forEach { role ->
            val item = LinearLayout(ui)
            item.orientation = VERTICAL
            item.background = keyBackground(colors.key)
            item.isClickable = true
            item.contentDescription = "Роль ${role.title}"
            item.setPadding(dp(12), dp(8), dp(12), dp(8))

            val roleTitle = TextView(ui)
            roleTitle.text = role.title
            roleTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            roleTitle.typeface = Typeface.create("sans-serif", Typeface.BOLD)
            roleTitle.setTextColor(colors.text)
            item.addView(roleTitle)

            val roleHint = TextView(ui)
            roleHint.text = role.instruction
            roleHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            roleHint.setTextColor(withAlpha(colors.text, 165))
            roleHint.maxLines = 2
            roleHint.ellipsize = TextUtils.TruncateAt.END
            item.addView(roleHint)

            item.setOnClickListener {
                listener?.onAssistantRole(role.title, role.instruction)
            }
            val params = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            params.setMargins(0, dp(3), 0, dp(3))
            list.addView(item, params)
        }
    }

    private fun addActionRow(actions: List<Pair<String, String>>) {
        val row = LinearLayout(ui)
        row.orientation = HORIZONTAL
        val params = LayoutParams(LayoutParams.MATCH_PARENT, dp(44))
        params.topMargin = dp(4)
        body.addView(row, params)

        actions.forEach { (label, mode) ->
            val accent = mode == AssistantMode.INSERT
            val key = makeTextKey(label, special = !accent, accent = accent, sizeSp = 12.5f)
            key.isSingleLine = true
            key.ellipsize = TextUtils.TruncateAt.END
            val keyParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
            keyParams.setMargins(dp(2), 0, dp(2), 0)
            key.layoutParams = keyParams
            key.setOnClickListener {
                if (mode == AssistantMode.INSERT) {
                    listener?.onAssistantInsert(false)
                } else {
                    listener?.onAssistantRequest(mode)
                }
            }
            if (mode == AssistantMode.CUSTOM) {
                key.setOnLongClickListener {
                    showAssistantRoles()
                    true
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

    private fun keyHeight(): Int = when (prefs.getString(PREF_HEIGHT, "normal")) {
        "compact" -> 46
        "tall" -> 58
        else -> KEY_HEIGHT_DP
    }

    private fun longPressDelay(): Long =
        (prefs.getString(PREF_LONG_PRESS, null)?.toIntOrNull() ?: 380).toLong().coerceIn(150L, 800L)

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))

    private data class Colors(
        val background: Int,
        val text: Int,
        val accent: Int,
        val onAccent: Int,
        val key: Int,
        val special: Int,
        val stroke: Int,
        val trail: Int,
    )

    private companion object {
        const val PREF_NUMBER_ROW = "number_row"
        const val PREF_HAPTICS = "haptics"
        const val PREF_HEIGHT = "keyboard_height"
        const val PREF_SOUND = "sound"
        const val PREF_SWIPE = "swipe_enabled"
        const val PREF_LONG_PRESS = "long_press_ms"
        const val PREF_PREVIEW = "key_preview"
        const val KEY_HEIGHT_DP = 52
        const val NUMBER_ROW_HEIGHT_DP = 42
        const val BAR_HEIGHT_DP = 44
        const val TOOLS_HEIGHT_DP = 38
        const val ROW_GAP_DP = 4
        const val KEY_MARGIN_DP = 1
        const val SHIFT_WEIGHT = 1.45f
        const val PREVIEW_SIZE_DP = 48
        const val VOICE_HOLD_MS = 350L
        const val REPEAT_DELAY_MS = 380L
        const val REPEAT_INTERVAL_MS = 55L
        const val CURSOR_START_DP = 20
        const val CURSOR_STEP_DP = 14
        const val SWIPE_START_DP = 24
        const val EMOJI_PER_ROW = 8
        const val DIGITS = "1234567890"
        const val DEFAULT_HINT = "Свайп по буквам, удержание пробела — голос"
        val HINT_TOKEN = Any()

        const val SPACE = "SPACE"
        const val SHIFT = "SHIFT"
        const val BACKSPACE = "BACKSPACE"
        const val ENTER = "ENTER"
        const val GLOBE = "GLOBE"
        const val SYM = "SYM"

        fun readColors(context: Context, theme: KeyTheme): Colors {
            theme.palette?.let { palette ->
                return Colors(
                    background = palette.backgroundColor,
                    text = palette.textColor,
                    accent = palette.accentColor,
                    onAccent = palette.onAccentColor,
                    key = palette.keyColor,
                    special = palette.specialKeyColor,
                    stroke = palette.keyStrokeColor,
                    trail = palette.trailColor,
                )
            }

            val themeAttrs = context.theme

            fun attr(id: Int, fallback: Int): Int {
                val value = TypedValue()
                if (!themeAttrs.resolveAttribute(id, value, true)) return fallback
                return when {
                    value.type in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT ->
                        value.data

                    value.resourceId != 0 -> context.resources.getColor(value.resourceId, themeAttrs)
                    else -> fallback
                }
            }

            val background = attr(R.attr.kbBackground, Color.LTGRAY)
            val text = attr(R.attr.kbText, Color.BLACK)
            val key = attr(R.attr.kbKey, Color.WHITE)
            return Colors(
                background = background,
                text = text,
                accent = attr(R.attr.kbAccent, Color.BLUE),
                onAccent = attr(R.attr.kbOnAccent, Color.WHITE),
                key = key,
                special = attr(R.attr.kbKeySpecial, key),
                stroke = Color.argb(36, Color.red(text), Color.green(text), Color.blue(text)),
                trail = attr(R.attr.kbTrail, Color.BLUE),
            )
        }
    }
}
