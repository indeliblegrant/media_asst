package com.pulpit.scripture

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import com.pulpit.scripture.ui.*

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)   // never sleep mid-sermon
        setContent {
            PulpitTheme(dark = vm.darkMode) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Root(vm) }
            }
        }
    }
}

@Composable
private fun Root(vm: MainViewModel) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.startListening()
    }
    val onMic = {
        when {
            vm.listenState == ListenState.Listening -> vm.stopListening()
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> vm.startListening()
            else -> askMic.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    BackHandler(enabled = vm.stack.size > 1) { vm.back() }

    // The "Listen" button on every other screen: go home, then start listening
    val listenAnywhere: () -> Unit = {
        if (vm.current !is Screen.Home) vm.home()
        onMic()
    }

    CompositionLocalProvider(LocalListen provides listenAnywhere) {
        when (val s = vm.current) {
            is Screen.Home -> HomeScreen(vm, onMic)
            is Screen.Books -> BooksScreen(vm)
            is Screen.Chapters -> ChaptersScreen(vm, s.book)
            is Screen.Verses -> VersesScreen(vm, s.book, s.chapter)
            is Screen.Reader -> ReaderScreen(vm, s)
            is Screen.Notes -> NotesScreen(vm)
            is Screen.History -> HistoryScreen(vm)
        }
    }
}
