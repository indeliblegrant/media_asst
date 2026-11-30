package com.pulpit.scripture.parser

import com.pulpit.scripture.data.Book
import com.pulpit.scripture.data.BibleBooks

sealed interface Parsed {
    /** [books] are candidates, best first (e.g. John, then 1 John, 2 John, 3 John). */
    data class Reference(
        val books: List<Book>,
        val chapter: Int?,
        val verseStart: Int?,
        val verseEnd: Int?
    ) : Parsed

    /** A quoted phrase to search for in the KJV text. */
    data class Quote(val words: List<String>) : Parsed
    data object None : Parsed
}

/**
 * Turns a spoken preaching sentence into a scripture reference (with homophone and
 * sound-alike handling) or, failing that, a quoted phrase to full-text search.
 */
object ScriptureParser {

    // ---------- number words ----------
    private val UNITS = mapOf(
        "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5,
        "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9
    )
    private val TEENS = mapOf(
        "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13, "fourteen" to 14,
        "fifteen" to 15, "sixteen" to 16, "seventeen" to 17, "eighteen" to 18, "nineteen" to 19
    )
    private val TENS = mapOf(
        "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50,
        "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90
    )
    private val ORDINALS = mapOf("first" to "1", "second" to "2", "third" to "3")
    private val NUMBERED_STEMS = setOf("samuel", "kings", "chronicles", "corinthians", "thessalonians", "timothy", "peter", "john")

    private fun sub(w: List<String>, j: Int): Pair<Int, Int> {
        val a = w.getOrNull(j) ?: return 0 to 0
        TEENS[a]?.let { return it to 1 }
        TENS[a]?.let { t ->
            val u = UNITS[w.getOrNull(j + 1)]
            return if (u != null) (t + u) to 2 else t to 1
        }
        UNITS[a]?.let { return it to 1 }
        return 0 to 0
    }

    /** Parses a spoken number starting at [i]. Returns (value, tokensConsumed) or null. */
    private fun spokenNumber(w: List<String>, i: Int): Pair<Int, Int>? {
        val first = w.getOrNull(i) ?: return null
        first.toIntOrNull()?.let { return it to 1 }
        var j = i
        val u = UNITS[first]
        if (u != null && w.getOrNull(j + 1) == "hundred") {
            var total = u * 100
            j += 2
            if (w.getOrNull(j) == "and" && sub(w, j + 1).second > 0) j++
            val (v, n) = sub(w, j)
            total += v; j += n
            return total to (j - i)
        }
        val (v, n) = sub(w, i)
        return if (n > 0) v to n else null
    }

    /** Lower-cases, splits "3:21" / "21-25", converts number words to digits. */
    fun tokenize(text: String): List<String> {
        var t = text.lowercase().replace("'", "")
        t = t.replace(Regex("(\\d+)\\s*:\\s*(\\d+)"), "$1 verse $2")
        t = t.replace(Regex("(\\d+)\\s*[-\u2013\u2014]\\s*(\\d+)"), "$1 through $2")
        val words = t.replace(Regex("[^a-z0-9 ]"), " ").trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val out = ArrayList<String>()
        var i = 0
        while (i < words.size) {
            val ord = ORDINALS[words[i]]
            if (ord != null && words.getOrNull(i + 1) in NUMBERED_STEMS) { out.add(ord); i++; continue }
            val isNumWord = words[i] in UNITS || words[i] in TEENS || words[i] in TENS
            val num = if (isNumWord) spokenNumber(words, i) else null
            if (num != null) { out.add(num.first.toString()); i += num.second } else { out.add(words[i]); i++ }
        }
        return out
    }

    // ---------- book lookup ----------
    private fun id(name: String) = BibleBooks.all.first { it.name == name }.id

    /** Exact spoken names -> candidate book ids (primary first). */
    private val exact: Map<String, List<Int>> = buildMap {
        for (b in BibleBooks.all) put(b.name.lowercase(), candidates(b.id))
        // un-numbered stems: "john", "kings", "samuel"... -> whole family in canonical order
        for (b in BibleBooks.all) {
            val stem = b.name.removePrefix("1 ").removePrefix("2 ").removePrefix("3 ").lowercase()
            if (stem != b.name.lowercase()) putIfAbsent(stem, BibleBooks.family(b).map { it.id })
        }
        put("john", candidates(id("John")))
        put("psalm", listOf(id("Psalms"))); put("song of songs", listOf(id("Song of Solomon")))
        put("songs of solomon", listOf(id("Song of Solomon"))); put("song of solomon", listOf(id("Song of Solomon")))
        put("revelations", listOf(id("Revelation"))); put("revelation of john", listOf(id("Revelation")))
        put("acts of the apostles", listOf(id("Acts")))
    }

