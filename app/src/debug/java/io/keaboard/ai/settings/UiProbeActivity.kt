package io.keaboard.ai.settings

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** Debug-only экран для проверки IME на эмуляторе. */
class UiProbeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(24, 24, 24, 24)
        val title = TextView(this)
        title.text = "UI probe: клавиатура"
        title.textSize = 22f
        title.gravity = Gravity.START
        root.addView(title)
        val edit = EditText(this)
        edit.hint = "Наберите текст здесь"
        edit.setText("Проверка ввода: ")
        edit.setSelection(edit.text.length)
        edit.textSize = 18f
        root.addView(edit)
        setContentView(root)
        edit.requestFocus()
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
    }
}
