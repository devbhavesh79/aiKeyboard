package com.langflow.keyboard.ime

import android.Manifest
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import com.langflow.keyboard.R
import com.langflow.keyboard.client.AssistClient
import com.langflow.keyboard.client.AssistException
import com.langflow.keyboard.client.AssistOption
import com.langflow.keyboard.client.AssistResult
import com.langflow.keyboard.manager.FieldText
import com.langflow.keyboard.manager.CopiedMessage
import com.langflow.keyboard.manager.InputConnectionManager
import com.langflow.keyboard.manager.PredictorStore
import com.langflow.keyboard.manager.SecureFieldDetector
import com.langflow.keyboard.manager.SettingsManager
import com.langflow.keyboard.manager.VoiceInputManager
import com.langflow.keyboard.manager.WordSuggestions
import com.langflow.keyboard.manager.WordTracker
import com.langflow.keyboard.manager.ownAnswer
import com.langflow.keyboard.model.LanguageOption
import com.langflow.keyboard.ui.MainActivity
import java.util.concurrent.Executors

/**
 * AI KeyBoard.
 *
 * Normal typing stays on the phone. Text is sent to the user's own server only when they tap Reply or Improve.
 * A chosen option is put into the text field for the user to read; the keyboard never sends the message.
 */
class LangFlowIME : InputMethodService(), KeyboardView.Listener {

    private enum class Mode { REPLY, IMPROVE }
    private class Request(val mode: Mode, val text: String, val draft: String, val field: String, val app: String?, val note: String? = null)
    private class Change(val before: String, val after: String)

    private val main = Handler(Looper.getMainLooper())
    private val background = Executors.newCachedThreadPool()
    private val editor = InputConnectionManager()
    private lateinit var settings: SettingsManager
    private lateinit var voice: VoiceInputManager
    private lateinit var words: PredictorStore
    private val tracker = WordTracker()
    private var suggestionsAllowed = false
    private var learningAllowed = false
    private var pickedWord = false // the last thing typed was a tapped suggestion and its space

    private var view: KeyboardView? = null
    private var secure = false
    private var app: String? = null
    private var request: Request? = null   // the newest one; answers to older ones are ignored
    private var lastChange: Change? = null
    private var lastInserted = ""       // the last AI text; if it is still in the box it is not the user's own answer
    private var lastMessage = ""
    private var copied: CopiedMessage? = null // copied a moment ago and not used yet
    private var copiedAt = 0L
    private var wokenAt = 0L
    private val copyListener = ClipboardManager.OnPrimaryClipChangedListener { onCopied() }

    private val memory = TypingMemory()
    private var selStart = 0
    private var selEnd = 0
    private var lastEdit = 0L
    private var cursorField: FieldText? = null
    private var cursorOffset = 0 // where the text we could read starts inside the whole field

    override fun onCreate() {
        super.onCreate()
        settings = SettingsManager(this)
        voice = VoiceInputManager(this)
        words = PredictorStore(this).also { it.load() }
        CopiedMessage.clipboard(this).addPrimaryClipChangedListener(copyListener)
    }

