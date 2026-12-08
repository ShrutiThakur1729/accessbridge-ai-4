package com.accessbridgeai

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.util.Base64
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

/** Bounded microphone recording, request correlation and private transient playback. */
class CloudSpeechController(
    private val context: Context,
    private val send: (JSONObject) -> Boolean,
    private val language: () -> String,
    private val responseLanguage: () -> String,
    private val state: (String) -> Unit,
    private val transcript: (String) -> Unit,
    private val nativeRecognition: () -> Unit,
    private val nativeSpeech: (String, String) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    @Volatile private var recording = false
    private var recordingJob: Job? = null
    private var timeout: Job? = null
    private var generation = 0
    private var requestId: String? = null
    private var pendingText: Pair<String, String>? = null
    private var player: MediaPlayer? = null
    private var audioFile: File? = null
    var available = false

    fun toggleRecording() {
        if (recording) { recording = false; return }
        cancel()
        if (!available) { nativeRecognition(); return }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            state("MICROPHONE_PERMISSION_REQUIRED"); return
        }
        val turn = generation
        recording = true
        state("RECORDING")
        recordingJob = scope.launch {
            try {
                val pcm = withContext(Dispatchers.IO) {
                    val minimum = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                    check(minimum > 0)
                    val recorder = AudioRecord(MediaRecorder.AudioSource.MIC, 16000, AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT, maxOf(minimum, 3200))
                    try {
                        check(recorder.state == AudioRecord.STATE_INITIALIZED)
                        recorder.startRecording()
                        val data = ByteArrayOutputStream()
                        val buffer = ByteArray(3200)
                        while (recording && isActive && data.size() < 640000) {
                            val count = recorder.read(buffer, 0, minOf(buffer.size, 640000 - data.size()))
                            check(count > 0)
                            data.write(buffer, 0, count)
                        }
                        data.toByteArray()
                    } finally { runCatching { recorder.stop() }; recorder.release() }
                }
                recording = false
                if (turn != generation) return@launch
                if (pcm.size < 3200 || pcm.all { it == 0.toByte() }) { state("NO_SPEECH"); return@launch }
                val id = UUID.randomUUID().toString()
                requestId = id
                state("THINKING")
                val sent = send(JSONObject().put("type", "SPEECH_TRANSCRIBE").put("request_id", id)
                    .put("spoken_language", language()).put("response_language", responseLanguage())
                    .put("audio_base64", Base64.encodeToString(PcmWave.encode(pcm), Base64.NO_WRAP)))
                if (!sent) fallback() else armTimeout()
            } catch (_: CancellationException) { }
            catch (_: Exception) { if (turn == generation) { recording = false; fallback() } }
        }
    }

    fun speak(text: String, lang: String) {
        if (recording || requestId != null) return // Do not interrupt an active user turn.
        stopPlayer()
        if (!available) { nativeSpeech(text, lang); return }
        pendingText = text to lang
        requestId = UUID.randomUUID().toString()
        state("SPEAKING")
        if (!send(JSONObject().put("type", "SPEECH_SYNTHESIZE").put("request_id", requestId)
                .put("text", text).put("text_language", lang).put("response_language", responseLanguage()))) fallback()
        else armTimeout()
    }

    fun receive(message: JSONObject): Boolean {
        if (!message.optString("type").startsWith("SPEECH_")) return false
        if (message.optString("request_id") != requestId) return true
        timeout?.cancel()
        when (message.optString("type")) {
            "SPEECH_RESULT" -> {
                requestId = null
                val original = message.optString("original_transcript")
                if (original.isBlank()) fallback() else transcript(original)
            }
            "SPEECH_AUDIO" -> {
                requestId = null
                try {
                    val encoded = message.getString("audio_base64")
                    require(encoded.length <= 8000000)
                    val file = File.createTempFile("speech-", ".wav", context.cacheDir)
                    audioFile = file
                    file.writeBytes(Base64.decode(encoded, Base64.DEFAULT))
                    player = MediaPlayer().apply {
                        setDataSource(file.absolutePath)
                        setOnPreparedListener { it.start() }
                        setOnCompletionListener { stopPlayer(); pendingText = null; state("IDLE") }
                        setOnErrorListener { _, _, _ -> fallback(); true }
                        prepareAsync()
                    }
                } catch (_: Exception) { fallback() }
            }
            else -> fallback()
        }
        return true
    }

    private fun armTimeout() {
        timeout?.cancel()
        timeout = scope.launch { delay(100000); fallback() }
    }
    private fun fallback() {
        timeout?.cancel(); requestId = null; stopPlayer()
        val text = pendingText; pendingText = null
        if (text != null) nativeSpeech(text.first, text.second)
        else { state("REPEAT_WITH_DEVICE_SPEECH"); nativeRecognition() }
    }
    private fun stopPlayer() {
        player?.release(); player = null; audioFile?.delete(); audioFile = null
    }
    fun cancel() {
        generation++; recording = false; recordingJob?.cancel(); timeout?.cancel()
        requestId = null; pendingText = null; stopPlayer(); state("IDLE")
    }
    fun release() { cancel(); scope.cancel() }
}
