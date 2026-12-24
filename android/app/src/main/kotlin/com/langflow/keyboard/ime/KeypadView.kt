package com.langflow.keyboard.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.langflow.keyboard.R

/** Draws all keys in one view and passes touches to [Touches]. One view is much faster than forty small ones. */
@SuppressLint("ViewConstructor")
class KeypadView(context: Context, private val listener: Listener) : View(context), Touches.Sink {

    interface Listener {
        fun onText(text: String)
        fun onDelete()
        fun onEnter()
        fun onNextKeyboard()
        fun onCursorStart()
        fun onCursorMove(steps: Int)
        /** The letter above the finger is drawn by the parent, because it may be higher than this view. */
        fun onPreviewChanged()
    }

    private enum class Shift { OFF, ONCE, LOCK }

    private val letters = Layout.letters()
    private val symbols = Layout.symbols()
    private val emojis = Layout.emojis()
    private val touches = Touches(this).also { it.layout = letters; it.cursorStep = dp(11f) }
    private var shift = Shift.OFF
    private var lastShiftTap = 0L
    var previewsAllowed = true

    private val timer = Handler(Looper.getMainLooper())
    private var repeats = 0
    private val deleteAgain = object : Runnable {
        override fun run() {
            listener.onDelete()
            repeats++
            timer.postDelayed(this, if (repeats > 12) 30L else 55L)
        }
    }
    private val longPresses = HashMap<Int, Runnable>()

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val box = RectF()
    private val icons = HashMap<Int, Drawable>()
    private val white = context.getColor(R.color.keyboard_text_primary)
    private val grey = context.getColor(R.color.keyboard_text_secondary)
    private val keyColor = context.getColor(R.color.keyboard_key_bg)
    private val sideColor = context.getColor(R.color.keyboard_toolbar_bg)
    private val pressedColor = context.getColor(R.color.keyboard_key_pressed)
    private val accent = context.getColor(R.color.primary_dark)
    private val accentPressed = context.getColor(R.color.primary)
    private val light = context.getColor(R.color.primary_light)

    init { isHapticFeedbackEnabled = true; contentDescription = context.getString(R.string.app_name) }

    // --- Size --------------------------------------------------------------------------

