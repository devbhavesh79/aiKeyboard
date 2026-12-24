package com.langflow.keyboard.ime

import kotlin.math.abs

/** What the keys are and how touches turn into typing. No Android classes here, so all of it is covered by plain unit tests. */

enum class Kind { CHAR, SPACE, DELETE, ENTER, SHIFT, SYMBOLS, LETTERS, EMOJI, GLOBE }

class Key(val kind: Kind, val label: String = "", val hint: String? = null, val weight: Float = 1f) {
    var left = 0f; var top = 0f; var right = 0f; var bottom = 0f
    val centerX get() = (left + right) / 2
}

/** Rows of keys filling a rectangle. Every point belongs to a key: there are no dead gaps. */
class Layout(private val rows: List<List<Key>>) {
    val keys = rows.flatten()
    private var rowHeight = 1f

    fun place(width: Float, height: Float) {
        rowHeight = height / rows.size
        val widest = rows.maxOf { r -> r.sumOf { it.weight.toDouble() } }.toFloat()
        rows.forEachIndexed { i, row ->
            var x = (widest - row.sumOf { it.weight.toDouble() }.toFloat()) / 2 * width / widest
            row.forEach { k ->
                k.left = x; x += k.weight * width / widest; k.right = x
                k.top = i * rowHeight; k.bottom = k.top + rowHeight
            }
        }
    }

    /** The key at this point, or the nearest one in that row (next to A and L there is empty space). */
    fun keyAt(x: Float, y: Float): Key {
        val row = rows[(y / rowHeight).toInt().coerceIn(0, rows.lastIndex)]
        return row.firstOrNull { x >= it.left && x < it.right } ?: row.minByOrNull { abs(it.centerX - x) }!!
    }

    companion object {
        private fun chars(s: String, hints: String = "") = s.mapIndexed { i, c -> Key(Kind.CHAR, c.toString(), hints.getOrNull(i)?.toString()?.takeIf { it.isNotBlank() }) }
        private fun emoji(s: String) = s.split(" ").map { Key(Kind.CHAR, it, weight = 1.25f) }
        private fun bottom(toggle: Kind, label: String) = listOf(
            Key(toggle, label, weight = 1.3f), Key(if (toggle == Kind.LETTERS && label == "abc") Kind.SYMBOLS else Kind.EMOJI, if (label == "abc") "?123" else "☺"),
            Key(Kind.GLOBE), Key(Kind.CHAR, ","), Key(Kind.SPACE, weight = 3.4f), Key(Kind.CHAR, "."), Key(Kind.ENTER, weight = 1.3f)
        )

        fun letters() = Layout(listOf(
            chars("1234567890"),
            chars("qwertyuiop", "%\\|=[]<>{}"),
            chars("asdfghjkl", "@#₹_&-+()"),
            listOf(Key(Kind.SHIFT, weight = 1.5f)) + chars("zxcvbnm", "*\"':;!?") + Key(Kind.DELETE, weight = 1.5f),
            bottom(Kind.SYMBOLS, "?123")
        ))

        fun symbols() = Layout(listOf(
            chars("1234567890"),
            chars("@#₹_&-+()/", "  $"),
            chars("*\"':;!?=%~"),
            chars("<>[]{}|\\") + Key(Kind.DELETE, weight = 2f),
            bottom(Kind.LETTERS, "ABC")
        ))

        fun emojis() = Layout(listOf(
            emoji("😀 😂 🤣 😊 😍 😘 😎 🤔"),
            emoji("🙏 👍 👎 👌 👏 🙌 💪 🤝"),
            emoji("😢 😭 😡 😅 😴 🤗 🙄 😱"),
            emoji("❤️ 🎉 🔥 ✅ ❌ ⏰ 🎂") + Key(Kind.DELETE, weight = 1.25f),
            bottom(Kind.LETTERS, "abc")
        ))
    }
}

