package com.langflow.keyboard

import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.langflow.keyboard.manager.FieldText
import com.langflow.keyboard.manager.InputConnectionManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.lang.reflect.Proxy

class InputConnectionManagerTest {
    /** A text field behind the real InputConnection interface. */
    private class Field(var text: String, var start: Int = text.length, var end: Int = start) {
        val connection = Proxy.newProxyInstance(InputConnection::class.java.classLoader, arrayOf(InputConnection::class.java)) { _, m, a ->
            when (m.name) {
                "getTextBeforeCursor" -> text.substring(0, start).takeLast(a[0] as Int)
                "getTextAfterCursor" -> text.substring(end).take(a[0] as Int)
                "getSelectedText" -> if (start == end) null else text.substring(start, end)
                "commitText" -> { val t = a[0].toString(); text = text.substring(0, start) + t + text.substring(end); start += t.length; end = start; true }
                "deleteSurroundingText" -> {
                    val b = minOf(a[0] as Int, start); val f = minOf(a[1] as Int, text.length - end)
                    text = text.substring(0, start - b) + text.substring(start, end) + text.substring(end + f); start -= b; end -= b; true
                }
                "deleteSurroundingTextInCodePoints" -> {
                    if (start > 0) { val s = text.offsetByCodePoints(start, -1); text = text.removeRange(s, start); start = s; end = s }; true
                }
                else -> true
            }
        } as InputConnection
    }

    private val editor = InputConnectionManager()

    @Test fun replacesTheWholeDraftEvenWithSpacesAndCursorInTheMiddle() {
        val f = Field("  kal main aaunga  ", 6)
        editor.replace(f.connection, editor.read(f.connection), "I will come tomorrow.")
        assertEquals("I will come tomorrow.", f.text)
    }

    @Test fun replacesOnlyTheSelection() {
        val f = Field("Hi, kal aaunga. Bye", 4, 14)
        editor.replace(f.connection, editor.read(f.connection), "I will come tomorrow")
        assertEquals("Hi, I will come tomorrow. Bye", f.text)
    }

    @Test fun undoRestoresTheExactText() {
        val f = Field("New text", 3, 5)
        editor.replaceAll(f.connection, "  kal aaunga ")
        assertEquals("  kal aaunga ", f.text)
    }

    @Test fun deleteRemovesAWholeEmojiOrTheSelection() {
        val f = Field("ok😀")
        editor.delete(f.connection, false); assertEquals("ok", f.text)
        val g = Field("hello", 1, 4)
        editor.delete(g.connection, true); assertEquals("ho", g.text)
    }

    @Test fun enterNeverSendsWhenTheAppAskedForANewLine() {
        val multi = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        assertNull(InputConnectionManager.enterAction(EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_ENTER_ACTION, multi))
        assertNull(InputConnectionManager.enterAction(0, multi))
        assertEquals(EditorInfo.IME_ACTION_SEARCH, InputConnectionManager.enterAction(EditorInfo.IME_ACTION_SEARCH, InputType.TYPE_CLASS_TEXT))
    }

    @Test fun cursorMovesOverWholeEmojiAndStopsAtTheEnds() {
        val t = FieldText("a😀b", "", "c")
        assertEquals(3, t.cursorAfter(-1)); assertEquals(1, t.cursorAfter(-2))
        assertEquals(0, t.cursorAfter(-9)); assertEquals(5, t.cursorAfter(9))
    }
}
