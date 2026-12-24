package com.langflow.keyboard.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import com.langflow.keyboard.R
import com.langflow.keyboard.client.AssistClient
import com.langflow.keyboard.client.AssistException
import com.langflow.keyboard.manager.PredictorStore
import com.langflow.keyboard.manager.SettingsManager
import com.langflow.keyboard.model.LanguageOption
import kotlin.concurrent.thread

/** Setup in four steps, plus a box to try the keyboard. */
class MainActivity : Activity() {

    private lateinit var settings: SettingsManager
    private lateinit var server: EditText
    private lateinit var code: EditText
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        settings = SettingsManager(this)
        server = findViewById(R.id.server)
        code = findViewById(R.id.access_code)
        status = findViewById(R.id.server_status)
        server.setText(settings.serverUrl)
        code.setText(settings.accessCode)

        findViewById<Button>(R.id.enable).setOnClickListener { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        findViewById<Button>(R.id.select).setOnClickListener { inputMethods().showInputMethodPicker() }
        findViewById<Button>(R.id.connect).setOnClickListener { saveAndTest() }
        findViewById<Button>(R.id.forget_words).setOnClickListener {
            PredictorStore.forget(this)
            Toast.makeText(this, R.string.words_forgotten, Toast.LENGTH_SHORT).show()
        }
        languageSpinner(R.id.reply_language, settings.replyLanguage) { settings.replyLanguage = it }
        languageSpinner(R.id.meaning_language, settings.meaningLanguage) { settings.meaningLanguage = it }

        if (intent.getBooleanExtra(ASK_MICROPHONE, false) &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) showSteps() // also runs after the keyboard picker closes
    }

    private fun inputMethods() = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager

    private fun showSteps() {
        val enabled = inputMethods().enabledInputMethodList.any { it.packageName == packageName }
        val current = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty().startsWith("$packageName/")
        step(R.id.enable, R.id.enable_done, enabled)
        step(R.id.select, R.id.select_done, current)
        findViewById<Button>(R.id.select).isEnabled = enabled
    }

    private fun step(button: Int, done: Int, isDone: Boolean) {
        findViewById<View>(button).visibility = if (isDone) View.GONE else View.VISIBLE
        findViewById<View>(done).visibility = if (isDone) View.VISIBLE else View.GONE
    }

    private fun languageSpinner(id: Int, selected: String, save: (String) -> Unit) = findViewById<Spinner>(id).apply {
        adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, LanguageOption.ALL.map { it.name })
        setSelection(LanguageOption.ALL.indexOfFirst { it.code == selected }.coerceAtLeast(0))
        onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) = save(LanguageOption.ALL[position].code)
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
    }

    /** Saves the address and asks the server a real question, so "connected" means it truly works. */
    private fun saveAndTest() {
        val url = server.text.toString().trim().trimEnd('/')
        AssistClient.checkServerUrl(url)?.let { show(it, R.color.status_amber); return }
        settings.serverUrl = url
        settings.accessCode = code.text.toString()
        show(getString(R.string.testing), R.color.keyboard_text_secondary)
        val client = AssistClient(url, settings.replyLanguage, settings.meaningLanguage, settings.accessCode)
        thread {
            val (message, color) = try {
                val r = client.compose("kal main 11 baje aaunga")
                val best = r.options.firstOrNull()
                when {
                    best == null -> (r.notice ?: getString(R.string.something_wrong)) to R.color.status_amber
                    r.notice != null -> "${getString(R.string.connected)}\n${r.notice}" to R.color.status_amber
                    else -> "${getString(R.string.connected)}\nkal main 11 baje aaunga → ${best.text}" to R.color.status_green
                }
            } catch (e: AssistException) {
                (e.message ?: getString(R.string.something_wrong)) to R.color.status_amber
            } catch (e: Exception) {
                getString(R.string.something_wrong) to R.color.status_amber
            }
            runOnUiThread { if (!isDestroyed) show(message, color) }
        }
    }

    private fun show(message: String, color: Int) {
        status.text = message
        status.setTextColor(getColor(color))
        status.visibility = View.VISIBLE
    }

    companion object { const val ASK_MICROPHONE = "ask_microphone" }
}
