package com.langflow.keyboard.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.langflow.keyboard.R
import com.langflow.keyboard.client.AssistOption
import com.langflow.keyboard.client.AssistResult

/**
 * The keyboard. A bar with the AI actions sits above the keys; meanings and options
 * replace the keys while they are shown, so there is room to read them.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility", "SetTextI18n")
class KeyboardView(context: Context, private val listener: Listener) : LinearLayout(context) {

    interface Listener {
        fun onText(text: String)
        fun onDelete()
        fun onEnter()
        fun onReply()
        fun onImprove()
        fun onUndo()
        fun onVoice()
        fun onSettings()
        fun onNextKeyboard()
        fun onOption(option: AssistOption)
        fun onPanelClosed()
        fun onRetry()
        fun onWord(word: String)
    }

    private enum class Shift { OFF, ONCE, LOCK }

    private var shift = Shift.OFF
    private var lastShiftTap = 0L
    private var symbols = false
    private var shiftView: ImageButton? = null

    private val bar = LinearLayout(context)
    private val words = LinearLayout(context)
    private val keys = LinearLayout(context).apply { orientation = VERTICAL; setPadding(dp(2), dp(4), dp(2), dp(6)) }
    private val panelContent = LinearLayout(context).apply { orientation = VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(12)) }
    private val panel = ScrollView(context).apply { addView(panelContent); visibility = GONE }
    private val letterKeys = mutableListOf<TextView>()

    private val repeat = Handler(Looper.getMainLooper())
    private val deleteAgain = object : Runnable {
        override fun run() { listener.onDelete(); repeat.postDelayed(this, 55) }
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(color(R.color.keyboard_bg))
        addView(bar, LayoutParams(MATCH_PARENT, dp(48)))
        addView(words, LayoutParams(MATCH_PARENT, dp(40)))
        val body = FrameLayout(context)
        body.addView(keys, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        body.addView(panel, FrameLayout.LayoutParams(MATCH_PARENT, dp(PANEL_HEIGHT)))
        addView(body, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        words.visibility = GONE
        buildBar()
        buildKeys()
    }

    override fun onDetachedFromWindow() {
        repeat.removeCallbacks(deleteAgain)
        super.onDetachedFromWindow()
    }

    // --- Top bar ---------------------------------------------------------------

    private fun buildBar() {
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(dp(6), 0, dp(6), 0)
        bar.addView(barButton(context.getString(R.string.action_reply), true) { listener.onReply() })
        bar.addView(barButton(context.getString(R.string.action_improve), true) { listener.onImprove() })
        bar.addView(barButton(context.getString(R.string.action_undo), false) { listener.onUndo() })
        bar.addView(View(context), LayoutParams(0, 1, 1f))
        bar.addView(icon(R.drawable.ic_mic, R.string.action_voice, null) { listener.onVoice() }, LayoutParams(dp(44), MATCH_PARENT))
        bar.addView(icon(R.drawable.ic_settings, R.string.action_settings, null) { listener.onSettings() }, LayoutParams(dp(44), MATCH_PARENT))
    }

    private fun barButton(label: String, main: Boolean, action: () -> Unit) = TextView(context).apply {
        text = label
        textSize = 14f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setTextColor(color(R.color.keyboard_text_primary))
        setPadding(dp(14), 0, dp(14), 0)
        background = rounded(if (main) R.color.primary_dark else R.color.keyboard_key_bg, R.color.keyboard_key_pressed, 8)
        layoutParams = LayoutParams(WRAP_CONTENT, dp(36)).apply { rightMargin = dp(6) }
        onTap(action)
    }

    /** In password, PIN and OTP fields the AI bar disappears completely. */
    fun setSecure(secure: Boolean) {
        closePanel()
        bar.visibility = if (secure) GONE else VISIBLE
        showWords(emptyList())
    }

    // --- On-device word suggestions --------------------------------------------

    fun showWords(list: List<String>) {
        words.removeAllViews()
        words.visibility = if (list.isEmpty()) GONE else VISIBLE
        list.forEach { w ->
            words.addView(TextView(context).apply {
                text = w
                textSize = 18f
                gravity = Gravity.CENTER
                setTextColor(color(R.color.keyboard_text_primary))
                onTap { listener.onWord(w) }
            }, LayoutParams(0, MATCH_PARENT, 1f))
        }
    }

    // --- Results panel -----------------------------------------------------------

    fun showLoading(message: String) = showPanel { addText(message, 15f, R.color.keyboard_text_secondary) }

    fun showMessage(message: String, retry: Boolean) = showPanel {
        addText(message, 15f, R.color.status_amber)
        if (retry) panelContent.addView(barButton(context.getString(R.string.try_again), true) { listener.onRetry() }.apply {
            (layoutParams as LayoutParams).topMargin = dp(10)
        })
    }

    fun showResult(result: AssistResult, meaningLabel: String) = showPanel {
        result.meaning?.let {
            addText(meaningLabel, 12f, R.color.keyboard_text_secondary)
            addText(it, 16f, R.color.keyboard_text_primary)
        }
        result.notice?.let { addText(it, 13f, R.color.status_amber, top = 6) }
        result.options.forEachIndexed { i, option -> panelContent.addView(card(option, i == 0)) }
        if (result.options.isNotEmpty()) addText(context.getString(R.string.tap_to_insert), 12f, R.color.keyboard_text_secondary, top = 8)
    }

    fun isPanelOpen() = panel.visibility == VISIBLE

    fun closePanel() {
        panel.visibility = GONE
        keys.visibility = VISIBLE
    }

    private fun showPanel(fill: () -> Unit) {
        panelContent.removeAllViews()
        panelContent.addView(TextView(context).apply {
            text = context.getString(R.string.back_to_keys)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(color(R.color.primary_light))
            setPadding(0, dp(6), dp(24), dp(10))
            onTap { closePanel(); listener.onPanelClosed() }
        }, LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        fill()
        keys.visibility = GONE
        panel.visibility = VISIBLE
        panel.scrollTo(0, 0)
    }

    private fun addText(value: String, size: Float, colorId: Int, top: Int = 0) {
        panelContent.addView(line(value, size, colorId), LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(top) })
    }

    private fun line(value: String, size: Float, colorId: Int) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(color(colorId))
    }

    private fun card(option: AssistOption, best: Boolean) = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding(dp(12), dp(9), dp(12), dp(10))
        background = rounded(R.color.keyboard_key_bg, R.color.keyboard_key_pressed, 10, if (best) R.color.primary_light else null)
        layoutParams = LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) }
        addView(line(option.label, 12f, R.color.primary_light).apply { typeface = Typeface.DEFAULT_BOLD })
        addView(line(option.text, 16f, R.color.keyboard_text_primary))
        addView(line(option.meaning ?: context.getString(R.string.no_meaning), 14f, R.color.keyboard_text_secondary))
        option.warnings.forEach { addView(line(it, 13f, R.color.status_amber)) }
        onTap { listener.onOption(option) }
    }

    // --- Keys --------------------------------------------------------------------

    private fun buildKeys() {
        keys.removeAllViews()
        letterKeys.clear()
        row("1234567890".map { it.toString() })
        if (symbols) {
            row(listOf("@", "#", "₹", "%", "&", "-", "+", "(", ")", "/"))
            row(listOf("*", "\"", "'", ":", ";", "!", "?", "=", "_", "~"))
            row(listOf("<", ">", "[", "]", "{", "}", "|", "\\", "$"), end = deleteKey())
        } else {
            row("qwertyuiop".map { it.toString() })
            row("asdfghjkl".map { it.toString() }, side = 16)
            row("zxcvbnm".map { it.toString() }, start = shiftKey(), end = deleteKey())
        }
        bottomRow()
        updateLetters()
    }

    private fun newRow(side: Int = 0) = LinearLayout(context).apply {
        setPadding(dp(side), 0, dp(side), 0)
        keys.addView(this, LayoutParams(MATCH_PARENT, dp(KEY_HEIGHT)))
    }

    private fun LinearLayout.key(view: View, weight: Float) = addView(view, LayoutParams(0, MATCH_PARENT, weight).apply { setMargins(dp(2), dp(3), dp(2), dp(3)) })

    private fun row(labels: List<String>, side: Int = 0, start: View? = null, end: View? = null) = newRow(side).apply {
        start?.let { key(it, 1.4f) }
        labels.forEach { l -> key(textKey(l).also { if (l[0].isLetter()) letterKeys += it }, 1f) }
        end?.let { key(it, 1.4f) }
    }

    private fun bottomRow() = newRow().apply {
        key(textKey(if (symbols) "ABC" else "?123", 14f) { symbols = !symbols; buildKeys() }, 1.4f)
        key(icon(R.drawable.ic_globe, R.string.next_keyboard, R.color.keyboard_key_bg) { listener.onNextKeyboard() }, 1.1f)
        key(textKey(","), 0.9f)
        key(textKey(context.getString(R.string.space), 13f) { listener.onText(" ") }, 4f)
        key(textKey("."), 0.9f)
        key(icon(R.drawable.ic_enter, R.string.enter, R.color.primary_dark) { listener.onEnter() }, 1.4f)
    }

    private fun textKey(label: String, size: Float = 20f, action: (() -> Unit)? = null) = TextView(context).apply {
        text = label
        textSize = size
        gravity = Gravity.CENTER
        setTextColor(color(R.color.keyboard_text_primary))
        background = rounded(R.color.keyboard_key_bg, R.color.keyboard_key_pressed, 6)
        onTap(action ?: {
            listener.onText(text.toString())
            if (shift == Shift.ONCE) { shift = Shift.OFF; updateLetters() }
        })
    }

    private fun shiftKey() = icon(R.drawable.ic_shift, R.string.shift, R.color.keyboard_key_bg) {
        val now = System.currentTimeMillis()
        shift = when {
            shift == Shift.LOCK -> Shift.OFF
            now - lastShiftTap < 400 -> Shift.LOCK
            shift == Shift.ONCE -> Shift.OFF
            else -> Shift.ONCE
        }
        lastShiftTap = now
        updateLetters()
    }.also { shiftView = it }

    /** Relabels the keys instead of rebuilding them, so fast typing never hits a key that is being replaced. */
    private fun updateLetters() {
        letterKeys.forEach { it.text = if (shift == Shift.OFF) it.text.toString().lowercase() else it.text.toString().uppercase() }
        shiftView?.setColorFilter(color(if (shift == Shift.OFF) R.color.keyboard_text_primary else if (shift == Shift.ONCE) R.color.primary_light else R.color.status_amber))
    }

    private fun deleteKey() = icon(R.drawable.ic_backspace, R.string.delete, R.color.keyboard_key_bg) {}.apply {
        setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { v.isPressed = true; tick(v); listener.onDelete(); repeat.postDelayed(deleteAgain, 380) }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { v.isPressed = false; repeat.removeCallbacks(deleteAgain) }
            }
            true
        }
    }

    private fun icon(image: Int, description: Int, back: Int?, action: () -> Unit) = ImageButton(context).apply {
        setImageResource(image)
        contentDescription = context.getString(description)
        background = back?.let { rounded(it, R.color.keyboard_key_pressed, 6) }
        onTap(action)
    }

    // --- Helpers -------------------------------------------------------------------

    private fun View.onTap(action: () -> Unit) = setOnClickListener { tick(it); action() }
    private fun tick(v: View) { v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP) }
    private fun color(id: Int) = context.getColor(id)
    private fun dp(v: Int) = (v * resources.displayMetrics.density + 0.5f).toInt()

    private fun rounded(normal: Int, pressed: Int, radius: Int, border: Int? = null): StateListDrawable {
        fun shape(c: Int) = GradientDrawable().apply {
            setColor(color(c)); cornerRadius = dp(radius).toFloat()
            border?.let { setStroke(dp(1), color(it)) }
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), shape(pressed))
            addState(intArrayOf(), shape(normal))
        }
    }

    private companion object {
        const val KEY_HEIGHT = 50
        const val PANEL_HEIGHT = 330
    }
}
