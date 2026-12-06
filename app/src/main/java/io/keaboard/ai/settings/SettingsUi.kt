package io.keaboard.ai.settings

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

/** Общая палитра и мелкие View-хелперы для экранов настроек. */
data class UiColors(
    val dark: Boolean,
    val text: Int,
    val secondary: Int,
    val accent: Int,
    val onAccent: Int,
    val card: Int,
    val window: Int,
    val divider: Int,
    val success: Int,
    val error: Int,
)

object SettingsUi {

    fun colors(context: Context): UiColors {
        val dark = (context.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        return if (dark) {
            UiColors(
                dark = true,
                text = 0xFFECEDEF.toInt(),
                secondary = 0xFF9AA0A6.toInt(),
                accent = 0xFF5B8CFF.toInt(),
                onAccent = 0xFF101114.toInt(),
                card = 0xFF1E1F22.toInt(),
                window = 0xFF121316.toInt(),
                divider = 0xFF2C2E33.toInt(),
                success = 0xFF81C995.toInt(),
                error = 0xFFF28B82.toInt(),
            )
        } else {
            UiColors(
                dark = false,
                text = 0xFF1B1C1E.toInt(),
                secondary = 0xFF6B7076.toInt(),
                accent = 0xFF2B6EF3.toInt(),
                onAccent = 0xFFFFFFFF.toInt(),
                card = 0xFFFFFFFF.toInt(),
                window = 0xFFF4F5F7.toInt(),
                divider = 0xFFE6E8EB.toInt(),
                success = 0xFF188038.toInt(),
                error = 0xFFD93025.toInt(),
            )
        }
    }

    fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    /** Оставляет место под системную навигацию, чтобы низ экранов не обрезался. */
    fun applyNavigationInsets(context: Context, view: View) {
        val baseBottom = view.paddingBottom
        view.setOnApplyWindowInsetsListener { target, insets ->
            val navBottom = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsets(WindowInsets.Type.navigationBars()).bottom
            } else {
                @Suppress("DEPRECATION")
                insets.systemWindowInsetBottom
            }
            val wanted = baseBottom + navBottom
            if (target.paddingBottom != wanted) {
                target.setPadding(
                    target.paddingLeft,
                    target.paddingTop,
                    target.paddingRight,
                    wanted,
                )
                target.requestLayout()
            }
            insets
        }
    }

    fun cardBackground(context: Context, colors: UiColors): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = dp(context, 12).toFloat()
            setColor(colors.card)
            setStroke(dp(context, 1), colors.divider)
        }

    fun card(context: Context, colors: UiColors, title: String? = null): LinearLayout {
        val card = LinearLayout(context)
        card.orientation = LinearLayout.VERTICAL
        card.background = cardBackground(context, colors)
        card.setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12))
        if (!title.isNullOrBlank()) {
            val header = TextView(context)
            header.text = title
            header.textSize = 15f
            header.typeface = Typeface.create("sans-serif", Typeface.BOLD)
            header.setTextColor(colors.accent)
            header.setPadding(0, 0, 0, dp(context, 6))
            card.addView(header)
        }
        return card
    }

    fun title(context: Context, text: String, colors: UiColors): TextView =
        TextView(context).apply {
            this.text = text
            textSize = 24f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(colors.text)
            setPadding(0, 0, 0, dp(context, 6))
        }

    fun caption(context: Context, text: String, colors: UiColors): TextView =
        TextView(context).apply {
            this.text = text
            textSize = 13f
            setTextColor(colors.secondary)
            setPadding(0, dp(context, 4), 0, dp(context, 4))
        }

    fun rowTitle(context: Context, text: String, colors: UiColors): TextView =
        TextView(context).apply {
            this.text = text
            textSize = 15f
            setTextColor(colors.text)
            setPadding(0, dp(context, 8), 0, dp(context, 8))
        }

    fun switchRow(
        context: Context,
        title: String,
        checked: Boolean,
        colors: UiColors,
        onChange: (Boolean) -> Unit,
    ): Switch = Switch(context).apply {
        text = title
        textSize = 15f
        setTextColor(colors.text)
        isChecked = checked
        setPadding(0, dp(context, 7), 0, dp(context, 7))
        buttonTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(colors.accent, colors.secondary),
        )
        setOnCheckedChangeListener { _, value -> onChange(value) }
    }

    fun button(
        context: Context,
        text: String,
        colors: UiColors,
        onClick: () -> Unit,
    ): Button = Button(context).apply {
        this.text = text
        isAllCaps = false
        textSize = 14f
        setTextColor(colors.accent)
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        setPadding(dp(context, 12), dp(context, 8), dp(context, 12), dp(context, 8))
        minHeight = dp(context, 42)
        backgroundTintList = null
        background = RippleDrawable(
            ColorStateList.valueOf(Color.argb(40, Color.red(colors.accent), Color.green(colors.accent), Color.blue(colors.accent))),
            GradientDrawable().apply {
                cornerRadius = dp(context, 10).toFloat()
                setColor(if (colors.dark) 0xFF26282D.toInt() else 0xFFF1F3F6.toInt())
                setStroke(dp(context, 1), colors.divider)
            },
            null,
        )
        stateListAnimator = null
        setOnClickListener { onClick() }
    }

    fun addRow(card: LinearLayout, view: android.view.View, context: Context, colors: UiColors) {
        if (card.childCount > 0) {
            val divider = android.view.View(context)
            divider.setBackgroundColor(colors.divider)
            val params = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(context, 1))
            params.topMargin = dp(context, 2)
            params.bottomMargin = dp(context, 2)
            card.addView(divider, params)
        }
        card.addView(
            view,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
    }
}
