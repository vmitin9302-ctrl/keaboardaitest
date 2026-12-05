package com.vmitin.keaboard.settings

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.vmitin.keaboard.clipboard.ClipboardStore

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

        root.addView(section("Дальше"))
        root.addView(caption("• локальная LLM (llama.cpp, GGUF)\n• внешние API: OpenRouter / OpenAI-совместимые\n• автокоррекция и свайп-ввод\n• темы, эмодзи, переводчик"))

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
