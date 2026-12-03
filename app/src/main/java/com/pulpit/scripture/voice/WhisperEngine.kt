package com.pulpit.scripture.voice

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.os.Process
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

sealed interface ModelState {
    data object Idle : ModelState
    data object Loading : ModelState
    data object Ready : ModelState
    data class Failed(val message: String) : ModelState
}

/**
 * Offline speech: records your voice from the microphone (16 kHz mono), boosts the volume,
 * stops by itself after a pause, and transcribes the clip with the bundled Whisper base.en model
 * (run through sherpa-onnx). No internet is used at any point.
 */
class WhisperEngine(private val context: Context) {
    companion object {
        const val MODEL_DIR = "whisper-base.en"          // inside src/main/assets/
        private const val RATE = 16000
        private const val CHUNK = 800                     // 50 ms of audio
        private const val CHUNK_MS = 50
        private const val SILENCE_END_MS = 1600           // quiet time after you stop talking
        private const val MAX_MS = 25000
        private const val NO_SPEECH_MS = 12000

        /** Microphone types the user can try if the phone struggles to hear at normal volume. */
        val MIC_SOURCES: List<Pair<String, Int>> = listOf(
            "Mic" to MediaRecorder.AudioSource.MIC,
            "Voice" to MediaRecorder.AudioSource.VOICE_RECOGNITION,
            "Camcorder" to MediaRecorder.AudioSource.CAMCORDER,
            "Raw" to MediaRecorder.AudioSource.UNPROCESSED
        )
    }

    private class Session { @Volatile var finish = false; @Volatile var cancelled = false }

    private val _state = MutableStateFlow<ModelState>(ModelState.Idle)
    val state: StateFlow<ModelState> = _state
    private var recognizer: OfflineRecognizer? = null
    private var session: Session? = null
    private val main = Handler(Looper.getMainLooper())

