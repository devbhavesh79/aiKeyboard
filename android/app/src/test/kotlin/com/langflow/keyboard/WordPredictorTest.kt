package com.langflow.keyboard

import com.langflow.keyboard.manager.WordPredictor
import com.langflow.keyboard.manager.WordTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WordPredictorTest {
    private val dir = listOf("src/main/assets", System.getProperty("assets") ?: "").map(::File).first { it.isDirectory }
    private fun words(name: String) = File(dir, name).readLines().filter { it.isNotBlank() }
    private val p = WordPredictor(words("words_en.txt"), words("words_hinglish.txt"))

    @Test fun completesEnglishAndHinglish() {
        assertTrue("tomorrow" in p.suggest("tomo", ""))
        assertTrue("meeting" in p.suggest("meeti", ""))
        assertTrue("aaunga" in p.suggest("aau", "main"))
        assertTrue("bhejunga" in p.suggest("bhejun", ""))
    }

    @Test fun offersCorrectionsForTypingMistakes() {
        for ((typed, meant) in listOf("tomorow" to "tomorrow", "recieve" to "receive", "teh" to "the", "paymemt" to "payment", "dont" to "don't"))
            assertTrue("$typed -> ${p.suggest(typed, "")}", meant in p.suggest(typed, ""))
    }

    @Test fun hinglishIsNeverTreatedAsAMistake() {
        for (w in listOf("kal", "aaunga", "nahi", "bhej", "kya", "hai", "theek")) assertEquals(w, p.suggest(w, "")[0])
    }

    @Test fun keepsCapitals() {
        assertTrue("Tomorrow" in p.suggest("Tomo", ""))
        assertTrue("MEETING" in p.suggest("MEETI", ""))
        assertTrue("I" in p.suggest("", ""))
    }

    @Test fun learnsYourWordsAfterTwoUsesAndCanForget() {
        assertFalse("zorvexa" in p.suggest("zorv", ""))
        p.learn("Zorvexa", "hello")
        assertFalse("zorvexa" in p.suggest("zorv", ""))
        p.learn("Zorvexa", "hello")
        assertTrue("zorvexa" in p.suggest("zorv", ""))
        assertEquals("zorvexa", p.suggest("", "hello")[0])
        val copy = WordPredictor(words("words_en.txt"), emptyList()).also { it.import(p.export() + "broken line\n\t\n") }
        assertTrue("zorvexa" in copy.suggest("zorv", ""))
        p.forget()
        assertFalse("zorvexa" in p.suggest("zorv", ""))
    }

    @Test fun numbersAndCodesAreNotLearned() {
        repeat(3) { p.learn("482913", ""); p.learn("ab12", "") }
        assertEquals("", p.export())
    }

    @Test fun isFastEnoughForEveryKey() {
        val typed = listOf("t", "th", "a", "s", "tomorow", "recieve", "bhejunga", "xqzvw", "")
        repeat(200) { typed.forEach { p.suggest(it, "i") } }
        val start = System.nanoTime()
        repeat(100) { typed.forEach { p.suggest(it, "i") } }
        val ms = (System.nanoTime() - start) / 1e6 / (100 * typed.size)
        println("suggestion time: %.2f ms".format(ms))
        assertTrue("$ms ms", ms < 5)
    }

    @Test fun trackerFollowsTheWordBeingTyped() {
        val t = WordTracker()
        assertEquals(null, t.typed("a")); assertEquals("", t.word) // position unknown yet
        t.reset("kal mai", ""); assertEquals("mai", t.word); assertEquals("kal", t.previous)
        t.typed("n"); assertEquals("main", t.word)
        assertEquals("main", t.typed(" ")); assertEquals("main", t.previous)
        t.typed("a"); t.typed("b"); t.deleted(); assertEquals("a", t.word)
        assertEquals("a", t.typed(". ")); assertEquals("", t.previous)
        t.deleted(); assertFalse(t.known)
        t.reset("hel", "lo"); assertEquals("", t.word) // inside a word: offer nothing
    }
}
