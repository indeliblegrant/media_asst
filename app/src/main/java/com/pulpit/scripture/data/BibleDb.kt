package com.pulpit.scripture.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.io.File

data class Verse(val book: Int, val chapter: Int, val verse: Int, val text: String)

/** Read-only access to the bundled KJV (assets/kjv.db: table `verses` + FTS4 table `verses_fts`). */
class BibleDb(private val context: Context) {
    private val db: SQLiteDatabase by lazy { open() }

    private fun open(): SQLiteDatabase {
        val target = File(context.filesDir, "kjv.db")
        val stamp = File(context.filesDir, "kjv.db.ok")
        val size = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        if (!target.exists() || !stamp.exists() || stamp.readText() != size.toString()) {
            context.assets.open("kjv.db").use { input -> target.outputStream().use { input.copyTo(it) } }
            stamp.writeText(size.toString())
        }
        return SQLiteDatabase.openDatabase(target.path, null, SQLiteDatabase.OPEN_READONLY)
    }

    private fun readVerses(sql: String, args: Array<String>): List<Verse> =
        db.rawQuery(sql, args).use { c ->
            buildList { while (c.moveToNext()) add(Verse(c.getInt(0), c.getInt(1), c.getInt(2), c.getString(3))) }
        }

    fun chapter(book: Int, chapter: Int): List<Verse> = readVerses(
        "SELECT book,chapter,verse,text FROM verses WHERE book=? AND chapter=? ORDER BY verse",
        arrayOf(book.toString(), chapter.toString())
    )

    fun range(book: Int, chapter: Int, from: Int, to: Int): List<Verse> = readVerses(
        "SELECT book,chapter,verse,text FROM verses WHERE book=? AND chapter=? AND verse BETWEEN ? AND ? ORDER BY verse",
        arrayOf(book.toString(), chapter.toString(), from.toString(), to.toString())
    )

    fun verseCount(book: Int, chapter: Int): Int =
        db.rawQuery("SELECT COUNT(*) FROM verses WHERE book=? AND chapter=?", arrayOf(book.toString(), chapter.toString()))
            .use { if (it.moveToFirst()) it.getInt(0) else 0 }

    /**
     * Finds verses for a spoken quotation: 1) exact phrase, 2) all words, 3) best-overlap OR search.
     * Returns at most [limit] verses, best first.
     */
    fun searchQuote(words: List<String>, limit: Int = 4): List<Verse> {
        val terms = words.map { w -> w.filter { it.isLetterOrDigit() } }.filter { it.isNotEmpty() }
        if (terms.isEmpty()) return emptyList()
        val found = LinkedHashMap<Int, Verse>()

        fun run(match: String, max: Int): List<Pair<Int, Verse>> =
            try {
                db.rawQuery(
                    "SELECT v.id,v.book,v.chapter,v.verse,v.text FROM verses v " +
                        "JOIN verses_fts f ON f.rowid=v.id WHERE verses_fts MATCH ? LIMIT $max",
                    arrayOf(match)
                ).use { c ->
                    buildList { while (c.moveToNext()) add(c.getInt(0) to Verse(c.getInt(1), c.getInt(2), c.getInt(3), c.getString(4))) }
                }
            } catch (e: Exception) { emptyList() }

        if (terms.size >= 2) run("\"${terms.joinToString(" ")}\"", limit).forEach { found[it.first] = it.second }
        if (found.size < limit) run(terms.joinToString(" "), limit * 3).forEach { if (found.size < limit) found.putIfAbsent(it.first, it.second) }
        if (found.size < limit && terms.size >= 2) {
            val key = terms.distinct().sortedByDescending { it.length }.take(8)
            run(key.joinToString(" OR "), 300)
                .map { (id, v) -> Triple(id, v, key.count { v.text.lowercase().contains(it) }) }
                .sortedByDescending { it.third }
                .forEach { if (found.size < limit) found.putIfAbsent(it.first, it.second) }
        }
        return found.values.take(limit)
    }
}
