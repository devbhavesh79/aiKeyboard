package com.langflow.keyboard.manager

import android.text.InputType
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection

/** Text around the cursor, exactly as it is in the app (not trimmed). */
data class FieldText(val before: String, val selected: String, val after: String) {
    val full: String get() = before + selected + after

    /** Cursor position after moving over whole characters, so an emoji is never cut in half. */
    fun cursorAfter(steps: Int): Int {
        val start = before.length
        val left = full.codePointCount(0, start)
        val total = full.codePointCount(0, full.length)
        return full.offsetByCodePoints(0, (left + steps).coerceIn(0, total))
    }
}

/** Reads and changes the text field of the app the user is typing in. */
class InputConnectionManager {

    fun read(ic: InputConnection): FieldText = FieldText(
        ic.getTextBeforeCursor(LIMIT, 0)?.toString().orEmpty(),
        ic.getSelectedText(0)?.toString().orEmpty(),
        ic.getTextAfterCursor(LIMIT, 0)?.toString().orEmpty()
    )

    /** Replaces the selection if there is one, otherwise the whole field. */
    fun replace(ic: InputConnection, field: FieldText, text: String) {
        ic.beginBatchEdit()
        try {
            if (field.selected.isEmpty()) ic.deleteSurroundingText(field.before.length, field.after.length)
            ic.commitText(text, 1)
        } finally {
            ic.endBatchEdit()
        }
    }

    fun replaceAll(ic: InputConnection, text: String) {
        val now = read(ic)
        ic.beginBatchEdit()
        try {
            if (now.selected.isNotEmpty()) ic.commitText("", 1)
            ic.deleteSurroundingText(now.before.length, now.after.length)
            ic.commitText(text, 1)
        } finally {
            ic.endBatchEdit()
        }
    }

    /** Does not ask the app anything first, so holding the delete key stays smooth. */
    fun delete(ic: InputConnection, hasSelection: Boolean, plainKeys: Boolean = false) {
        when {
            hasSelection -> ic.commitText("", 1)
            plainKeys -> {
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
            }
            else -> ic.deleteSurroundingTextInCodePoints(1, 0) // a whole emoji, not half of one
        }
    }

    fun currentWord(ic: InputConnection): String =
        ic.getTextBeforeCursor(60, 0)?.toString().orEmpty().takeLastWhile { it.isLetter() || it == '\'' }

    fun enter(ic: InputConnection, info: EditorInfo?) {
        val action = enterAction(info?.imeOptions ?: 0, info?.inputType ?: 0)
        when {
            action != null -> ic.performEditorAction(action)
            else -> ic.commitText("\n", 1)
        }
    }

    companion object {
        const val LIMIT = 4000

        /**
         * The action Enter should trigger, or null for a new line.
         * Apps such as WhatsApp set IME_FLAG_NO_ENTER_ACTION when Enter must NOT send the message.
         */
        fun enterAction(imeOptions: Int, inputType: Int): Int? {
            val action = imeOptions and EditorInfo.IME_MASK_ACTION
            val multiLine = inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0
            return when {
                imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0 -> null
                action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED -> action
                multiLine -> null
                else -> EditorInfo.IME_ACTION_DONE
            }
        }
    }
}
