package com.langflow.keyboard

import com.langflow.keyboard.ime.Key
import com.langflow.keyboard.ime.Kind
import com.langflow.keyboard.ime.Layout
import com.langflow.keyboard.ime.Touches
import com.langflow.keyboard.ime.TypingMemory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeypadTest {
    private val out = StringBuilder()
    private val cursor = mutableListOf<Int>()
    private val sink = object : Touches.Sink {
        override fun touched(finger: Int, key: Key) {}
        override fun changed() {}
        override fun type(key: Key) { out.append(when (key.kind) { Kind.CHAR -> key.label; Kind.SPACE -> " "; else -> "<${key.kind}>" }) }
        override fun typeHint(key: Key) { out.append(key.hint) }
        override fun deleteDown() { out.append("<del>") }
        override fun deleteUp() { out.append("<stop>") }
        override fun cursorStart() { cursor.clear() }
        override fun cursorMove(steps: Int) { cursor += steps }
    }
    private val layout = Layout.letters().apply { place(1000f, 500f) }
    private val touches = Touches(sink).also { it.layout = layout }
    private fun key(c: String) = layout.keys.first { it.kind == Kind.CHAR && it.label == c }
    private fun kind(k: Kind) = layout.keys.first { it.kind == k }
    private fun down(finger: Int, k: Key) = touches.down(finger, k.centerX, (k.top + k.bottom) / 2)

    @Test fun everyPointTypesSomething() {
        for (page in listOf(Layout.letters(), Layout.symbols(), Layout.emojis())) {
            page.place(1080f, 700f)
            var x = -5f
            while (x < 1090f) { var y = -5f; while (y < 710f) { page.keyAt(x, y); y += 3f }; x += 3f }
            page.keys.forEach { k -> assertTrue(k.right - k.left > 60f && k.left >= -0.5f && k.right <= 1080.5f) }
        }
        assertEquals("a", layout.keyAt(2f, 250f).label)
        assertEquals("l", layout.keyAt(998f, 250f).label)
    }

    @Test fun fastTypingWithTwoThumbsKeepsEveryLetterInOrder() {
        down(0, key("h")); down(1, key("e")); touches.up(0); down(0, key("l")); touches.up(1); touches.up(0)
        down(0, key("l")); down(1, key("o")); touches.up(1); touches.up(0)
        assertEquals("hello", out.toString())
    }

    @Test fun spaceOverlappingWithLettersStaysInOrder() {
        down(0, key("a")); down(1, kind(Kind.SPACE)); down(2, key("b")); touches.up(0); touches.up(1); touches.up(2)
        assertEquals("a b", out.toString())
    }

    @Test fun aSmallRollKeepsTheLetterAndASlideCorrectsIt() {
        val g = key("g")
        down(0, g); touches.move(0, g.right + 5f, g.top + 40f); touches.up(0)
        down(0, g); touches.move(0, key("h").centerX, g.top + 40f); touches.up(0)
        assertEquals("gh", out.toString())
    }

    @Test fun longPressTypesTheSymbolOnce() {
        down(0, key("a")); touches.longPress(0, key("a")); touches.up(0)
        assertEquals("@", out.toString())
        touches.longPress(0, key("a")) // late timer after the finger is gone
        assertEquals("@", out.toString())
    }

    @Test fun slidingOnSpaceMovesTheCursorAndTypesNoSpace() {
        val s = kind(Kind.SPACE)
        touches.cursorStep = 30f
        down(0, s); touches.move(0, s.centerX - 65f, s.top + 10f); touches.move(0, s.centerX + 35f, s.top + 10f); touches.up(0)
        assertEquals(listOf(-2, 1), cursor)
        assertEquals("", out.toString())
    }

    @Test fun deleteStartsAtOnceAndAlwaysStops() {
        down(0, kind(Kind.DELETE)); touches.up(0)
        down(0, kind(Kind.DELETE)); touches.cancel()
        assertEquals("<del><stop><del><stop>", out.toString())
    }

    @Test fun previewShowsOnlyLetters() {
        assertNull(touches.preview())
        down(0, key("k")); assertEquals("k", touches.preview()!!.label); touches.up(0)
        down(0, kind(Kind.SPACE)); assertNull(touches.preview())
    }

    @Test fun fullStopAndCapitals() {
        val m = TypingMemory()
        fun type(s: String, at: Long) = m.typed(s, at)
        type("k", 0); type(" ", 100); assertTrue(m.isFullStop(300)); assertFalse(m.isFullStop(900))
        type(". ", 300); assertTrue(m.startsSentence()); assertFalse(m.isFullStop(400))
        type("a", 500); assertFalse(m.startsSentence())
        m.forget(); type(" ", 600); assertFalse(m.isFullStop(700))
    }

    @Test fun allPagesHaveTheKeysYouNeed() {
        for (page in listOf(Layout.letters(), Layout.symbols(), Layout.emojis()))
            for (k in listOf(Kind.SPACE, Kind.ENTER, Kind.DELETE, Kind.GLOBE)) assertTrue(page.keys.any { it.kind == k })
        assertTrue(Layout.symbols().keys.any { it.kind == Kind.LETTERS } && Layout.emojis().keys.any { it.kind == Kind.LETTERS })
        assertTrue(Layout.letters().keys.any { it.kind == Kind.EMOJI } && Layout.letters().keys.any { it.kind == Kind.SYMBOLS })
    }
}