    override fun onMeasure(widthSpec: Int, heightSpec: Int) =
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), dp(ROW_HEIGHT * 5).toInt())

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) =
        listOf(letters, symbols, emojis).forEach { it.place(w.toFloat(), h.toFloat()) }

    // --- Touch ---------------------------------------------------------------------------

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val i = e.actionIndex
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> touches.down(e.getPointerId(i), e.getX(i), e.getY(i))
            MotionEvent.ACTION_MOVE -> for (p in 0 until e.pointerCount) touches.move(e.getPointerId(p), e.getX(p), e.getY(p))
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> { stopLongPress(e.getPointerId(i)); touches.up(e.getPointerId(i)) }
            MotionEvent.ACTION_CANCEL -> reset()
        }
        return true
    }

    fun reset() {
        longPresses.values.forEach(timer::removeCallbacks)
        longPresses.clear()
        touches.cancel()
    }

    override fun onDetachedFromWindow() { reset(); timer.removeCallbacksAndMessages(null); super.onDetachedFromWindow() }

    private fun stopLongPress(finger: Int) { longPresses.remove(finger)?.let(timer::removeCallbacks) }

    override fun touched(finger: Int, key: Key) {
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        stopLongPress(finger)
        if (key.hint != null) Runnable { touches.longPress(finger, key) }.let { longPresses[finger] = it; timer.postDelayed(it, 330) }
    }

    override fun changed() { invalidate(); listener.onPreviewChanged() }

    override fun type(key: Key) {
        when (key.kind) {
            Kind.CHAR -> { listener.onText(shown(key)); if (shift == Shift.ONCE) setShift(Shift.OFF) }
            Kind.SPACE -> listener.onText(" ")
            Kind.ENTER -> listener.onEnter()
            Kind.GLOBE -> listener.onNextKeyboard()
            Kind.SHIFT -> tapShift()
            Kind.SYMBOLS -> show(symbols)
            Kind.LETTERS -> show(letters)
            Kind.EMOJI -> show(emojis)
            Kind.DELETE -> {}
        }
    }

    override fun typeHint(key: Key) { performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); listener.onText(key.hint!!) }
    override fun deleteDown() { repeats = 0; listener.onDelete(); timer.postDelayed(deleteAgain, 350) }
    override fun deleteUp() = timer.removeCallbacks(deleteAgain)
    override fun cursorStart() { performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); listener.onCursorStart() }
    override fun cursorMove(steps: Int) = listener.onCursorMove(steps)

    private fun show(layout: Layout) { touches.layout = layout; invalidate() }
    fun showLetters() { if (touches.layout !== letters) show(letters) }

    // --- Shift -----------------------------------------------------------------------------

    private fun tapShift() {
        val now = System.currentTimeMillis()
        setShift(when {
            shift == Shift.LOCK -> Shift.OFF
            now - lastShiftTap < 350 -> Shift.LOCK
            shift == Shift.ONCE -> Shift.OFF
            else -> Shift.ONCE
        })
        lastShiftTap = now
    }

    private fun setShift(value: Shift) { if (shift != value) { shift = value; invalidate() } }

    /** Start of a sentence: next letter is a capital. Never overrides caps lock. */
    fun setAutoCapital(on: Boolean) { if (shift != Shift.LOCK) setShift(if (on) Shift.ONCE else Shift.OFF) }

    private fun shown(key: Key) =
        if (shift != Shift.OFF && touches.layout === letters && key.label.length == 1 && key.label[0] in 'a'..'z') key.label.uppercase() else key.label

    // --- Drawing ----------------------------------------------------------------------------

    override fun onDraw(canvas: Canvas) = touches.layout.keys.forEach { drawKey(canvas, it) }

    private fun drawKey(canvas: Canvas, k: Key) {
        val pressed = touches.isPressed(k)
        val emojiPage = touches.layout === emojis && k.kind == Kind.CHAR && k.label.length > 1
        fill.color = when {
            k.kind == Kind.ENTER -> if (pressed) accentPressed else accent
            pressed -> pressedColor
            emojiPage -> 0
            k.kind == Kind.CHAR || k.kind == Kind.SPACE -> keyColor
            else -> sideColor
        }
        box.set(k.left + dp(2.5f), k.top + dp(3.5f), k.right - dp(2.5f), k.bottom - dp(3.5f))
        canvas.drawRoundRect(box, dp(7f), dp(7f), fill)
        when (k.kind) {
            Kind.SHIFT -> icon(canvas, R.drawable.ic_shift, if (shift == Shift.OFF) white else light, underline = shift == Shift.LOCK)
            Kind.DELETE -> icon(canvas, R.drawable.ic_backspace, white)
            Kind.ENTER -> icon(canvas, R.drawable.ic_enter, white)
            Kind.GLOBE -> icon(canvas, R.drawable.ic_globe, grey)
            Kind.SPACE -> label(canvas, context.getString(R.string.space), 13f, grey)
            Kind.CHAR -> {
                label(canvas, shown(k), if (emojiPage) 26f else 23f, white)
                k.hint?.let { text.textSize = dp(10.5f); text.color = grey; text.typeface = Typeface.DEFAULT; canvas.drawText(it, box.right - dp(8f), box.top + dp(12f), text) }
            }
            else -> label(canvas, k.label, if (k.kind == Kind.EMOJI) 22f else 14f, white)
        }
    }

    private fun label(canvas: Canvas, value: String, size: Float, color: Int) {
        text.textSize = dp(size); text.color = color; text.typeface = Typeface.DEFAULT
        canvas.drawText(value, box.centerX(), box.centerY() - (text.ascent() + text.descent()) / 2, text)
    }

    private fun icon(canvas: Canvas, id: Int, color: Int, underline: Boolean = false) {
        val d = icons.getOrPut(id) { context.getDrawable(id)!!.mutate() }
        val half = dp(11f)
        d.setTint(color)
        d.setBounds((box.centerX() - half).toInt(), (box.centerY() - half).toInt(), (box.centerX() + half).toInt(), (box.centerY() + half).toInt())
        d.draw(canvas)
        if (underline) { fill.color = color; canvas.drawRect(box.centerX() - dp(7f), box.centerY() + dp(12f), box.centerX() + dp(7f), box.centerY() + dp(14f), fill) }
    }

    /** The large letter above the finger. (offsetY: where this view starts inside the parent.) */
    fun drawPreview(canvas: Canvas, offsetY: Float) {
        val k = touches.preview()?.takeIf { previewsAllowed && visibility == VISIBLE && touches.layout !== emojis } ?: return
        val half = maxOf((k.right - k.left) * 0.72f, dp(24f))
        val x = k.centerX.coerceIn(half + dp(2f), width - half - dp(2f))
        val bottom = offsetY + k.top + dp(2f)
        box.set(x - half, maxOf(0f, bottom - dp(56f)), x + half, bottom)
        fill.color = pressedColor
        fill.setShadowLayer(dp(5f), 0f, dp(2f), 0x80000000.toInt())
        canvas.drawRoundRect(box, dp(10f), dp(10f), fill)
        fill.clearShadowLayer()
        label(canvas, shown(k), 32f, white)
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density

    private companion object { const val ROW_HEIGHT = 53f }
}
