package com.pulpit.scripture

import android.app.Application
import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pulpit.scripture.data.*
import com.pulpit.scripture.parser.Parsed
import com.pulpit.scripture.parser.ScriptureParser
import com.pulpit.scripture.voice.ModelState
import com.pulpit.scripture.voice.VoskManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Screen {
    data object Home : Screen
    data object Books : Screen
    data class Chapters(val book: Int) : Screen
    data class Verses(val book: Int, val chapter: Int) : Screen
    data class Reader(val book: Int, val chapter: Int, val from: Int?, val to: Int?) : Screen
    data object Notes : Screen
}

/** One tappable result card. [text] is the full scripture text (null when we only know the book). */
data class MatchOption(
    val book: Int,
    val chapter: Int?,
    val from: Int?,
    val to: Int?,
    val title: String,
    val text: String?
)

enum class ListenState { Idle, Listening, Working }

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("pulpit", Context.MODE_PRIVATE)
    val bible = BibleDb(app)
    private val vosk = VoskManager(app)
    private val dao = UserDb.get(app).bookmarks()

    val modelState: StateFlow<ModelState> = vosk.state

    var darkMode by mutableStateOf(prefs.getBoolean("dark", true))
        private set
    var fontSize by mutableStateOf(prefs.getInt("font", 24))
        private set

    var listenState by mutableStateOf(ListenState.Idle)
        private set
    var heard by mutableStateOf("")
        private set
    var message by mutableStateOf<String?>(null)
        private set
    val options = mutableStateListOf<MatchOption>()

    val stack = mutableStateListOf<Screen>(Screen.Home)
    val current: Screen get() = stack.last()

    init { viewModelScope.launch { vosk.prepare() } }

    // ----- navigation -----
    fun go(s: Screen) { stack.add(s) }
    fun back(): Boolean { if (stack.size > 1) { stack.removeAt(stack.size - 1); return true }; return false }
    fun replace(s: Screen) { stack[stack.size - 1] = s }
    fun home() { while (stack.size > 1) stack.removeAt(stack.size - 1) }

    // ----- settings -----
    fun toggleTheme() { darkMode = !darkMode; prefs.edit().putBoolean("dark", darkMode).apply() }
    fun changeFont(delta: Int) { fontSize = (fontSize + delta).coerceIn(16, 44); prefs.edit().putInt("font", fontSize).apply() }

    // ----- bookmarks -----
    fun bookmarks(): Flow<List<Bookmark>> = dao.observeAll()
    fun chapterBookmarks(book: Int, chapter: Int): Flow<List<Bookmark>> = dao.observeChapter(book, chapter)
    fun saveBookmark(book: Int, chapter: Int, verse: Int, note: String) =
        viewModelScope.launch { dao.upsert(Bookmark(book = book, chapter = chapter, verse = verse, note = note.trim())) }
    fun removeBookmark(book: Int, chapter: Int, verse: Int) = viewModelScope.launch { dao.delete(book, chapter, verse) }

    // ----- voice -----
    fun startListening() {
        if (modelState.value !is ModelState.Ready) { message = "Speech engine is still getting ready…"; return }
        options.clear(); heard = ""; message = null
        listenState = ListenState.Listening
        buzz(40)
        vosk.startListening(
            onPartial = { heard = it },
            onFinal = { text -> if (listenState == ListenState.Listening) { vosk.stopListening(); process(text) } },
            fail = { err -> vosk.stopListening(); listenState = ListenState.Idle; message = err }
        )
    }

    /** Tapping the button while listening ends the sentence now. */
    fun stopListening() {
        if (listenState != ListenState.Listening) return
        listenState = ListenState.Working
        vosk.stopListening()
        if (heard.isNotBlank()) process(heard) else { listenState = ListenState.Idle; message = "Didn't catch that. Tap and try again." }
    }

    fun clearResults() { options.clear(); heard = ""; message = null }

    private fun process(text: String) {
        heard = text
        listenState = ListenState.Working
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { resolve(ScriptureParser.parse(text)) }
            options.clear(); options.addAll(result)
            message = if (result.isEmpty()) "No scripture found for “$text”. Try again, or browse below." else null
            listenState = ListenState.Idle
            buzz(25)
        }
    }

    private fun resolve(p: Parsed): List<MatchOption> = when (p) {
        is Parsed.None -> emptyList()
        is Parsed.Quote -> bible.searchQuote(p.words, 4).map { v ->
            MatchOption(v.book, v.chapter, v.verse, v.verse, "${BibleBooks.byId(v.book).name} ${v.chapter}:${v.verse}", v.text)
        }
        is Parsed.Reference -> {
            val list = ArrayList<MatchOption>()
            for (b in p.books) {
                if (list.size >= 4) break
                val ch = p.chapter
                if (ch == null) { list.add(MatchOption(b.id, null, null, null, "Open ${b.name}", null)); continue }
                if (ch < 1 || ch > b.chapters) continue
                val count = bible.verseCount(b.id, ch)
                val from = p.verseStart?.takeIf { it in 1..count }
                val to = if (from != null) (p.verseEnd ?: from).coerceIn(from, count) else null
                val verses = if (from != null) bible.range(b.id, ch, from, to!!) else bible.chapter(b.id, ch).take(3)
                val ref = when {
                    from == null -> "${b.name} $ch"
                    to == from -> "${b.name} $ch:$from"
                    else -> "${b.name} $ch:$from\u2013$to"
                }
                val text = verses.joinToString("  ") { if (from != null && to != from) "${it.verse} ${it.text}" else it.text } +
                    if (from == null) " …" else ""
                list.add(MatchOption(b.id, ch, from, to, ref, text))
            }
            // Nothing valid for the spoken chapter? Offer the books themselves.
            if (list.isEmpty()) p.books.take(4).forEach { list.add(MatchOption(it.id, null, null, null, "Open ${it.name}", null)) }
            list
        }
    }

    fun open(o: MatchOption) {
        clearResults()
        when {
            o.chapter == null -> go(Screen.Chapters(o.book))
            else -> go(Screen.Reader(o.book, o.chapter, o.from, o.to))
        }
    }

    @Suppress("DEPRECATION")
    private fun buzz(ms: Long) {
        val ctx = getApplication<Application>()
        val v: Vibrator? = if (Build.VERSION.SDK_INT >= 31)
            (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        else ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        if (Build.VERSION.SDK_INT >= 26) v?.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
        else v?.vibrate(ms)
    }

    override fun onCleared() { vosk.release() }
}