    /** Spoken mis-hearings. Only trusted when followed by a chapter number (or said on their own). */
    private val homophones: Map<String, Int> = mapOf(
        "arms" to "Psalms", "songs" to "Psalms", "palms" to "Psalms", "salms" to "Psalms", "sums" to "Psalms", "sounds" to "Psalms",
        "file lemon" to "Philemon", "file a mon" to "Philemon", "fill a mon" to "Philemon", "file lemons" to "Philemon", "feel a mon" to "Philemon",
        "tight us" to "Titus", "tie tus" to "Titus", "tied us" to "Titus", "tight as" to "Titus",
        "flip pins" to "Philippians", "flipping ends" to "Philippians", "flip ins" to "Philippians", "philippines" to "Philippians", "fill a pians" to "Philippians",
        "have a cook" to "Habakkuk", "habit cook" to "Habakkuk", "have a kook" to "Habakkuk", "hab a cook" to "Habakkuk", "have a cuck" to "Habakkuk",
        "he brews" to "Hebrews", "hebrew" to "Hebrews", "roman" to "Romans", "galatian" to "Galatians", "gal asians" to "Galatians",
        "a fusions" to "Ephesians", "ephesian" to "Ephesians", "colossian" to "Colossians", "judge" to "Judges",
        "exit us" to "Exodus", "easter" to "Esther", "hose a" to "Hosea", "joe l" to "Joel", "jonas" to "Jonah",
        "gen is is" to "Genesis", "proverb" to "Proverbs", "lamentation" to "Lamentations", "my ka" to "Micah", "hag guy" to "Haggai"
    ).mapValues { id(it.value) }

    private fun candidates(primary: Int): List<Int> =
        listOf(primary) + BibleBooks.family(BibleBooks.byId(primary)).map { it.id }.filter { it != primary }

    // ---------- phonetic fuzzy matching ----------
    private fun phoneticKey(s: String): String {
        var t = s.lowercase().filter { it.isLetter() }
        t = t.replace("ph", "f").replace("gh", "").replace("ck", "k").replace("c", "k")
            .replace("x", "ks").replace("q", "k").replace("wh", "w").replace("kn", "n")
        if (t.isEmpty()) return t
        val sb = StringBuilder().append(t[0])
        for (k in 1 until t.length) if (t[k] !in "aeiouy" && t[k] != sb.last()) sb.append(t[k])
        return sb.toString()
    }

