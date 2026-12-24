package com.langflow.keyboard.ime

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import android.widget.ScrollView
import android.widget.TextView
import com.langflow.keyboard.R
import com.langflow.keyboard.client.AssistOption
import com.langflow.keyboard.client.AssistResult

/** Shows which message is answered, what it means, and the replies. Used in the keyboard and in the "select text" window. */
class AnswerPanel(context: Context, private val listener: Listener, private val backText: Int, private val tapHint: Int) : ScrollView(context) {

    interface Listener {
        fun onOption(option: AssistOption)
        fun onPanelClosed()
        fun onRetry()
        fun onNewMessage()
    }

    /** What the user asked about, so an old message can never be mistaken for a new one. */
    class Question(val title: String, val text: String, val answer: String, val note: String?)

    private val content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(12)) }
    private var question: Question? = null

    init { addView(content) }

    /** Starts a new question; everything from an older one disappears. */
    fun ask(q: Question, loading: String) {
        question = q
        fill { addText(loading, 15f, R.color.keyboard_text_secondary) }
        scrollTo(0, 0)
    }

    fun showLoading(message: String) { question = null; fill { addText(message, 15f, R.color.keyboard_text_secondary) } }

    fun showMessage(message: String, retry: Boolean) {
        if (!retry) question = null
        fill {
            addText(message, 15f, R.color.status_amber, top = 6)
            if (retry) addButton(context.getString(R.string.try_again)) { listener.onRetry() }
        }
    }

    fun showResult(result: AssistResult, meaningLabel: String, loading: String) = fill {
        result.meaning?.let {
            addText(meaningLabel, 12f, R.color.keyboard_text_secondary, top = 6)
            addText(it, 17f, R.color.keyboard_text_primary)
        }
        result.notice?.let { addText(it, 13f, R.color.status_amber, top = 6) }
        result.options.forEachIndexed { i, option -> content.addView(card(option, i == 0, result.done)) }
        if (!result.done && result.options.size < 2) addText(loading, 14f, R.color.keyboard_text_secondary, top = 8)
        if (result.options.isNotEmpty()) addText(context.getString(tapHint), 12f, R.color.keyboard_text_secondary, top = 8)
    }

    /** Another message was copied while these answers are open. */
    fun offerNewMessage(text: String) {
        content.findViewWithTag<View>(NEW)?.let(content::removeView)
        content.addView(button(context.getString(R.string.reply_to_new, text.replace('\n', ' '))) { listener.onNewMessage() }.apply { tag = NEW }, 1)
        scrollTo(0, 0)
    }

    private fun fill(add: () -> Unit) {
        val offer = content.findViewWithTag<View>(NEW)
        content.removeAllViews()
        content.addView(TextView(context).apply {
            text = context.getString(backText)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(color(R.color.primary_light))
            setPadding(0, dp(6), dp(24), dp(8))
            onTap { listener.onPanelClosed() }
        }, LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        offer?.let { content.addView(it) }
        question?.let { q ->
            addText("${q.title}: ${q.text}", 13f, R.color.keyboard_text_secondary, maxLines = 2)
            if (q.answer.isNotEmpty()) addText(context.getString(R.string.your_answer, q.answer), 13f, R.color.keyboard_text_secondary, maxLines = 2)
            q.note?.let { addText(it, 13f, R.color.status_amber, top = 4) }
        }
        add()
    }

    /** Called when a new question starts, so an old offer does not stay. */
    fun clearOffer() { content.findViewWithTag<View>(NEW)?.let(content::removeView) }

    private fun addText(value: String, size: Float, colorId: Int, top: Int = 0, maxLines: Int = Int.MAX_VALUE) =
        content.addView(line(value, size, colorId).apply { this.maxLines = maxLines; if (maxLines < 9) ellipsize = TextUtils.TruncateAt.END },
            LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(top) })

    private fun addButton(label: String, action: () -> Unit) = content.addView(button(label, action))

    private fun button(label: String, action: () -> Unit) = line(label, 15f, R.color.white).apply {
        typeface = Typeface.DEFAULT_BOLD
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setPadding(dp(16), dp(10), dp(16), dp(10))
        background = rounded(R.color.primary_dark, R.color.keyboard_key_pressed, null)
        layoutParams = LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(6); bottomMargin = dp(8) }
        onTap(action)
    }

    private fun line(value: String, size: Float, colorId: Int) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(color(colorId))
    }

    private fun card(option: AssistOption, best: Boolean, done: Boolean) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(12), dp(9), dp(12), dp(10))
        background = rounded(R.color.keyboard_key_bg, R.color.keyboard_key_pressed, if (best) R.color.primary_light else null)
        layoutParams = LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) }
        addView(line(option.label, 12f, R.color.primary_light).apply { typeface = Typeface.DEFAULT_BOLD })
        addView(line(option.text, 16f, R.color.keyboard_text_primary))
        addView(line(option.meaning ?: context.getString(if (done) R.string.no_meaning else R.string.checking_meaning), 14f, R.color.keyboard_text_secondary))
        option.warnings.forEach { addView(line(it, 13f, R.color.status_amber)) }
        onTap { listener.onOption(option) }
    }

    private fun View.onTap(action: () -> Unit) = setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); action() }
    private fun color(id: Int) = context.getColor(id)
    private fun dp(v: Int) = (v * resources.displayMetrics.density + 0.5f).toInt()

    private fun rounded(normal: Int, pressed: Int, border: Int?): StateListDrawable {
        fun shape(c: Int) = GradientDrawable().apply {
            setColor(color(c)); cornerRadius = dp(10).toFloat()
            border?.let { setStroke(dp(1), color(it)) }
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), shape(pressed))
            addState(intArrayOf(), shape(normal))
        }
    }

    private companion object { const val NEW = "new" }
}
