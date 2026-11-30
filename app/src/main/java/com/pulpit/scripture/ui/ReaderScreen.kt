package com.pulpit.scripture.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pulpit.scripture.MainViewModel
import com.pulpit.scripture.Screen
import com.pulpit.scripture.data.BibleBooks
import com.pulpit.scripture.data.Bookmark

@Composable
fun ReaderScreen(vm: MainViewModel, r: Screen.Reader) {
    val book = BibleBooks.byId(r.book)
    val verses = remember(r.book, r.chapter) { vm.bible.chapter(r.book, r.chapter) }
    val marksFlow = remember(r.book, r.chapter) { vm.chapterBookmarks(r.book, r.chapter) }
    val marks by marksFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val markMap = remember(marks) { marks.associateBy { it.verse } }
    val listState = rememberLazyListState()
    var editing by remember { mutableStateOf<Int?>(null) }

    // Open the chapter positioned at the chosen verse; the user can keep scrolling through the chapter.
    LaunchedEffect(r.book, r.chapter, r.from) {
        listState.scrollToItem(((r.from ?: 1) - 1).coerceIn(0, (verses.size - 1).coerceAtLeast(0)))
    }

    val size = vm.fontSize
    val hi = MaterialTheme.colorScheme.secondaryContainer
    val primary = MaterialTheme.colorScheme.primary

    Column(Modifier.fillMaxSize()) {
        TopBar("${book.name} ${r.chapter}", vm, true) {
            TextButton(onClick = { vm.changeFont(-2) }) { Text("A\u2212", fontSize = 20.sp) }
            TextButton(onClick = { vm.changeFont(+2) }) { Text("A+", fontSize = 20.sp) }
        }
        LazyColumn(state = listState, modifier = Modifier.weight(1f), contentPadding = PaddingValues(16.dp)) {
            itemsIndexed(verses, key = { _, v -> v.verse }) { _, v ->
                val startV: Int? = r.from
                val endV: Int? = r.to ?: r.from
                val targeted = startV != null && endV != null && v.verse >= startV && v.verse <= endV
                val mark = markMap[v.verse]
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(12.dp))
                        .background(if (targeted) hi else MaterialTheme.colorScheme.background)
                        .clickable { editing = v.verse }.padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = primary, fontWeight = FontWeight.Bold, fontSize = (size * 0.7f).sp)) {
                                append(if (mark != null) "\uD83D\uDD16${v.verse} " else "${v.verse} ")
                            }
                            append(v.text)
                        },
                        fontSize = size.sp, lineHeight = (size * 1.45f).sp
                    )
                    if (mark != null && mark.note.isNotBlank()) {
                        Text("\u270E ${mark.note}", fontSize = (size * 0.75f).sp, fontStyle = FontStyle.Italic,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(vertical = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val prev = prevChapter(r.book, r.chapter)
                    val next = nextChapter(r.book, r.chapter)
                    OutlinedButton(
                        onClick = { prev?.let { vm.replace(Screen.Reader(it.first, it.second, null, null)) } },
                        enabled = prev != null, modifier = Modifier.weight(1f).heightIn(min = 56.dp)
                    ) { Text("\u2190 Previous chapter", fontSize = 16.sp) }
                    OutlinedButton(
                        onClick = { next?.let { vm.replace(Screen.Reader(it.first, it.second, null, null)) } },
                        enabled = next != null, modifier = Modifier.weight(1f).heightIn(min = 56.dp)
                    ) { Text("Next chapter \u2192", fontSize = 16.sp) }
                }
            }
        }
    }

    editing?.let { verse ->
        NoteDialog(
            title = "${book.name} ${r.chapter}:$verse",
            existing = markMap[verse],
            onSave = { note -> vm.saveBookmark(r.book, r.chapter, verse, note); editing = null },
            onRemove = { vm.removeBookmark(r.book, r.chapter, verse); editing = null },
            onDismiss = { editing = null }
        )
    }
}

private fun prevChapter(book: Int, chapter: Int): Pair<Int, Int>? = when {
    chapter > 1 -> book to chapter - 1
    book > 1 -> (book - 1) to BibleBooks.byId(book - 1).chapters
    else -> null
}

private fun nextChapter(book: Int, chapter: Int): Pair<Int, Int>? = when {
    chapter < BibleBooks.byId(book).chapters -> book to chapter + 1
    book < 66 -> (book + 1) to 1
    else -> null
}

@Composable
private fun NoteDialog(title: String, existing: Bookmark?, onSave: (String) -> Unit, onRemove: () -> Unit, onDismiss: () -> Unit) {
    var note by remember { mutableStateOf(existing?.note ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = note, onValueChange = { note = it }, label = { Text("Sermon note or thought (optional)") },
                modifier = Modifier.fillMaxWidth(), minLines = 3
            )
        },
        confirmButton = { Button(onClick = { onSave(note) }) { Text(if (existing == null) "\uD83D\uDD16 Bookmark" else "Save") } },
        dismissButton = {
            Row {
                if (existing != null) TextButton(onClick = onRemove) { Text("Remove") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
}
