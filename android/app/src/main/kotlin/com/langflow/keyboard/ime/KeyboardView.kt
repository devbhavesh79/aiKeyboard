package com.langflow.keyboard.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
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

    interface Listener : KeypadView.Listener, AnswerPanel.Listener {
        override fun onPreviewChanged() {}
        fun onReply()
        fun onImprove()
        fun onUndo()
        fun onVoice()
        fun onSettings()
        fun onChip()
        fun onWord(word: String)
    }

    private val bar = LinearLayout(context)
    private val words = LinearLayout(context)
    /** Typing goes straight to the keyboard service; only the letter above the finger is handled here. */
    private val keys = KeypadView(context, object : KeypadView.Listener by listener {
        override fun onPreviewChanged() = invalidate()
    })
    private val panel = AnswerPanel(context, listener, R.string.back_to_keys, R.string.tap_to_insert).apply { visibility = GONE }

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

    /** "Reply to: ..." after a message was copied; it takes the place of the words until the user types. */
    private val chip = TextView(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        textSize = 15f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(color(R.color.primary_light))
        setPadding(dp(14), 0, dp(14), 0)
        visibility = GONE
        onTap { listener.onChip() }
        words.addView(this, LayoutParams(MATCH_PARENT, MATCH_PARENT))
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

    fun showChip(text: String?) {
        chip.text = text.orEmpty()
        chip.visibility = if (text == null) GONE else VISIBLE
        wordViews.forEach { it.visibility = if (text == null) VISIBLE else GONE }
    }

    /** Best word in the middle, as on other keyboards. */
    fun showWords(list: List<String>) {
        showChip(null)
        listOf(1, 0, 2).forEachIndexed { n, place -> wordViews[place].text = list.getOrElse(n) { "" } }
    }

    // --- Results panel -----------------------------------------------------------

    fun ask(q: AnswerPanel.Question, loading: String) { panel.clearOffer(); panel.ask(q, loading); openPanel() }
    fun showLoading(message: String) { panel.showLoading(message); openPanel() }
    fun showMessage(message: String, retry: Boolean) { panel.showMessage(message, retry); openPanel() }
    fun showResult(result: AssistResult, meaningLabel: String, loading: String) { panel.showResult(result, meaningLabel, loading); openPanel() }
    fun offerNewMessage(text: String) = panel.offerNewMessage(text)

    fun isPanelOpen() = panel.visibility == VISIBLE

    fun closePanel() {
        panel.clearOffer()
        panel.visibility = GONE
        keys.visibility = VISIBLE
    }

    private fun openPanel() {
        if (isPanelOpen()) return
        keys.reset()
        keys.visibility = GONE
        panel.visibility = VISIBLE
        panel.scrollTo(0, 0)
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
