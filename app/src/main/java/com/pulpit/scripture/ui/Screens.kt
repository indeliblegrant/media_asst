package com.pulpit.scripture.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pulpit.scripture.*
import com.pulpit.scripture.data.BibleBooks
import com.pulpit.scripture.voice.ModelState

@Composable
fun TopBar(title: String, vm: MainViewModel, showBack: Boolean, extra: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showBack) TextButton(onClick = { vm.back() }) { Text("\u2190 Back", fontSize = 18.sp) }
        Text(
            title, fontSize = 22.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp), maxLines = 1
        )
        extra()
        TextButton(onClick = { vm.toggleTheme() }) { Text(if (vm.darkMode) "\u2600 Light" else "\uD83C\uDF19 Dark", fontSize = 16.sp) }
    }
}

@Composable
fun SquareCell(label: String, onClick: () -> Unit, small: Boolean = false) {
    Box(
        Modifier.aspectRatio(1f).clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, fontSize = if (small) 15.sp else 24.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    }
}

// ---------------- Home ----------------
@Composable
fun HomeScreen(vm: MainViewModel, onMic: () -> Unit) {
    val model by vm.modelState.collectAsStateWithLifecycle()
    val ready = model is ModelState.Ready
    val listening = vm.listenState == ListenState.Listening

    Column(Modifier.fillMaxSize()) {
        TopBar("Pulpit Scripture", vm, showBack = false) {
            TextButton(onClick = { vm.go(Screen.Notes) }) { Text("\uD83D\uDD16 Notes", fontSize = 16.sp) }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {

            when (val m = model) {
                is ModelState.Unpacking -> Column {
                    Text("Setting up offline voice engine (first launch only)\u2026 ${(m.progress * 100).toInt()}%", fontSize = 16.sp)
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(progress = { m.progress }, modifier = Modifier.fillMaxWidth())
                }
                is ModelState.Loading -> Column {
                    Text("Loading voice engine\u2026", fontSize = 16.sp)
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                is ModelState.Failed -> Text("Voice engine problem: ${m.message}", color = MaterialTheme.colorScheme.error, fontSize = 16.sp)
                else -> {}
            }

            Button(
                onClick = onMic,
                enabled = ready && vm.listenState != ListenState.Working,
                modifier = Modifier.fillMaxWidth().heightIn(min = 130.dp),
                shape = RoundedCornerShape(24.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (listening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    contentColor = if (listening) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("\uD83C\uDF99", fontSize = 40.sp)
                    Text(
                        if (listening) "Listening\u2026 tap when you finish" else "Tap to listen for scripture",
                        fontSize = 24.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center
                    )
                }
            }

            if (vm.heard.isNotBlank()) {
                Text("\u201C${vm.heard}\u201D", fontSize = 18.sp, fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            vm.message?.let { Text(it, fontSize = 18.sp) }

            if (vm.options.isNotEmpty()) {
                if (vm.options.size > 1) Text("Tap the one you want", fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // Stacked full-text cards: the page scrolls once, no tiny inner scroll boxes.
                vm.options.toList().forEach { o ->
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .clickable { vm.open(o) }.padding(16.dp)
                    ) {
                        Text(o.title, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(6.dp))
                        Text(o.text ?: "Tap to pick a chapter", fontSize = 20.sp, lineHeight = 29.sp)
                    }
                }
            }

            OutlinedButton(
                onClick = { vm.go(Screen.Books) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp), shape = RoundedCornerShape(16.dp)
            ) { Text("\uD83D\uDCD6  Browse books, chapters & verses", fontSize = 18.sp) }
        }
    }
}

// ---------------- Books / chapters / verses ----------------
@Composable
fun BooksScreen(vm: MainViewModel) {
    Column(Modifier.fillMaxSize()) {
        TopBar("Books", vm, true)
        LazyVerticalGrid(
            columns = GridCells.Fixed(3), contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) { Text("Old Testament", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary) }
            items(BibleBooks.all.filter { it.isOldTestament }) { b -> SquareCell(b.name, { vm.go(Screen.Chapters(b.id)) }, small = true) }
            item(span = { GridItemSpan(maxLineSpan) }) { Text("New Testament", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp)) }
            items(BibleBooks.all.filter { !it.isOldTestament }) { b -> SquareCell(b.name, { vm.go(Screen.Chapters(b.id)) }, small = true) }
        }
    }
}

@Composable
fun ChaptersScreen(vm: MainViewModel, bookId: Int) {
    val book = BibleBooks.byId(bookId)
    Column(Modifier.fillMaxSize()) {
        TopBar(book.name, vm, true)
        Text("Choose a chapter", fontSize = 18.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        LazyVerticalGrid(
            columns = GridCells.Adaptive(76.dp), contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items((1..book.chapters).toList()) { c ->
                SquareCell(c.toString(), { vm.go(Screen.Verses(bookId, c)) })
            }
        }
    }
}

@Composable
fun VersesScreen(vm: MainViewModel, bookId: Int, chapter: Int) {
    val book = BibleBooks.byId(bookId)
    val count = remember(bookId, chapter) { vm.bible.verseCount(bookId, chapter) }
    Column(Modifier.fillMaxSize()) {
        TopBar("${book.name} $chapter", vm, true)
        LazyVerticalGrid(
            columns = GridCells.Adaptive(76.dp), contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Button(
                    onClick = { vm.go(Screen.Reader(bookId, chapter, null, null)) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = RoundedCornerShape(14.dp)
                ) { Text("Read whole chapter", fontSize = 18.sp) }
            }
            item(span = { GridItemSpan(maxLineSpan) }) { Text("Or choose a verse to start at", fontSize = 18.sp) }
            items((1..count).toList()) { v ->
                SquareCell(v.toString(), { vm.go(Screen.Reader(bookId, chapter, v, v)) })
            }
        }
    }
}

// ---------------- Bookmarks & notes ----------------
@Composable
fun NotesScreen(vm: MainViewModel) {
    val marksFlow = remember { vm.bookmarks() }
    val marks by marksFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    Column(Modifier.fillMaxSize()) {
        TopBar("Bookmarks & notes", vm, true)
        if (marks.isEmpty()) {
            Text("Nothing saved yet. In the reader, tap any verse to bookmark it and add a note.", fontSize = 18.sp, modifier = Modifier.padding(16.dp))
        }
        LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(marks, key = { it.id }) { m ->
                val b = BibleBooks.byId(m.book)
                val text = remember(m.id) { vm.bible.range(m.book, m.chapter, m.verse, m.verse).firstOrNull()?.text ?: "" }
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface)
                        .clickable { vm.go(Screen.Reader(m.book, m.chapter, m.verse, m.verse)) }.padding(16.dp)
                ) {
                    Text("${b.name} ${m.chapter}:${m.verse}", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Text(text, fontSize = 18.sp, lineHeight = 26.sp)
                    if (m.note.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text("\u270E ${m.note}", fontSize = 18.sp, fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
