package com.langflow.keyboard.manager

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context

/** The message the user copied, or a reply this app copied for them. */
class CopiedMessage(val text: String, val isOwnReply: Boolean) {
    companion object {
        private const val OWN = "AI KeyBoard reply"
        private const val SENSITIVE = "android.content.extra.IS_SENSITIVE" // passwords and codes, set by password managers

        /** WhatsApp puts "[24/12, 2:50 pm] Name: " in front when several messages are copied together. */
        private val CHAT_HEADER = Regex("""(?m)^\[[^\]\n]*\d[^\]\n]*\] [^:\n]{1,60}: """)

        fun clean(text: String): String = text.replace(CHAT_HEADER, "").trim()

        fun read(context: Context): CopiedMessage? {
            val clip = clipboard(context).primaryClip?.takeIf { it.itemCount > 0 } ?: return null
            if (isSensitive(clip.description)) return null
            val text = clean(clip.getItemAt(0)?.coerceToText(context)?.toString().orEmpty())
            return if (text.isEmpty()) null else CopiedMessage(text, clip.description?.label?.toString() == OWN)
        }

        fun copyReply(context: Context, reply: String) = clipboard(context).setPrimaryClip(ClipData.newPlainText(OWN, reply))

        fun clipboard(context: Context) = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

        private fun isSensitive(d: ClipDescription?) = android.os.Build.VERSION.SDK_INT >= 24 && d?.extras?.getBoolean(SENSITIVE) == true
    }
}

/** What the user typed as their own answer. Text that an earlier AI reply left in the box does not count. */
fun ownAnswer(field: String, lastInserted: String, message: String): String {
    val typed = field.trim()
    return if (typed == lastInserted.trim() || typed == message.trim()) "" else typed
}