/**
 * Follows every finger separately, the way good phone keyboards do:
 * - the key reacts the moment it is touched;
 * - a letter is typed when the finger lifts, or as soon as the next finger lands, so fast typing keeps every letter in order;
 * - sliding to a neighbour before lifting corrects the letter;
 * - sliding on the space bar moves the cursor.
 */
class Touches(private val sink: Sink) {

    interface Sink {
        fun touched(finger: Int, key: Key)
        fun changed()
        fun type(key: Key)
        fun typeHint(key: Key)
        fun deleteDown()
        fun deleteUp()
        fun cursorStart()
        fun cursorMove(steps: Int)
    }

    private class Press(var key: Key, val startX: Float) { var done = false; var cursorSteps: Int? = null }

    private val fingers = LinkedHashMap<Int, Press>()
    var layout: Layout = Layout.letters()
        set(value) { cancel(); field = value }

    /** Width of one cursor step on the space bar. */
    var cursorStep = 30f

    fun isPressed(key: Key) = fingers.values.any { it.key === key }
    /** The letter to show large above the finger. */
    fun preview(): Key? = fingers.values.lastOrNull { !it.done && it.key.kind == Kind.CHAR }?.key

    fun down(finger: Int, x: Float, y: Float) {
        fingers.values.toList().forEach(::finish)
        val key = layout.keyAt(x, y)
        val press = Press(key, x)
        fingers[finger] = press
        sink.touched(finger, key)
        when (key.kind) {
            Kind.DELETE -> { press.done = true; sink.deleteDown() }
            Kind.SHIFT -> { press.done = true; sink.type(key) }
            else -> {}
        }
        sink.changed()
    }

    fun move(finger: Int, x: Float, y: Float) {
        val p = fingers[finger] ?: return
        if (p.done) return
        if (p.key.kind == Kind.SPACE) {
            val steps = ((x - p.startX) / cursorStep).toInt()
            if (p.cursorSteps == null) { if (steps == 0) return; p.cursorSteps = 0; sink.cursorStart() }
            if (steps != p.cursorSteps) { p.cursorSteps = steps; sink.cursorMove(steps) }
        } else if (p.key.kind == Kind.CHAR) {
            // A finger rolls a little while it presses: only change the letter when it is clearly on another key.
            val slackX = (p.key.right - p.key.left) * 0.2f
            val slackY = (p.key.bottom - p.key.top) * 0.25f
            if (x > p.key.left - slackX && x < p.key.right + slackX && y > p.key.top - slackY && y < p.key.bottom + slackY) return
            val next = layout.keyAt(x, y)
            if (next !== p.key && next.kind == Kind.CHAR) { p.key = next; sink.touched(finger, next); sink.changed() }
        }
    }

    fun up(finger: Int) {
        val p = fingers.remove(finger) ?: return
        if (p.key.kind == Kind.DELETE) sink.deleteUp()
        finish(p)
        sink.changed()
    }

    fun longPress(finger: Int, key: Key) {
        val p = fingers[finger] ?: return
        if (p.done || p.key !== key || key.hint == null) return
        p.done = true
        sink.typeHint(key)
        sink.changed()
    }

    fun cancel() {
        if (fingers.isEmpty()) return
        fingers.clear()
        sink.deleteUp()
        sink.changed()
    }

    private fun finish(p: Press) {
        if (p.done) return
        p.done = true
        if (p.cursorSteps == null) sink.type(p.key)
    }
}

/** Small typing helpers, decided from what was just typed so they need no answer from the other app. */
class TypingMemory {
    private var tail = ""
    private var lastSpace = 0L

    fun typed(text: String, now: Long) { tail = (tail + text).takeLast(4); lastSpace = if (text == " ") now else 0L }
    fun forget() { tail = ""; lastSpace = 0L }

    /** Two quick spaces after a word become a full stop. */
    fun isFullStop(now: Long): Boolean =
        lastSpace > 0 && now - lastSpace < 600 && tail.length >= 2 && tail.last() == ' ' && tail[tail.length - 2].isLetterOrDigit()

    fun startsSentence(): Boolean = tail.endsWith("\n") || Regex("[.!?] $").containsMatchIn(tail)
}
