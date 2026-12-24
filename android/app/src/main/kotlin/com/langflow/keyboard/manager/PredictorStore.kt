package com.langflow.keyboard.manager

import android.content.Context
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

/** Loads the word lists and keeps learned words in the app's private storage. They never leave the phone. */
class PredictorStore(private val context: Context) {
    private val io = Executors.newSingleThreadExecutor()
    private val file = File(context.filesDir, FILE)

    @Volatile var predictor: WordPredictor? = null; private set

    fun load() = io.execute {
        try { read() } catch (e: IOException) { /* the keyboard still types, just without suggestions */ }
    }

    private fun read() {
        val words = { name: String -> context.assets.open(name).bufferedReader().use { it.readLines() }.filter { it.isNotBlank() } }
        val p = WordPredictor(words("words_en.txt"), words("words_hinglish.txt"))
        try { if (file.exists()) p.import(file.readText()) } catch (e: IOException) { /* start without learned words */ }
        predictor = p
    }

    /** The user pressed "Forget learned words" in the app, which runs in the same process. */
    fun forgetIfAsked() { if (forgetAsked) { forgetAsked = false; predictor?.forget() } }

    fun save() = io.execute {
        forgetIfAsked()
        try { predictor?.let { file.writeText(it.export()) } } catch (e: IOException) { /* they are learned again */ }
    }

    fun close() { save(); io.shutdown() }

    companion object {
        private const val FILE = "learned_words.txt"
        @Volatile private var forgetAsked = false
        fun forget(context: Context) { forgetAsked = true; File(context.filesDir, FILE).delete() }
    }
}