    private fun lev(a: String, b: String): Int {
        val d = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = d[0]; d[0] = i
            for (j in 1..b.length) {
                val tmp = d[j]
                d[j] = minOf(d[j] + 1, d[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = tmp
            }
        }
        return d[b.length]
    }

    private val bookKeys: List<Pair<Int, String>> by lazy {
        BibleBooks.all.map { it.id to phoneticKey(it.name.removePrefix("1 ").removePrefix("2 ").removePrefix("3 ")) }
    }

    /** Best sound-alike books for [phrase], best first (max 4). */
    private fun soundAlikes(phrase: String): List<Int> {
        homophones[phrase]?.let { return candidates(it) }
        val key = phoneticKey(phrase)
        if (key.length < 3) return emptyList()
        val scored = bookKeys.map { (bid, k) ->
            val sim = 1.0 - lev(key, k).toDouble() / maxOf(key.length, k.length)
            bid to sim
        }.filter { it.second >= 0.72 }.sortedByDescending { it.second }
        if (scored.isEmpty()) return emptyList()
        val top = scored.first().first
        val result = LinkedHashSet<Int>(candidates(top))
        scored.drop(1).forEach { result.add(it.first) }
        return result.take(4)
    }

    // ---------- reference parsing ----------
    private val CHAPTER_WORDS = setOf("chapter", "chapters")
    private val VERSE_WORDS = setOf("verse", "verses", "versus", "colon", "vs")
    private val CONNECTORS = setOf("to", "through", "thru", "until", "till", "dash")
    private val NOT_BOOK = CHAPTER_WORDS + VERSE_WORDS + CONNECTORS + setOf("and", "the", "of", "at", "in", "a", "is", "it", "from")

    private fun num(t: List<String>, p: Int, afterKeyword: Boolean = false): Int? {
        val s = t.getOrNull(p) ?: return null
        s.toIntOrNull()?.let { return it }
        if (afterKeyword && (s == "to" || s == "too")) return 2   // "chapter to" = chapter 2
        return null
    }

    private fun readNumbers(t: List<String>, start: Int, book: Book): Triple<Int?, Int?, Int?> {
        var p = start
        var chapter: Int? = null
        var v1: Int? = null
        var v2: Int? = null
        var sawChapterWord = false
        if (t.getOrNull(p) in CHAPTER_WORDS) { sawChapterWord = true; p++ }
        val first = num(t, p, sawChapterWord)
        if (first != null) {
            if (book.chapters == 1 && !sawChapterWord) {          // Jude 3, Philemon 1:5, 2 John 4
                v1 = first; p++
                if (t.getOrNull(p) in CONNECTORS) v2 = num(t, p + 1)
                return Triple(1, v1, v2)
            }
            chapter = first; p++
        } else if (book.chapters == 1 && t.getOrNull(p) in VERSE_WORDS) {
            chapter = 1
        } else return Triple(null, null, null)

        val hadVerseWord = t.getOrNull(p) in VERSE_WORDS
        if (hadVerseWord) p++
        val vFirst = num(t, p, hadVerseWord)
        if (vFirst != null && (hadVerseWord || t.getOrNull(p)?.toIntOrNull() != null)) {
            v1 = vFirst; p++
            if (t.getOrNull(p) in CONNECTORS) v2 = num(t, p + 1)
            val a = v1; val b = v2
            if (a != null && b != null && b < a) v2 = null
        }
        return Triple(chapter, v1, v2)
    }

    private fun isNumberAhead(t: List<String>, p: Int): Boolean =
        t.getOrNull(p)?.toIntOrNull() != null ||
            (t.getOrNull(p) in CHAPTER_WORDS) || (t.getOrNull(p) in VERSE_WORDS)

    fun parse(text: String): Parsed {
        val t = tokenize(text)
        if (t.isEmpty()) return Parsed.None

        // 1) exact book names ("john", "1 john", "song of solomon") followed by numbers
        for (i in t.indices) {
            for (n in 3 downTo 1) {
                if (i + n > t.size) continue
                val phrase = t.subList(i, i + n).joinToString(" ")
                val ids = exact[phrase] ?: continue
                if (isNumberAhead(t, i + n) || t.size <= 4) return build(ids, t, i + n)
            }
        }
        // 2) sound-alikes ("file lemon", "tight us") directly followed by a chapter number
        for (i in t.indices) {
            for (n in 3 downTo 1) {
                if (i + n > t.size) continue
                val part = t.subList(i, i + n)
                if (part.any { it in NOT_BOOK || it.toIntOrNull() != null }) continue
                if (!isNumberAhead(t, i + n)) continue
                val ids = soundAlikes(part.joinToString(" "))
                if (ids.isNotEmpty()) return build(ids, t, i + n)
            }
        }
        // 3) a short utterance that is just a (mis-heard) book name
        val core = t.filter { it !in NOT_BOOK }
        if (core.size in 1..3 && core.none { it.toIntOrNull() != null }) {
            val ids = soundAlikes(core.joinToString(" "))
            if (ids.isNotEmpty()) return Parsed.Reference(ids.map { BibleBooks.byId(it) }, null, null, null)
        }
        // 4) otherwise treat it as a quotation
        val quote = extractQuote(text)
        return if (quote.size >= 2) Parsed.Quote(quote) else Parsed.None
    }

    private fun build(ids: List<Int>, t: List<String>, numbersAt: Int): Parsed.Reference {
        val books = ids.map { BibleBooks.byId(it) }
        val (c, v1, v2) = readNumbers(t, numbersAt, books.first())
        return Parsed.Reference(books, c, v1, v2)
    }

    // ---------- quotation extraction ----------
    private val LEAD_FILLER = setOf(
        "and", "so", "now", "then", "but", "look", "looking", "turn", "listen", "let", "us", "lets",
        "read", "see", "your", "bibles", "bible", "with", "me", "okay", "church"
    )
    private val MARKERS = setOf("written", "says", "say", "reads", "said", "saying")

    fun extractQuote(text: String): List<String> {
        var w = text.lowercase().replace("'", "").replace(Regex("[^a-z ]"), " ").trim()
            .split(Regex("\\s+")).filter { it.isNotEmpty() }
        val head = w.take(9)
        val m = head.indexOfLast { it in MARKERS }
        if (m >= 0) {
            w = w.drop(m + 1)
            if (w.firstOrNull() in setOf("in", "that", "here", "this")) w = w.drop(1)
        } else {
            w = w.dropWhile { it in LEAD_FILLER }
        }
        return w
    }
}