    override fun onCreateInputView(): View = KeyboardView(this, this).also { view = it; it.setSuggestions(suggestionsAllowed); it.setSecure(secure) }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        selStart = info?.initialSelStart ?: 0
        selEnd = info?.initialSelEnd ?: 0
        settle(0)
        wakeServer()
        val nowSecure = SecureFieldDetector.isSecureField(info)
        // Some apps restart input after every change; keep the open answers unless the field really changed.
        if (restarting && nowSecure == secure && info?.packageName == app) { tracker.lost(); return }
        secure = nowSecure
        app = info?.packageName
        request = null
        lastChange = null
        memory.forget()
        tracker.lost()
        val type = info?.inputType ?: 0
        val variation = type and InputType.TYPE_MASK_VARIATION
        suggestionsAllowed = !secure && type and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT &&
            type and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS == 0 &&
            variation != InputType.TYPE_TEXT_VARIATION_URI && variation != InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS && variation != InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
        // Private chats and incognito tabs ask keyboards not to learn.
        learningAllowed = suggestionsAllowed && (info?.imeOptions ?: 0) and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING == 0
        pickedWord = false
        words.forgetIfAsked()
        view?.setSuggestions(suggestionsAllowed)
        view?.startTyping()
        view?.setSecure(secure)
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        request = null
        voice.stopListening()
        words.save()
        view?.closePanel()
    }

    override fun onDestroy() {
        CopiedMessage.clipboard(this).removePrimaryClipChangedListener(copyListener)
        voice.stopListening()
        main.removeCallbacksAndMessages(null)
        background.shutdownNow()
        words.close()
        super.onDestroy()
    }

    // --- Typing --------------------------------------------------------------------

    // Nothing here waits for an answer from the other app, so letters appear without delay.

    override fun onText(text: String) {
        val ic = currentInputConnection ?: return
        val now = SystemClock.uptimeMillis()
        lastEdit = now
        copied = null // typing: show words again
        val selected = selStart != selEnd
        val afterPicked = pickedWord && !selected && text in PUNCTUATION
        pickedWord = false
        var added = text
        if (afterPicked) {
            // "kal " + "," becomes "kal,"
            ic.beginBatchEdit()
            ic.deleteSurroundingText(1, 0)
            ic.commitText(text, 1)
            ic.endBatchEdit()
            memory.typed(text, now)
            selStart -= 1
        } else if (text == " " && !secure && selStart == selEnd && memory.isFullStop(now)) {
            ic.beginBatchEdit()
            ic.deleteSurroundingText(1, 0)
            ic.commitText(". ", 1)
            ic.endBatchEdit()
            memory.typed(". ", now)
            added = ". "
        } else {
            ic.commitText(text, 1)
            memory.typed(text, now)
        }
        collapseSelection(selStart.coerceAtLeast(0) + text.length)
        val previous = tracker.previous
        if (selected) tracker.lost()
        tracker.typed(added)?.let { if (learningAllowed) words.predictor?.learn(it, previous) }
        if (wantsCapitals() && memory.startsSentence()) view?.setAutoCapital(true)
        if (!tracker.known) settle(80)
        suggestWords()
    }

    override fun onDelete() {
        val ic = currentInputConnection ?: return
        lastEdit = SystemClock.uptimeMillis()
        memory.forget()
        pickedWord = false
        if (selStart != selEnd) tracker.lost()
        editor.delete(ic, hasSelection = selStart != selEnd, plainKeys = currentInputEditorInfo?.inputType == InputType.TYPE_NULL)
        collapseSelection(if (selStart != selEnd) selStart else maxOf(0, selStart - 1))
        tracker.deleted()
        settle(150)
        suggestWords()
    }

    override fun onEnter() {
        lastEdit = SystemClock.uptimeMillis()
        currentInputConnection?.let { editor.enter(it, currentInputEditorInfo) }
        memory.forget()
        tracker.typed("\n")
        pickedWord = false
        settle(60)
        suggestWords()
    }

    /** The app confirms the new cursor a moment later; until then this keeps a quick next key correct. */
    private fun collapseSelection(position: Int) { selStart = position; selEnd = position }

    override fun onUpdateSelection(oldStart: Int, oldEnd: Int, newStart: Int, newEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldStart, oldEnd, newStart, newEnd, candidatesStart, candidatesEnd)
        selStart = newStart
        selEnd = newEnd
        // The user tapped somewhere else, or the message was sent.
        if (SystemClock.uptimeMillis() - lastEdit > 400) { memory.forget(); tracker.lost(); pickedWord = false; settle(30) }
    }

    override fun onCursorStart() {
        cursorField = currentInputConnection?.let(editor::read)
        cursorOffset = maxOf(0, selStart - (cursorField?.before?.length ?: 0))
    }

    override fun onCursorMove(steps: Int) {
        val target = cursorOffset + (cursorField ?: return).cursorAfter(steps)
        currentInputConnection?.setSelection(target, target)
    }

    private fun wantsCapitals(): Boolean {
        val type = currentInputEditorInfo?.inputType ?: 0
        return type and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT && type and InputType.TYPE_TEXT_FLAG_CAP_SENTENCES != 0
    }

    /** Asks the app where the cursor is, but only in a short pause, never between two quick letters. */
    private val settled = Runnable {
        val ic = currentInputConnection ?: return@Runnable
        val info = currentInputEditorInfo ?: return@Runnable
        if (suggestionsAllowed && !tracker.known) {
            tracker.reset(ic.getTextBeforeCursor(60, 0)?.toString().orEmpty(), ic.getTextAfterCursor(1, 0)?.toString().orEmpty())
            suggestWords()
        }
        view?.setAutoCapital(wantsCapitals() && ic.getCursorCapsMode(info.inputType) != 0)
    }
    private fun settle(delay: Long) { main.removeCallbacks(settled); main.postDelayed(settled, delay) }

    private fun suggestWords() {
        if (!suggestionsAllowed) return
        val c = copied?.takeIf { SystemClock.uptimeMillis() - copiedAt < 120000 }
        if (c != null) {
            view?.showChip(getString(if (c.isOwnReply) R.string.paste_reply else R.string.reply_to, c.text.replace('\n', ' ')))
            return
        }
        val list = if (!tracker.known) emptyList() else
            WordSuggestions.forWord(tracker.word, settings.replyLanguage) + words.predictor?.suggest(tracker.word, tracker.previous).orEmpty()
        view?.showWords(list.distinct().take(3))
    }

    override fun onWord(word: String) {
        val ic = currentInputConnection ?: return
        lastEdit = SystemClock.uptimeMillis()
        val typed = editor.currentWord(ic) // a tap has time to ask, so exactly the right letters are replaced
        ic.beginBatchEdit()
        ic.deleteSurroundingText(typed.length, 0)
        ic.commitText("$word ", 1)
        ic.endBatchEdit()
        collapseSelection(maxOf(0, selStart - typed.length) + word.length + 1)
        if (learningAllowed) words.predictor?.learn(word, tracker.previous)
        memory.forget()
        tracker.replaced(word)
        pickedWord = true
        view?.setAutoCapital(false)
        suggestWords()
    }

    override fun onNextKeyboard() {
        val switched = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && switchToNextInputMethod(false)
        if (!switched) (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
    }

    // --- Reply: a message the user selected or copied ---------------------------------

    override fun onReply() {
        val ic = currentInputConnection ?: return
        if (secure) return
        val field = editor.read(ic)
        val message = CopiedMessage.clean(field.selected).ifEmpty { CopiedMessage.read(this)?.takeIf { !it.isOwnReply }?.text.orEmpty() }
        if (message.isEmpty()) { view?.showMessage(getString(R.string.copy_first), retry = false); return }
        // A keyboard cannot see what is selected in the chat itself, only what was copied. Say so instead of answering the old one silently.
        val note = if (field.selected.isBlank() && message == lastMessage) getString(R.string.same_message) else null
        lastMessage = message
        copied = null
        val draft = if (field.selected.isBlank()) ownAnswer(field.full, lastInserted, message) else ""
        ask(Request(Mode.REPLY, message, draft, field.full, app, note))
    }

    private fun onCopied() {
        val c = CopiedMessage.read(this)?.takeIf { !secure && it.text.length <= AssistClient.MAX_TEXT } ?: return
        copied = c
        copiedAt = SystemClock.uptimeMillis()
        if (!c.isOwnReply && view?.isPanelOpen() == true) view?.offerNewMessage(c.text)
        suggestWords()
    }

    /** The user tapped "Reply to: ..." or "Paste reply: ...". */
    override fun onChip() {
        val c = copied ?: return
        if (!c.isOwnReply) { onReply(); return }
        copied = null
        lastInserted = c.text
        currentInputConnection?.commitText(c.text, 1)
        tracker.lost()
        settle(100)
        suggestWords()
    }

    override fun onNewMessage() = onReply()

    /** Free servers sleep when unused. Opening the keyboard wakes it, so the first answer does not take a minute. No text is sent. */
    private fun wakeServer() {
        val now = SystemClock.uptimeMillis()
        if (!settings.serverUrl.startsWith("https") || (wokenAt != 0L && now - wokenAt < 240000)) return
        wokenAt = now
        val client = AssistClient(settings.serverUrl, settings.replyLanguage, settings.meaningLanguage, settings.accessCode)
        background.execute { client.wakeUp() }
    }

    // --- Improve: the user's own text ---------------------------------------------------

    override fun onImprove() {
        val ic = currentInputConnection ?: return
        if (secure) return
        val field = editor.read(ic)
        val text = field.selected.trim().ifEmpty { field.full.trim() }
        if (text.isEmpty()) { view?.showMessage(getString(R.string.type_first), retry = false); return }
        ask(Request(Mode.IMPROVE, text, "", field.full, app))
    }

    override fun onRetry() { request?.let(::ask) }
    override fun onPanelClosed() { request = null; view?.closePanel() }

    private fun ask(r: Request) {
        request = r
        if (r.text.length > AssistClient.MAX_TEXT) { view?.showMessage(getString(R.string.too_long), retry = false); return }
        val loading = getString(if (r.mode == Mode.REPLY) R.string.loading_reply else R.string.loading_improve)
        view?.ask(AnswerPanel.Question(getString(if (r.mode == Mode.REPLY) R.string.message else R.string.your_text), r.text, r.draft, r.note), loading)
        val progress = { part: AssistResult -> main.post { if (request === r) view?.showResult(part, meaningLabel(r.mode), loading) }; Unit }
        val client = AssistClient(settings.serverUrl, settings.replyLanguage, settings.meaningLanguage, settings.accessCode)
        background.execute {
            val answer: Result<AssistResult> = try {
                Result.success(if (r.mode == Mode.REPLY) client.reply(r.text, r.draft, progress) else client.compose(r.text, progress))
            } catch (e: AssistException) {
                Result.failure(e)
            } catch (e: Exception) {
                Result.failure(AssistException(getString(R.string.something_wrong)))
            }
            main.post {
                if (request !== r) return@post
                answer.fold(
                    { view?.showResult(it, meaningLabel(r.mode), loading) },
                    { view?.showMessage(it.message ?: getString(R.string.something_wrong), retry = true) }
                )
            }
        }
    }

    private fun meaningLabel(mode: Mode): String {
        val language = LanguageOption.ALL.firstOrNull { it.code == settings.meaningLanguage }?.name ?: settings.meaningLanguage
        return getString(if (mode == Mode.REPLY) R.string.meaning_in else R.string.understood_as, language)
    }

    override fun onOption(option: AssistOption) {
        val r = request ?: return
        val ic = currentInputConnection ?: return
        val field = editor.read(ic)
        if (app != r.app || field.full != r.field) {
            view?.showMessage(getString(R.string.text_changed), retry = false)
            return
        }
        // A reply never overwrites a selected message; it replaces only the user's own draft.
        editor.replace(ic, field, option.text)
        lastChange = Change(field.full, editor.read(ic).full)
        if (r.mode == Mode.REPLY) lastInserted = option.text
        request = null
        memory.forget()
        tracker.lost()
        settle(100)
        view?.closePanel()
    }

    override fun onUndo() {
        val ic = currentInputConnection ?: return
        val change = lastChange
        if (change == null || editor.read(ic).full != change.after) { toast(getString(R.string.nothing_to_undo)); return }
        editor.replaceAll(ic, change.before)
        lastChange = null
    }

    // --- Other -----------------------------------------------------------------------------

    override fun onSettings() = openApp(false)

    private fun openApp(askForMicrophone: Boolean) = startActivity(
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(MainActivity.ASK_MICROPHONE, askForMicrophone)
    )

    override fun onVoice() {
        if (secure) return
        if (voice.isListening()) { voice.stopListening(); view?.closePanel(); return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { openApp(true); return }
        voice.startListening("en-IN", object : VoiceInputManager.VoiceCallback {
            override fun onSpeechStart() { view?.showLoading(getString(R.string.listening)) }
            override fun onPartialSpeechResult(partialText: String) { view?.showLoading(partialText) }
            override fun onFinalSpeechResult(finalText: String) { view?.closePanel(); currentInputConnection?.commitText("$finalText ", 1) }
            override fun onSpeechError(errorMessage: String) { view?.showMessage(errorMessage, retry = false) }
            override fun onSpeechEnd() {}
        })
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private companion object {
        val PUNCTUATION = setOf(".", ",", "!", "?")
    }
}
