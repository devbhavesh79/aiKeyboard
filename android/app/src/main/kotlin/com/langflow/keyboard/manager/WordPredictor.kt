package com.langflow.keyboard.manager

/**
 * Suggests words while typing, completely on the phone.
 * It only offers words. It never changes what was typed by itself: Hinglish would be "corrected" into nonsense.
 */
class WordPredictor(english: List<String>, hinglish: List<String>) {

    private val rank = HashMap<String, Int>(english.size * 2) // lower = more common
    private val sorted: List<String>
    private val learned = HashMap<String, Int>()
    private val pairs = HashMap<String, HashMap<String, Int>>()

    init {
        english.forEachIndexed { i, w -> rank[w] = i }
        hinglish.forEachIndexed { i, w -> rank[w] = minOf(rank[w] ?: Int.MAX_VALUE, i * 5) }
        sorted = rank.keys.sorted()
    }

    /** Up to three words, best first. */
    @Synchronized
    fun suggest(typed: String, previous: String): List<String> {
        val word = typed.lowercase()
        if (word.isEmpty()) return next(previous.lowercase()).map { shape(it, "") }

        val scores = HashMap<String, Int>()
        fun offer(w: String, score: Int) { if (score < (scores[w] ?: Int.MAX_VALUE)) scores[w] = score }

        val after = pairs[previous.lowercase()]
        for (w in completions(word)) offer(w, score(w) + (w.length - word.length) * 120)
        for ((w, n) in learned) if (n >= LEARN_AFTER && w.startsWith(word)) offer(w, score(w))
        if (word.length >= 3 && word !in rank) for (w in nearby(word)) offer(w, score(w) + 1500)
        after?.forEach { (w, n) -> if (w.startsWith(word)) offer(w, score(w) - 3000 * n) }
        scores.remove(word)

        val best = scores.entries.sortedWith(compareBy({ it.value }, { it.key })).map { it.key }
        // A real word stays the first choice; the others are what it could become.
        val list = if (isKnown(word)) listOf(word) + withApostrophe(word) + best else best
        return list.take(3).map { shape(it, typed) }.distinct()
    }

    private fun next(previous: String): List<String> =
        (pairs[previous]?.entries?.sortedByDescending { it.value }?.map { it.key }.orEmpty() + (FOLLOWS[previous] ?: STARTERS)).distinct().take(3)

    fun isKnown(word: String) = word in rank || (learned[word] ?: 0) >= LEARN_AFTER

    private fun score(w: String) = (rank[w] ?: 6000) - minOf(learned[w] ?: 0, 20) * 400

    private fun completions(prefix: String): List<String> {
        var i = sorted.binarySearch(prefix).let { if (it < 0) -it - 1 else it }
        val found = ArrayList<String>()
        while (i < sorted.size && sorted[i].startsWith(prefix)) found += sorted[i++]
        return if (found.size <= 40) found else found.sortedBy { rank[it] }.take(40)
    }

    /** Known words one typing mistake away: a wrong neighbouring key, a missing or extra letter, two letters swapped. */
    private fun nearby(word: String): Set<String> {
        val out = HashSet<String>()
        fun check(w: String) { if (isKnown(w)) out += w }
        for (i in word.indices) {
            check(word.removeRange(i, i + 1))
            if (i + 1 < word.length) check(word.substring(0, i) + word[i + 1] + word[i] + word.substring(i + 2))
            for (c in NEIGHBOURS[word[i]].orEmpty()) check(word.substring(0, i) + c + word.substring(i + 1))
        }
        for (i in 0..word.length) for (c in "abcdefghijklmnopqrstuvwxyz'") check(word.substring(0, i) + c + word.substring(i))
        return out
    }

    /** dont -> don't, im -> i'm. */
    private fun withApostrophe(word: String): List<String> =
        (1 until word.length).map { word.substring(0, it) + "'" + word.substring(it) }.filter { it in rank }

    private fun shape(word: String, typed: String): String = when {
        word == "i" || word.startsWith("i'") -> word.replaceFirstChar { 'I' }
        typed.length > 1 && typed.all { it.isUpperCase() || it == '\'' } -> word.uppercase()
        typed.firstOrNull()?.isUpperCase() == true -> word.replaceFirstChar(Char::uppercaseChar)
        else -> word
    }

    // --- Learning ------------------------------------------------------------------------

