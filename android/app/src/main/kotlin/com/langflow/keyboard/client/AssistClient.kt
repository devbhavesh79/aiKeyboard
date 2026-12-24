package com.langflow.keyboard.client

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder

data class AssistOption(val label: String, val text: String, val meaning: String?, val warnings: List<String>)
data class AssistResult(val meaning: String?, val notice: String?, val options: List<AssistOption>)

/** Its message is written for the user and can be shown as it is. */
class AssistException(message: String) : Exception(message)

/** Talks to the AI KeyBoard server. Blocking: call it from a background thread. */
class AssistClient(
    private val serverUrl: String,
    private val replyLang: String,
    private val meaningLang: String,
    private val accessCode: String = ""
) {

    fun reply(message: String, wantsToSay: String): AssistResult = post(
        "reply",
        JSONObject().put("message", message).put("wantsToSay", wantsToSay).put("replyLang", replyLang).put("meaningLang", meaningLang)
    )

    fun compose(draft: String): AssistResult = post(
        "compose",
        JSONObject().put("draft", draft).put("targetLang", replyLang).put("meaningLang", meaningLang)
    )

    private fun post(path: String, body: JSONObject): AssistResult {
        checkServerUrl(serverUrl)?.let { throw AssistException(it) }
        val connection = try {
            URL("${serverUrl.trimEnd('/')}/api/v1/assist/$path").openConnection() as HttpURLConnection
        } catch (e: IOException) {
            throw AssistException("The server address is not valid. Check it in the AI KeyBoard app.")
        }
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 10000
            connection.readTimeout = 75000 // a sleeping free server needs about a minute to wake up
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            if (accessCode.isNotEmpty()) {
                connection.setRequestProperty("X-Access-Code", URLEncoder.encode(accessCode, "UTF-8").replace("+", "%20"))
            }
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            return parse(text)
        } catch (e: SocketTimeoutException) {
            throw AssistException("The server did not answer in time. Check the address. At home, the phone must be on the same Wi-Fi.")
        } catch (e: IOException) {
            throw AssistException("Cannot reach the server. Check the address. At home, the phone must be on the same Wi-Fi.")
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        const val MAX_TEXT = 2000
        private const val N = """\d{1,3}"""
        private val PRIVATE_HOST = Regex("""^(localhost|127\.$N\.$N\.$N|10\.$N\.$N\.$N|192\.168\.$N\.$N|172\.(1[6-9]|2\d|3[01])\.$N\.$N)$""")

        /** Returns what is wrong with the address, or null when it is fine. Chat text is never sent unencrypted over the internet. */
        fun checkServerUrl(url: String): String? {
            if (url.isBlank()) return "Set the server address first: open the AI KeyBoard app."
            val match = Regex("""^(https?)://([^/:\s]+)(:\d+)?/?$""", RegexOption.IGNORE_CASE).find(url.trim())
                ?: return "The address must look like http://192.168.1.5:3000"
            val (scheme, host) = match.destructured
            if (scheme.equals("http", true) && !PRIVATE_HOST.matches(host)) return "Use https:// for a server on the internet, so your messages stay private."
            return null
        }

        fun parse(text: String): AssistResult {
            val root = try { JSONObject(text) } catch (e: org.json.JSONException) {
                throw AssistException("The server sent something unexpected. Check the address.")
            }
            if (!root.optBoolean("success")) {
                throw AssistException(root.optJSONObject("error")?.text("message") ?: "The server reported an error.")
            }
            val data = root.getJSONObject("data")
            val items = data.getJSONArray("options")
            val options = (0 until items.length()).map { i ->
                val o = items.getJSONObject(i)
                val w = o.optJSONArray("warnings")
                AssistOption(o.getString("label"), o.getString("text"), o.text("meaning"), (0 until (w?.length() ?: 0)).map { w!!.getString(it) })
            }
            return AssistResult(data.text("meaning"), data.text("notice"), options)
        }

        private fun JSONObject.text(key: String): String? = if (isNull(key)) null else optString(key).ifBlank { null }
    }
}
