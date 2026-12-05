package com.example.media

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

data class VoiceRecordingState(
    val isRecording: Boolean = false,
    val isPreviewReady: Boolean = false,
    val elapsedMs: Long = 0L,
    val filePath: String? = null,
    val amplitudes: List<Float> = emptyList(),
    val error: String? = null
)

data class VoicePlaybackState(
    val activePath: String? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L
)

class VoiceAudioManager(
    private val context: Context,
    private val voiceDir: File
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var recorder: MediaRecorder? = null
    private var player: MediaPlayer? = null
    private var recordJob: Job? = null
    private var playJob: Job? = null
    private var startTimeMs = 0L

    private val _recordingState = MutableStateFlow(VoiceRecordingState())
    val recordingState: StateFlow<VoiceRecordingState> = _recordingState.asStateFlow()

    private val _playbackState = MutableStateFlow(VoicePlaybackState())
    val playbackState: StateFlow<VoicePlaybackState> = _playbackState.asStateFlow()

    init {
        voiceDir.mkdirs()
    }

    fun startRecording(): Result<Unit> = runCatching {
        stopPlayback()
        val file = File(voiceDir, "voice_${UUID.randomUUID()}.m4a")
        val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        mr.apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioEncodingBitRate(64_000)
            setAudioSamplingRate(24_000)
            setOutputFile(file.absolutePath)
            prepare()
            start()
        }
        recorder = mr
        startTimeMs = System.currentTimeMillis()
        _recordingState.value = VoiceRecordingState(
            isRecording = true,
            isPreviewReady = false,
            elapsedMs = 0L,
            filePath = file.absolutePath,
            amplitudes = emptyList()
        )

        recordJob?.cancel()
        recordJob = scope.launch {
            while (_recordingState.value.isRecording) {
                val amp = runCatching { (recorder?.maxAmplitude ?: 0) / 32767f }.getOrDefault(0f)
                val elapsed = System.currentTimeMillis() - startTimeMs
                _recordingState.update {
                    it.copy(
                        elapsedMs = elapsed,
                        amplitudes = (it.amplitudes + amp.coerceIn(0.08f, 1f)).takeLast(36)
                    )
                }
                delay(90L)
            }
        }
    }.onFailure { err ->
        _recordingState.value = VoiceRecordingState(error = err.message ?: "Microphone unavailable")
    }

    fun stopRecording() {
        recordJob?.cancel()
        val path = _recordingState.value.filePath
        val elapsed = _recordingState.value.elapsedMs
        val amps = _recordingState.value.amplitudes
        runCatching {
            recorder?.stop()
            recorder?.release()
        }
        recorder = null
        if (path != null && File(path).exists() && elapsed >= 400L) {
            _recordingState.value = VoiceRecordingState(
                isRecording = false,
                isPreviewReady = true,
                elapsedMs = elapsed,
                filePath = path,
                amplitudes = amps
            )
        } else {
            path?.let { File(it).delete() }
            _recordingState.value = VoiceRecordingState()
        }
    }

    fun cancelRecording() {
        recordJob?.cancel()
        val path = _recordingState.value.filePath
        runCatching {
            recorder?.stop()
            recorder?.release()
        }
        recorder = null
        path?.let { File(it).delete() }
        _recordingState.value = VoiceRecordingState()
    }

    fun consumeRecordedFile(): Pair<String, Long>? {
        val st = _recordingState.value
        val path = st.filePath ?: return null
        val duration = st.elapsedMs
        _recordingState.value = VoiceRecordingState()
        return path to duration
    }

    fun togglePlayback(filePath: String) {
        val current = _playbackState.value
        if (current.activePath == filePath && current.isPlaying) {
            pausePlayback()
            return
        }
        if (current.activePath == filePath && !current.isPlaying && player != null) {
            player?.start()
            _playbackState.update { it.copy(isPlaying = true) }
            startPlayProgressLoop()
            return
        }
        startPlayback(filePath)
    }

    private fun startPlayback(filePath: String) {
        stopPlayback()
        runCatching {
            val mp = MediaPlayer().apply {
                setDataSource(filePath)
                prepare()
                start()
                setOnCompletionListener {
                    stopPlayback()
                }
            }
            player = mp
            _playbackState.value = VoicePlaybackState(
                activePath = filePath,
                isPlaying = true,
                positionMs = 0L,
                durationMs = mp.duration.toLong()
            )
            startPlayProgressLoop()
        }
    }

    private fun pausePlayback() {
        playJob?.cancel()
        runCatching { player?.pause() }
        _playbackState.update { it.copy(isPlaying = false) }
    }

    fun stopPlayback() {
        playJob?.cancel()
        runCatching {
            player?.stop()
            player?.release()
        }
        player = null
        _playbackState.value = VoicePlaybackState()
    }

    private fun startPlayProgressLoop() {
        playJob?.cancel()
        playJob = scope.launch {
            while (_playbackState.value.isPlaying) {
                val pos = runCatching { player?.currentPosition?.toLong() ?: 0L }.getOrDefault(0L)
                _playbackState.update { it.copy(positionMs = pos) }
                delay(120L)
            }
        }
    }
}