    @Synchronized
    fun learn(word: String, previous: String) {
        val w = word.lowercase()
        if (w.length !in 2..24 || !w.all { it.isLetter() || it == '\'' }) return
        learned[w] = (learned[w] ?: 0) + 1
        val p = previous.lowercase()
        if (p.isNotEmpty()) pairs.getOrPut(p) { HashMap() }.let { it[w] = (it[w] ?: 0) + 1 }
        if (learned.size > MAX_LEARNED) learned.entries.sortedBy { it.value }.take(MAX_LEARNED / 4).forEach { learned.remove(it.key) }
        if (pairs.size > MAX_LEARNED) pairs.keys.take(MAX_LEARNED / 4).forEach(pairs::remove)
    }

    @Synchronized
    fun forget() { learned.clear(); pairs.clear() }

    @Synchronized
    fun export(): String = buildString {
        learned.forEach { (w, n) -> append(w).append('\t').append(n).append('\n') }
        pairs.forEach { (p, m) -> m.forEach { (w, n) -> append(p).append(' ').append(w).append('\t').append(n).append('\n') } }
    }

    @Synchronized
    fun import(text: String) = text.lineSequence().forEach { line ->
        val n = line.substringAfter('\t', "").toIntOrNull() ?: return@forEach
        val words = line.substringBefore('\t').split(' ')
        if (words.size == 1) learned[words[0]] = n else pairs.getOrPut(words[0]) { HashMap() }[words[1]] = n
    }

    companion object {
        private const val LEARN_AFTER = 2
        private const val MAX_LEARNED = 2000
        private val STARTERS = listOf("i", "thanks", "please")
        private val FOLLOWS = mapOf(
            "i" to "am will have", "am" to "not going on", "will" to "be send call", "can" to "you we i", "could" to "you we i", "you" to "please are can",
            "please" to "send share check", "thank" to "you", "thanks" to "for a and", "good" to "morning evening night", "how" to "are much is",
            "are" to "you we they", "let" to "me us", "let's" to "meet go start", "do" to "you not we", "send" to "me the it", "the" to "same file payment",
            "main" to "kal aaj abhi", "kal" to "milte aaunga subah", "aaj" to "nahi shaam kal", "kya" to "aap tum hua", "aap" to "kab kaise kahan", "nahi" to "hai aaunga kar",
            "ho" to "gaya raha jayega", "kar" to "raha diya do", "theek" to "hai", "bhej" to "do dunga raha", "kaise" to "ho hai", "mujhe" to "bhi kal nahi"
        ).mapValues { it.value.split(" ") }

        private val NEIGHBOURS = mapOf(
            'q' to "wa", 'w' to "qeas", 'e' to "wrsd", 'r' to "etdf", 't' to "ryfg", 'y' to "tugh", 'u' to "yihj", 'i' to "uojk", 'o' to "ipkl", 'p' to "ol",
            'a' to "qwsz", 's' to "awedxz", 'd' to "serfcx", 'f' to "drtgvc", 'g' to "ftyhbv", 'h' to "gyujnb", 'j' to "huikmn", 'k' to "jiolm", 'l' to "kop",
            'z' to "asx", 'x' to "zsdc", 'c' to "xdfv", 'v' to "cfgb", 'b' to "vghn", 'n' to "bhjm", 'm' to "njk"
        )
    }
}

/** Knows the word being typed without asking the other app after every key. */
class WordTracker {
    var word = ""; private set
    var previous = ""; private set
    /** False after the cursor went somewhere unknown; then [reset] is needed. */
    var known = false; private set

    /** Returns the word that was just finished, if any. */
    fun typed(text: String): String? {
        if (!known) return null
        if (text.length == 1 && (text[0].isLetter() || text[0] == '\'')) { word += text; return null }
        val finished = word.ifEmpty { null }
        when {
            text.any { it in ".!?\n" } -> previous = ""
            finished != null -> previous = finished
        }
        word = ""
        return finished
    }

    fun deleted() { if (known && word.isNotEmpty()) word = word.dropLast(1) else known = false }
    fun lost() { known = false; word = ""; previous = "" }

    fun reset(before: String, after: String) {
        val letters = { c: Char -> c.isLetter() || c == '\'' }
        known = true
        if (after.firstOrNull()?.let(letters) == true) { word = ""; previous = ""; return } // in the middle of a word
        word = before.takeLastWhile(letters)
        val rest = before.dropLast(word.length)
        previous = if (rest.endsWith(" ")) rest.trimEnd(' ').takeLastWhile(letters) else ""
    }

    fun replaced(newWord: String) { previous = newWord; word = ""; known = true }
}
