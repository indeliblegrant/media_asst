package com.pulpit.scripture.voice

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.File

sealed interface ModelState {
    data object Idle : ModelState
    /** progress 0f..1f while the bundled model is copied out of the APK (first launch only). */
    data class Unpacking(val progress: Float) : ModelState
    data object Loading : ModelState
    data object Ready : ModelState
    data class Failed(val message: String) : ModelState
}

/**
 * Owns the bundled offline Vosk model. assets/vosk-model-small-en-us-0.15 is copied once to
 * internal storage (with progress), then reused on every later launch.
 */
class VoskManager(private val context: Context) {
    companion object {
        const val ASSET_DIR = "vosk-model-small-en-us-0.15"
        private const val SAMPLE_RATE = 16000.0f
        private const val ESTIMATED_BYTES = 41_000_000L   // only used to draw the progress bar
    }

    private val _state = MutableStateFlow<ModelState>(ModelState.Idle)
    val state: StateFlow<ModelState> = _state

    private var model: Model? = null
    private var service: SpeechService? = null

    suspend fun prepare() {
        if (_state.value is ModelState.Ready || _state.value is ModelState.Unpacking || _state.value is ModelState.Loading) return
        try {
            val dest = File(context.filesDir, ASSET_DIR)
            val marker = File(dest, ".unpacked")
            if (!marker.exists()) {
                withContext(Dispatchers.IO) { unpack(dest) }
                marker.writeText("ok")
            }
            _state.value = ModelState.Loading
            model = withContext(Dispatchers.Default) {
                LibVosk.setLogLevel(LogLevel.WARNINGS)
                Model(dest.path)
            }
            _state.value = ModelState.Ready
        } catch (e: Throwable) {
            _state.value = ModelState.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    private fun listFiles(path: String, out: MutableList<String>) {
        val children = context.assets.list(path) ?: return
        if (children.isEmpty()) out.add(path) else children.forEach { listFiles("$path/$it", out) }
    }

    private fun unpack(dest: File) {
        dest.deleteRecursively()
        val files = ArrayList<String>()
        listFiles(ASSET_DIR, files)
        require(files.isNotEmpty()) { "Vosk model missing from assets/$ASSET_DIR" }
        val total = ESTIMATED_BYTES
        var done = 0L
        _state.value = ModelState.Unpacking(0f)
        val buf = ByteArray(256 * 1024)
        for (path in files) {
            val target = File(context.filesDir, path)
            target.parentFile?.mkdirs()
            val input = try { context.assets.open(path) } catch (e: java.io.FileNotFoundException) { continue }
            input.use { input ->
                target.outputStream().use { output ->
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        _state.value = ModelState.Unpacking((done.toFloat() / total).coerceIn(0f, 0.99f))
                    }
                }
            }
        }
    }

    /** Starts the mic. [onPartial] fires with partial text while speaking; [onFinal] once with the finished sentence. */
    fun startListening(onPartial: (String) -> Unit, onFinal: (String) -> Unit, fail: (String) -> Unit) {
        val m = model ?: return fail("Speech model not ready")
        stopListening()
        var delivered = false
        fun deliver(json: String) {
            val text = JSONObject(json).optString("text", "").trim()
            if (text.isNotEmpty() && !delivered) { delivered = true; onFinal(text) }
        }
        try {
            val rec = Recognizer(m, SAMPLE_RATE)
            val s = SpeechService(rec, SAMPLE_RATE)
            service = s
            s.startListening(object : RecognitionListener {
                override fun onPartialResult(hypothesis: String?) {
                    hypothesis?.let { onPartial(JSONObject(it).optString("partial", "")) }
                }
                override fun onResult(hypothesis: String?) { hypothesis?.let(::deliver) }
                override fun onFinalResult(hypothesis: String?) { hypothesis?.let(::deliver) }
                override fun onError(exception: Exception?) { fail(exception?.message ?: "Microphone error") }
                override fun onTimeout() { if (!delivered) fail("Didn't hear anything. Tap and try again.") }
            }, 20000)
        } catch (e: Exception) {
            fail(e.message ?: "Could not start the microphone")
        }
    }

    fun stopListening() {
        service?.let { it.stop(); it.shutdown() }
        service = null
    }

    fun release() { stopListening(); model?.close(); model = null }
}
