package com.langflow.keyboard.ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import com.langflow.keyboard.R
import com.langflow.keyboard.client.AssistClient
import com.langflow.keyboard.client.AssistException
import com.langflow.keyboard.client.AssistOption
import com.langflow.keyboard.ime.AnswerPanel
import com.langflow.keyboard.manager.CopiedMessage
import com.langflow.keyboard.manager.SettingsManager
import com.langflow.keyboard.model.LanguageOption
import kotlin.concurrent.thread

/**
 * "AI KeyBoard" in the menu that appears when text is selected in any app, and in the Share list.
 * Selected text that cannot be edited is a message from someone: show its meaning and replies.
 * Selected text in the user's own text box is a draft: offer better versions and put the chosen one in its place.
 */
class SelectedTextActivity : Activity(), AnswerPanel.Listener {

    private lateinit var panel: AnswerPanel
    private var text = ""
    private var ownDraft = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val selected = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)
        text = CopiedMessage.clean((selected ?: intent.getCharSequenceExtra(Intent.EXTRA_TEXT))?.toString().orEmpty())
        ownDraft = selected != null && !intent.getBooleanExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, false)
        panel = AnswerPanel(this, this, R.string.close, if (ownDraft) R.string.tap_to_replace else R.string.tap_to_copy)
        setContentView(panel)
        onRetry()
    }

    override fun onRetry() {
        if (text.isEmpty()) { panel.showMessage(getString(R.string.nothing_selected), retry = false); return }
        if (text.length > AssistClient.MAX_TEXT) { panel.showMessage(getString(R.string.too_long), retry = false); return }
        val settings = SettingsManager(this)
        val loading = getString(if (ownDraft) R.string.loading_improve else R.string.loading_reply)
        val language = LanguageOption.ALL.firstOrNull { it.code == settings.meaningLanguage }?.name ?: settings.meaningLanguage
        val label = getString(if (ownDraft) R.string.understood_as else R.string.meaning_in, language)
        panel.ask(AnswerPanel.Question(getString(if (ownDraft) R.string.your_text else R.string.message), text, "", null), loading)
        val client = AssistClient(settings.serverUrl, settings.replyLanguage, settings.meaningLanguage, settings.accessCode)
        val show = { action: () -> Unit -> runOnUiThread { if (!isDestroyed) action() } }
        thread {
            try {
                val progress = { r: com.langflow.keyboard.client.AssistResult -> show { panel.showResult(r, label, loading) } }
                progress(if (ownDraft) client.compose(text, progress) else client.reply(text, "", progress))
            } catch (e: AssistException) {
                show { panel.showMessage(e.message ?: getString(R.string.something_wrong), retry = true) }
            } catch (e: Exception) {
                show { panel.showMessage(getString(R.string.something_wrong), retry = true) }
            }
        }
    }

    override fun onOption(option: AssistOption) {
        if (ownDraft) {
            setResult(RESULT_OK, Intent().putExtra(Intent.EXTRA_PROCESS_TEXT, option.text))
        } else {
            CopiedMessage.copyReply(this, option.text)
            Toast.makeText(this, R.string.reply_copied, Toast.LENGTH_LONG).show()
        }
        finish()
    }

    override fun onPanelClosed() = finish()
    override fun onNewMessage() {}
}
