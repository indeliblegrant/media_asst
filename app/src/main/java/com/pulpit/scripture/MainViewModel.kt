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
import com.pulpit.scripture.voice.WhisperEngine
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
    data object History : Screen
}

/** One tappable result. Only the reference is shown, e.g. "3 John 1:2". */
data class MatchOption(val book: Int, val chapter: Int?, val from: Int?, val to: Int?, val title: String)

/** One entry in the reading history. */
data class HistoryItem(val book: Int, val chapter: Int, val from: Int?, val to: Int?) {
    val title: String get() = refTitle(book, chapter, from, to)
}

fun refTitle(book: Int, chapter: Int, from: Int?, to: Int?): String {
    val name = BibleBooks.byId(book).name
    return when {
        from == null -> "$name $chapter"
        to == null || to == from -> "$name $chapter:$from"
        else -> "$name $chapter:$from\u2013$to"
    }
}

enum class ListenState { Idle, Listening, Working }

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("pulpit", Context.MODE_PRIVATE)
    val bible = BibleDb(app)
    private val whisper = WhisperEngine(app)
    private val dao = UserDb.get(app).bookmarks()

    val modelState: StateFlow<ModelState> = whisper.state

    var darkMode by mutableStateOf(prefs.getBoolean("dark", true))
        private set
    var fontSize by mutableStateOf(prefs.getInt("font", 24))
        private set
    var micIndex by mutableStateOf(prefs.getInt("mic", 0).coerceIn(0, WhisperEngine.MIC_SOURCES.size - 1))
        private set

    var listenState by mutableStateOf(ListenState.Idle)
        private set
    var heard by mutableStateOf("")
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var level by mutableStateOf(0f)
        private set
    val options = mutableStateListOf<MatchOption>()

    val history = mutableStateListOf<HistoryItem>()
    val stack = mutableStateListOf<Screen>(Screen.Home)
    val current: Screen get() = stack.last()

    init {
        loadHistory()
        viewModelScope.launch { whisper.prepare() }
    }

    // ----- navigation -----
    fun go(s: Screen) { stack.add(s); if (s is Screen.Reader) addHistory(s) }
    fun replace(s: Screen) { stack[stack.size - 1] = s; if (s is Screen.Reader) addHistory(s) }
    fun back(): Boolean { if (stack.size > 1) { stack.removeAt(stack.size - 1); return true }; return false }
    fun home() { while (stack.size > 1) stack.removeAt(stack.size - 1) }

    // ----- settings -----
    fun toggleTheme() { darkMode = !darkMode; prefs.edit().putBoolean("dark", darkMode).apply() }
    fun changeFont(delta: Int) { fontSize = (fontSize + delta).coerceIn(16, 44); prefs.edit().putInt("font", fontSize).apply() }
    fun setMic(i: Int) { micIndex = i; prefs.edit().putInt("mic", i).apply() }

    // ----- bookmarks -----
    fun bookmarks(): Flow<List<Bookmark>> = dao.observeAll()
    fun chapterBookmarks(book: Int, chapter: Int): Flow<List<Bookmark>> = dao.observeChapter(book, chapter)
    fun saveBookmark(book: Int, chapter: Int, verse: Int, note: String) =
        viewModelScope.launch { dao.upsert(Bookmark(book = book, chapter = chapter, verse = verse, note = note.trim())) }
    fun removeBookmark(book: Int, chapter: Int, verse: Int) = viewModelScope.launch { dao.delete(book, chapter, verse) }

    // ----- history (kept on the phone, newest first) -----
    private fun loadHistory() {
        val raw = prefs.getString("history", "") ?: ""
        for (part in raw.split(';')) {
            val f = part.split(':')
            if (f.size != 4) continue
            val b = f[0].toIntOrNull() ?: continue
            val c = f[1].toIntOrNull() ?: continue
            if (b !in 1..66) continue
            history.add(HistoryItem(b, c, f[2].toIntOrNull(), f[3].toIntOrNull()))
        }
    }

    private fun saveHistory() {
        val text = history.joinToString(";") { "${it.book}:${it.chapter}:${it.from ?: "-"}:${it.to ?: "-"}" }
        prefs.edit().putString("history", text).apply()
    }

    private fun addHistory(r: Screen.Reader) {
        val from = r.from
        val to = if (from != null) (r.to ?: from) else null
        val item = HistoryItem(r.book, r.chapter, from, to)
        history.removeAll { it == item }
        history.add(0, item)
        while (history.size > 200) history.removeAt(history.size - 1)
        saveHistory()
    }

    fun clearHistory() { history.clear(); saveHistory() }

    // ----- voice -----
    fun startListening() {
        if (listenState != ListenState.Idle) return
        if (modelState.value !is ModelState.Ready) { message = "The speech engine is still loading\u2026"; return }
        options.clear(); heard = ""; message = null; level = 0f
        listenState = ListenState.Listening
        buzz(40)
        whisper.start(
            sourceIndex = micIndex,
            onLevel = { level = it },
            onProcessing = { listenState = ListenState.Working },
            onResult = { process(it) },
            fail = { endWithMessage(it) }
        )
    }

    /** Tapping the button while listening ends the sentence now. */
    fun stopListening() {
        if (listenState == ListenState.Listening) whisper.finish()
    }

    private fun endWithMessage(msg: String) { listenState = ListenState.Idle; message = msg }

    fun clearResults() { options.clear(); heard = ""; message = null }

    private fun process(text: String) {
        heard = text
        listenState = ListenState.Working
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { resolve(ScriptureParser.parse(text)) }
            options.clear(); options.addAll(result)
            message = if (result.isEmpty()) "No scripture found for \u201C$text\u201D. Tap Listen to try again, or browse below." else null
            listenState = ListenState.Idle
            buzz(25)
        }
    }

    private fun resolve(p: Parsed): List<MatchOption> = when (p) {
        is Parsed.None -> emptyList()
        is Parsed.Quote -> bible.searchQuote(p.words, 4).map { v ->
            MatchOption(v.book, v.chapter, v.verse, v.verse, refTitle(v.book, v.chapter, v.verse, v.verse))
        }
        is Parsed.Reference -> {
            val list = ArrayList<MatchOption>()
            for (b in p.books) {
                if (list.size >= 4) break
                val ch = p.chapter
                if (ch == null) { list.add(MatchOption(b.id, null, null, null, "Open ${b.name}")); continue }
                if (ch < 1 || ch > b.chapters) continue
                val count = bible.verseCount(b.id, ch)
                val from = p.verseStart?.takeIf { it in 1..count }
                val to = if (from != null) (p.verseEnd ?: from).coerceIn(from, count) else null
                list.add(MatchOption(b.id, ch, from, to, refTitle(b.id, ch, from, to)))
            }
            // Nothing valid for the spoken chapter? Offer the books themselves.
            if (list.isEmpty()) p.books.take(4).forEach { list.add(MatchOption(it.id, null, null, null, "Open ${it.name}")) }
            list
        }
    }

    fun open(o: MatchOption) {
        clearResults()
        if (o.chapter == null) go(Screen.Chapters(o.book)) else go(Screen.Reader(o.book, o.chapter, o.from, o.to))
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

    override fun onCleared() { whisper.release() }
}
