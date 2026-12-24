package com.langflow.keyboard.ime

import android.Manifest
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import com.langflow.keyboard.R
import com.langflow.keyboard.client.AssistClient
import com.langflow.keyboard.client.AssistException
import com.langflow.keyboard.client.AssistOption
import com.langflow.keyboard.client.AssistResult
import com.langflow.keyboard.manager.InputConnectionManager
import com.langflow.keyboard.manager.SecureFieldDetector
import com.langflow.keyboard.manager.SettingsManager
import com.langflow.keyboard.manager.VoiceInputManager
import com.langflow.keyboard.manager.WordSuggestions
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
    private class Request(val mode: Mode, val text: String, val draft: String, val field: String, val app: String?)
    private class Change(val before: String, val after: String)

    private val main = Handler(Looper.getMainLooper())
    private val background = Executors.newCachedThreadPool()
    private val editor = InputConnectionManager()
    private lateinit var settings: SettingsManager
    private lateinit var voice: VoiceInputManager

    private var view: KeyboardView? = null
    private var secure = false
    private var app: String? = null
    private var request: Request? = null   // the newest one; answers to older ones are ignored
    private var lastChange: Change? = null

    override fun onCreate() {
        super.onCreate()
        settings = SettingsManager(this)
        voice = VoiceInputManager(this)
    }

    override fun onCreateInputView(): View = KeyboardView(this, this).also { view = it; it.setSecure(secure) }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        val nowSecure = SecureFieldDetector.isSecureField(info)
        // Some apps restart input after every change; keep the open answers unless the field really changed.
        if (restarting && nowSecure == secure && info?.packageName == app) return
        secure = nowSecure
        app = info?.packageName
        request = null
        lastChange = null
        view?.setSecure(secure)
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        request = null
        voice.stopListening()
        view?.closePanel()
    }

    override fun onDestroy() {
        voice.stopListening()
        background.shutdownNow()
        super.onDestroy()
    }

    // --- Typing --------------------------------------------------------------------

    override fun onText(text: String) { currentInputConnection?.commitText(text, 1); suggestWords() }
    override fun onDelete() { currentInputConnection?.let(editor::delete); suggestWords() }
    override fun onEnter() { currentInputConnection?.let { editor.enter(it, currentInputEditorInfo) }; view?.showWords(emptyList()) }

    private fun suggestWords() {
        val ic = currentInputConnection
        view?.showWords(if (secure || ic == null) emptyList() else WordSuggestions.forWord(editor.currentWord(ic), settings.replyLanguage))
    }

    override fun onWord(word: String) {
        val ic = currentInputConnection ?: return
        ic.beginBatchEdit()
        ic.deleteSurroundingText(editor.currentWord(ic).length, 0)
        ic.commitText("$word ", 1)
        ic.endBatchEdit()
        view?.showWords(emptyList())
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
        val copied = (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).primaryClip
            ?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()?.trim().orEmpty()
        val message = field.selected.trim().ifEmpty { copied }
        if (message.isEmpty()) { view?.showMessage(getString(R.string.copy_first), retry = false); return }
        // Anything already typed is taken as what the user wants to answer.
        ask(Request(Mode.REPLY, message, if (field.selected.isBlank()) field.full.trim() else "", field.full, app))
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
    override fun onPanelClosed() { request = null }

    private fun ask(r: Request) {
        request = r
        if (r.text.length > AssistClient.MAX_TEXT) { view?.showMessage(getString(R.string.too_long), retry = false); return }
        view?.showLoading(getString(if (r.mode == Mode.REPLY) R.string.loading_reply else R.string.loading_improve))
        val client = AssistClient(settings.serverUrl, settings.replyLanguage, settings.meaningLanguage, settings.accessCode)
        background.execute {
            val answer: Result<AssistResult> = try {
                Result.success(if (r.mode == Mode.REPLY) client.reply(r.text, r.draft) else client.compose(r.text))
            } catch (e: AssistException) {
                Result.failure(e)
            } catch (e: Exception) {
                Result.failure(AssistException(getString(R.string.something_wrong)))
            }
            main.post {
                if (request !== r) return@post
                answer.fold(
                    { view?.showResult(it, meaningLabel(r.mode)) },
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
        request = null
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
}