    /** Loads the model straight from the APK's assets (a few seconds, no copying, no setup). */
    suspend fun prepare() {
        if (_state.value is ModelState.Loading || _state.value is ModelState.Ready) return
        _state.value = ModelState.Loading
        try {
            recognizer = withContext(Dispatchers.Default) {
                val cfg = OfflineRecognizerConfig(
                    featConfig = FeatureConfig(sampleRate = RATE, featureDim = 80),
                    modelConfig = OfflineModelConfig(
                        whisper = OfflineWhisperModelConfig(
                            encoder = "$MODEL_DIR/base.en-encoder.int8.onnx",
                            decoder = "$MODEL_DIR/base.en-decoder.int8.onnx",
                            language = "en",
                            task = "transcribe"
                        ),
                        tokens = "$MODEL_DIR/base.en-tokens.txt",
                        numThreads = 4,
                        debug = false,
                        provider = "cpu",
                        modelType = "whisper"
                    ),
                    decodingMethod = "greedy_search"
                )
                OfflineRecognizer(assetManager = context.assets, config = cfg)
            }
            _state.value = ModelState.Ready
        } catch (e: Throwable) {
            _state.value = ModelState.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    fun start(
        sourceIndex: Int,
        onLevel: (Float) -> Unit,
        onProcessing: () -> Unit,
        onResult: (String) -> Unit,
        fail: (String) -> Unit
    ) {
        val rec = recognizer ?: return fail("The speech engine isn't ready yet")
        cancel()
        val s = Session()
        session = s
        val source = MIC_SOURCES[sourceIndex.coerceIn(0, MIC_SOURCES.size - 1)].second
        Thread { record(rec, s, source, onLevel, onProcessing, onResult, fail) }.start()
    }

    /** Tapped "finish": stop recording now and transcribe what was heard. */
    fun finish() { session?.finish = true }

    fun cancel() { session?.cancelled = true; session = null }

    fun release() { cancel(); recognizer?.release(); recognizer = null }

    private fun openRecord(preferred: Int): AudioRecord? {
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val size = max(min, RATE * 2)
        for (src in listOf(preferred, MediaRecorder.AudioSource.MIC).distinct()) {
            try {
                val r = AudioRecord(src, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size)
                if (r.state == AudioRecord.STATE_INITIALIZED) return r else r.release()
            } catch (e: Exception) { /* try the next source */ }
        }
        return null
    }

    private fun rms(a: ShortArray): Float {
        var sum = 0.0
        for (v in a) { val f = v / 32768.0; sum += f * f }
        return sqrt(sum / max(1, a.size)).toFloat()
    }

    private fun record(
        rec: OfflineRecognizer, s: Session, sourceId: Int,
        onLevel: (Float) -> Unit, onProcessing: () -> Unit, onResult: (String) -> Unit, fail: (String) -> Unit
    ) {
        try { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) } catch (e: Exception) {}
        val audio = openRecord(sourceId)
        if (audio == null) { main.post { if (!s.cancelled) fail("Could not open the microphone") }; return }

        val chunk = ShortArray(CHUNK)
        val all = ArrayList<ShortArray>()
        var noise = -1f
        var consecutive = 0
        var started = false
        var startIdx = 0
        var lastVoiceIdx = -1
        var idx = 0
        try {
            audio.startRecording()
            while (!s.cancelled) {
                val n = audio.read(chunk, 0, CHUNK)
                if (n < 0) break
                if (n == 0) continue
                val part = chunk.copyOf(n)
                all.add(part)
                val level = rms(part)
                main.post { onLevel(min(1f, level * 10f)) }
                if (noise < 0f) noise = min(level, 0.01f)
                val threshold = (noise * 3f).coerceIn(0.004f, 0.03f)
                val voice = level > threshold
                if (voice) {
                    consecutive++
                    lastVoiceIdx = idx
                    if (consecutive >= 4 && !started) { started = true; startIdx = idx - 3 }
                } else {
                    consecutive = 0
                    noise = 0.95f * noise + 0.05f * level
                }
                idx++
                val elapsed = idx * CHUNK_MS
                if (s.finish) break
                if (started && (idx - lastVoiceIdx) * CHUNK_MS >= SILENCE_END_MS) break
                if (!started && elapsed >= NO_SPEECH_MS) break
                if (elapsed >= MAX_MS) break
            }
        } catch (e: Exception) {
            main.post { if (!s.cancelled) fail("Microphone error: ${e.message}") }
            return
        } finally {
            try { audio.stop() } catch (e: Exception) {}
            audio.release()
        }
        if (s.cancelled) return
        if (all.isEmpty() || (!started && !s.finish)) {
            main.post { fail("Didn't hear anything. Tap and try again.") }
            return
        }

        // Keep a little before and after the speech, drop the long silence at the end
        val first = if (started) max(0, startIdx - 8) else 0
        val last = if (started) min(all.size - 1, lastVoiceIdx + 6) else all.size - 1
        var total = 0
        for (i in first..last) total += all[i].size
        val samples = FloatArray(total)
        var p = 0
        for (i in first..last) for (v in all[i]) samples[p++] = v / 32768f
        if (samples.size < RATE / 2) { main.post { fail("That was too short. Tap and try again.") }; return }

        // Automatic volume boost so normal speaking volume (or a distant phone) is clear to the model
        var sq = 0.0
        for (v in samples) sq += v * v.toDouble()
        val level = sqrt(sq / samples.size).toFloat()
        if (level < 0.0015f) { main.post { fail("Too quiet. Move the phone closer, or try another mic type.") }; return }
        val gain = (0.12f / level).coerceIn(1f, 40f)
        for (i in samples.indices) samples[i] = (samples[i] * gain).coerceIn(-1f, 1f)

        main.post { if (!s.cancelled) onProcessing() }
        val text = try {
            synchronized(this) {
                val stream = rec.createStream()
                try {
                    stream.acceptWaveform(samples, RATE)
                    rec.decode(stream)
                    rec.getResult(stream).text
                } finally { stream.release() }
            }
        } catch (e: Throwable) {
            main.post { if (!s.cancelled) fail("Could not read the audio: ${e.message}") }
            return
        }
        val cleaned = text.replace(Regex("\\[[^\\]]*\\]|\\([^)]*\\)"), " ").replace(Regex("\\s+"), " ").trim()
        main.post {
            if (s.cancelled) return@post
            if (cleaned.length < 3) fail("Didn't catch that. Tap and try again.") else onResult(cleaned)
        }
    }
}
