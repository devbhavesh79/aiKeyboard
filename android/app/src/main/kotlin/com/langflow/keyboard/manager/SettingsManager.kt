package com.langflow.keyboard.manager

import android.content.Context

class SettingsManager(context: Context) {
    private val prefs = context.getSharedPreferences("com.langflow.keyboard.preferences", Context.MODE_PRIVATE)

    /** Empty until the user enters it. Text is only ever sent to this address. */
    var serverUrl: String
        get() = prefs.getString("server_url_v2", "") ?: ""
        set(value) = prefs.edit().putString("server_url_v2", value.trim().trimEnd('/')).apply()

    var replyLanguage: String
        get() = prefs.getString("reply_language_v2", "en") ?: "en"
        set(value) = prefs.edit().putString("reply_language_v2", value).apply()

    var meaningLanguage: String
        get() = prefs.getString("meaning_language", "hi") ?: "hi"
        set(value) = prefs.edit().putString("meaning_language", value).apply()
}
