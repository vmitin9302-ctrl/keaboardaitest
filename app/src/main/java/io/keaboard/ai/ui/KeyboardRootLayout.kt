package io.keaboard.ai.ui

import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ImageView
import io.keaboard.ai.R
import java.io.File

/**
 * Корневой слой клавиатуры: фото-фон, живой эффект, затемнение и поверх —
 * обычный KeyboardView. Так клавиатура остаётся LinearLayout, а фон живёт
 * в отдельном FrameLayout и не ломает раскладку.
 */
@SuppressLint("ViewConstructor")
class KeyboardRootLayout(
    context: Context,
    private val theme: KeyTheme,
) : FrameLayout(context) {

    private val backgroundImage = ImageView(context)
    private val liveBackground = LiveBackgroundView(context)
    private val dimView = View(context)
    private var content: View? = null

    private val palette = theme.palette
    private val effect = ThemeResolver.liveEffect(context, theme)
    private val dimAlpha = ThemeResolver.dimAlpha(context, theme)

    init {
        setBackgroundColor(palette?.backgroundColor ?: themeBackgroundColor(context, theme))

        backgroundImage.scaleType = ImageView.ScaleType.CENTER_CROP
        backgroundImage.isClickable = false
        backgroundImage.isFocusable = false
        addView(backgroundImage, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        liveBackground.visibility = View.GONE
        liveBackground.isClickable = false
        liveBackground.isFocusable = false
        addView(liveBackground, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        dimView.setBackgroundColor(Color.BLACK)
        dimView.alpha = dimAlpha
        dimView.isClickable = false
        dimView.isFocusable = false
        addView(dimView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        loadBackground()
        liveBackground.setEffect(
            effect,
            palette?.accentColor ?: Color.WHITE,
            palette?.trailColor ?: Color.WHITE,
        )
        liveBackground.visibility = if (effect == LiveEffect.NONE) View.GONE else View.VISIBLE

        // Android 15 рисует IME edge-to-edge: нижняя навигационная панель может
        // перекрыть ряд клавиш. Оставляем под неё место, если она реально видна.
        setOnApplyWindowInsetsListener { _, insets ->
            applyBottomInset(insets)
            insets
        }
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        applyBottomInset(insets)
        return super.onApplyWindowInsets(insets)
    }

    private fun applyBottomInset(insets: WindowInsets) {
        var bottom = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            insets.getInsets(WindowInsets.Type.navigationBars()).bottom
        } else {
            @Suppress("DEPRECATION")
            insets.systemWindowInsetBottom
        }
        // На Android 15 IME иногда не получает navigationBars(): страхуемся
        // высотой трёхкнопочной навигации, чтобы нижний ряд не уезжал под неё.
        if (bottom == 0 && Build.VERSION.SDK_INT >= 35) {
            val id = resources.getIdentifier("navigation_bar_height", "dimen", "android")
            if (id != 0) bottom = resources.getDimensionPixelSize(id)
        }
        if (bottom != paddingBottom) {
            setPadding(0, 0, 0, bottom)
            requestLayout()
        }
    }

    fun setContent(view: View) {
        content = view
        addView(view, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    fun pauseLive() {
        liveBackground.pause()
        stopAnimatedBackground()
    }

    fun resumeLive() {
        if (effect != LiveEffect.NONE) liveBackground.resume()
        startAnimatedBackground()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val child = content
        if (child == null) {
            setMeasuredDimension(
                resolveSize(suggestedMinimumWidth, widthMeasureSpec),
                resolveSize(suggestedMinimumHeight, heightMeasureSpec),
            )
            return
        }
        measureChild(child, widthMeasureSpec, heightMeasureSpec)
        val width = resolveSize(child.measuredWidth, widthMeasureSpec)
        val height = child.measuredHeight + paddingTop + paddingBottom
        setMeasuredDimension(width, height)

        for (index in 0 until childCount) {
            val view = getChildAt(index)
            if (view !== child) {
                view.measure(
                    MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
                )
            }
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val width = right - left
        val height = bottom - top
        val child = content
        for (index in 0 until childCount) {
            val view = getChildAt(index)
            if (view === child) {
                view.layout(0, paddingTop, width, paddingTop + view.measuredHeight)
            } else {
                view.layout(0, 0, width, height)
            }
        }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == View.VISIBLE) {
            resumeLive()
        } else {
            pauseLive()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        resumeLive()
    }

    override fun onDetachedFromWindow() {
        pauseLive()
        super.onDetachedFromWindow()
    }

    private fun loadBackground() {
        val resourceId = theme.bgResId
        if (resourceId != 0) {
            backgroundImage.setImageBitmap(decodeResource(resourceId))
            backgroundImage.visibility = View.VISIBLE
            return
        }

        val path = theme.customBackgroundPath
        if (path.isNullOrBlank()) {
            backgroundImage.visibility = View.GONE
            return
        }
        backgroundImage.visibility = View.VISIBLE
        loadCustom(path, theme.customBackgroundAnimated)
    }

    private fun loadCustom(path: String, animated: Boolean) {
        backgroundImage.setImageDrawable(null)
        Thread {
            val drawable = if (animated && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                AnimatedBackground.decode(path, resources)
            } else {
                decodeFile(path)?.let { bitmap -> BitmapDrawable(resources, bitmap) }
            }
            post {
                if (theme.customBackgroundPath != path) return@post
                backgroundImage.setImageDrawable(drawable)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && isShown) {
                    AnimatedBackground.start(drawable)
                }
            }
        }.apply {
            isDaemon = true
            name = "keaboard-bg-decode"
        }.start()
    }

    private fun decodeResource(resourceId: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeResource(resources, resourceId, bounds)
        val sample = sampleSize(bounds.outWidth)
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.RGB_565
            inSampleSize = sample
        }
        return BitmapFactory.decodeResource(resources, resourceId, options)
    }

    private fun decodeFile(path: String): Bitmap? {
        val file = File(path)
        if (!file.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        val sample = sampleSize(bounds.outWidth)
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.RGB_565
            inSampleSize = sample
        }
        return BitmapFactory.decodeFile(path, options)
    }

    private fun sampleSize(sourceWidth: Int): Int {
        var sample = 1
        if (sourceWidth <= 0) return sample
        while (sourceWidth / sample > MAX_WIDTH) sample *= 2
        return sample
    }

    private fun startAnimatedBackground() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            AnimatedBackground.start(backgroundImage.drawable)
        }
    }

    private fun stopAnimatedBackground() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            AnimatedBackground.stop(backgroundImage.drawable)
        }
    }

    private fun themeBackgroundColor(context: Context, theme: KeyTheme): Int {
        val wrapper = ContextThemeWrapper(context, theme.styleRes)
        val value = TypedValue()
        if (wrapper.theme.resolveAttribute(R.attr.kbBackground, value, true)) {
            if (value.type in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT) {
                return value.data
            }
            if (value.resourceId != 0) {
                return wrapper.resources.getColor(value.resourceId, wrapper.theme)
            }
        }
        return if (theme.dark) 0xFF1D1E21.toInt() else 0xFFF1F2F4.toInt()
    }

    private companion object {
        const val MAX_WIDTH = 1080
    }
}

/** Работа с AnimatedImageDrawable вынесена в отдельный класс: на API 26–27 его нет. */
@TargetApi(Build.VERSION_CODES.P)
private object AnimatedBackground {

    fun decode(path: String, resources: android.content.res.Resources): Drawable? = try {
        val file = File(path)
        if (!file.isFile) null
        else android.graphics.ImageDecoder.decodeDrawable(
            android.graphics.ImageDecoder.createSource(file),
        )
    } catch (e: Exception) {
        BitmapFactory.decodeFile(path)?.let { bitmap -> BitmapDrawable(resources, bitmap) }
    }

    fun start(drawable: Drawable?) {
        (drawable as? AnimatedImageDrawable)?.start()
    }

    fun stop(drawable: Drawable?) {
        (drawable as? AnimatedImageDrawable)?.stop()
    }
}
