package com.langflow.keyboard.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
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

    interface Listener : KeypadView.Listener {
        override fun onPreviewChanged() {}
        fun onReply()
        fun onImprove()
        fun onUndo()
        fun onVoice()
        fun onSettings()
        fun onOption(option: AssistOption)
        fun onPanelClosed()
        fun onRetry()
        fun onWord(word: String)
    }

    private val bar = LinearLayout(context)
    private val words = LinearLayout(context)
    /** Typing goes straight to the keyboard service; only the letter above the finger is handled here. */
    private val keys = KeypadView(context, object : KeypadView.Listener by listener {
        override fun onPreviewChanged() = invalidate()
    })
    private val panelContent = LinearLayout(context).apply { orientation = VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(12)) }
    private val panel = ScrollView(context).apply { addView(panelContent); visibility = GONE }

    private val wordViews = List(3) { i ->
        TextView(context).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            textSize = 17f
            if (i == 1) typeface = Typeface.DEFAULT_BOLD
            setTextColor(color(if (i == 1) R.color.keyboard_text_primary else R.color.keyboard_text_secondary))
            onTap { if (text.isNotEmpty()) listener.onWord(text.toString()) }
            words.addView(this, LayoutParams(0, MATCH_PARENT, 1f))
        }
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(color(R.color.keyboard_bg))
        addView(bar, LayoutParams(MATCH_PARENT, dp(46)))
        addView(words, LayoutParams(MATCH_PARENT, dp(38)))
        val body = FrameLayout(context)
        body.setPadding(0, dp(2), 0, dp(6))
        body.addView(keys, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        body.addView(panel, FrameLayout.LayoutParams(MATCH_PARENT, dp(PANEL_HEIGHT)))
        addView(body, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        words.visibility = GONE
        buildBar()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        keys.drawPreview(canvas, ((keys.parent as View).top + keys.top).toFloat())
    }

    fun setAutoCapital(on: Boolean) = keys.setAutoCapital(on)

    /** A new text field was opened. */
    fun startTyping() { keys.reset(); keys.showLetters() }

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
        keys.previewsAllowed = !secure
        bar.visibility = if (secure) GONE else VISIBLE
    }

    // --- On-device word suggestions --------------------------------------------

    /** The strip keeps its place while typing, so the keys never jump under the fingers. */
    fun setSuggestions(on: Boolean) { words.visibility = if (on) VISIBLE else GONE; showWords(emptyList()) }

    /** Best word in the middle, as on other keyboards. */
    fun showWords(list: List<String>) {
        listOf(1, 0, 2).forEachIndexed { n, place -> wordViews[place].text = list.getOrElse(n) { "" } }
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
        keys.reset()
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
        const val PANEL_HEIGHT = 330
    }
}
