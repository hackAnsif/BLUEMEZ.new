package com.example.bluemez.audio

import android.content.Context
import android.media.AudioAttributes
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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

data class VoiceRecordingState(
    val isRecording: Boolean = false,
    val elapsedMs: Long = 0L,
    val amplitude: Float = 0f,
    val amplitudesHistory: List<Float> = emptyList(),
    val activeFilePath: String? = null
)

data class CompletedVoiceRecording(
    val file: File,
    val durationMs: Long,
    val mimeType: String = "audio/mp4"
)

data class VoicePlaybackState(
    val activeMessageId: String? = null,
    val isPlaying: Boolean = false,
    val positionMs: Int = 0,
    val durationMs: Int = 0
)

/**
 * Local voice note recorder & shared single-instance player optimized for Bluetooth transfers.
 *
 * Records compact AAC-LC (.m4a, 16 kHz, mono, 32 kbps) so a 15-second voice note is ~60 KB —
 * fitting inside a single encrypted BlueMez mesh chunk for near-instant delivery.
 */
class VoiceMessageManager(
    private val context: Context,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) {
    private val voiceDir = File(context.filesDir, "voice").apply { mkdirs() }

    private var recorder: MediaRecorder? = null
    private var recordingFile: File? = null
    private var recordingStartedAt: Long = 0L
    private var meterJob: Job? = null

    private val _recordingState = MutableStateFlow(VoiceRecordingState())
    val recordingState: StateFlow<VoiceRecordingState> = _recordingState.asStateFlow()

    private var player: MediaPlayer? = null
    private var progressJob: Job? = null

    private val _playbackState = MutableStateFlow(VoicePlaybackState())
    val playbackState: StateFlow<VoicePlaybackState> = _playbackState.asStateFlow()

    fun startRecording(): Boolean {
        if (_recordingState.value.isRecording) return true
        // Pause any active playback before recording to avoid feedback
        stopPlayback()

        val outFile = File(voiceDir, "voice_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.m4a")
        return try {
            val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            rec.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioSamplingRate(16_000)
                setAudioChannels(1)
                setAudioEncodingBitRate(32_000)
                setMaxDuration(180_000) // 3 min safety cap for Bluetooth
                setOutputFile(outFile.absolutePath)
                prepare()
                start()
            }
            recorder = rec
            recordingFile = outFile
            recordingStartedAt = System.currentTimeMillis()
            _recordingState.value = VoiceRecordingState(
                isRecording = true,
                elapsedMs = 0L,
                amplitude = 0.08f,
                amplitudesHistory = emptyList(),
                activeFilePath = outFile.absolutePath
            )
            startMeterLoop()
            true
        } catch (_: Exception) {
            runCatching { outFile.delete() }
            releaseRecorderOnly()
            _recordingState.value = VoiceRecordingState()
            false
        }
    }

    private fun startMeterLoop() {
        meterJob?.cancel()
        meterJob = scope.launch {
            val history = ArrayDeque<Float>(28)
            while (isActive && _recordingState.value.isRecording) {
                val rawAmp = runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0)
                val normalized = (rawAmp / 22_000f).coerceIn(0.06f, 1.0f)
                if (history.size >= 28) history.removeFirst()
                history.addLast(normalized)
                _recordingState.value = _recordingState.value.copy(
                    elapsedMs = (System.currentTimeMillis() - recordingStartedAt).coerceAtLeast(0L),
                    amplitude = normalized,
                    amplitudesHistory = history.toList()
                )
                delay(70L)
            }
        }
    }

    fun stopRecording(): CompletedVoiceRecording? {
        if (!_recordingState.value.isRecording) return null
        val elapsed = (System.currentTimeMillis() - recordingStartedAt).coerceAtLeast(0L)
        val file = recordingFile
        meterJob?.cancel()
        meterJob = null

        val stopOk = runCatching {
            recorder?.stop()
            true
        }.getOrDefault(false)

        releaseRecorderOnly()
        _recordingState.value = VoiceRecordingState()

        if (!stopOk || file == null || !file.exists() || file.length() < 256L || elapsed < 450L) {
            runCatching { file?.delete() }
            return null
        }
        return CompletedVoiceRecording(file = file, durationMs = elapsed)
    }

    fun cancelRecording() {
        meterJob?.cancel()
        meterJob = null
        val file = recordingFile
        runCatching { recorder?.stop() }
        releaseRecorderOnly()
        runCatching { file?.delete() }
        _recordingState.value = VoiceRecordingState()
    }

    private fun releaseRecorderOnly() {
        runCatching { recorder?.reset() }
        runCatching { recorder?.release() }
        recorder = null
        recordingFile = null
    }

    fun togglePlayback(messageId: String, filePath: String) {
        val current = _playbackState.value
        if (current.activeMessageId == messageId && player != null) {
            if (current.isPlaying) {
                runCatching { player?.pause() }
                progressJob?.cancel()
                _playbackState.value = current.copy(isPlaying = false)
            } else {
                runCatching { player?.start() }
                _playbackState.value = current.copy(isPlaying = true)
                startProgressLoop()
            }
            return
        }

        stopPlayback()
        val f = File(filePath)
        if (!f.exists() || f.length() == 0L) return

        try {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(f.absolutePath)
                setOnCompletionListener {
                    progressJob?.cancel()
                    _playbackState.value = _playbackState.value.copy(
                        isPlaying = false,
                        positionMs = 0
                    )
                    runCatching { it.seekTo(0) }
                }
                setOnErrorListener { _, _, _ ->
                    stopPlayback()
                    true
                }
                prepare()
                start()
            }
            player = mp
            _playbackState.value = VoicePlaybackState(
                activeMessageId = messageId,
                isPlaying = true,
                positionMs = 0,
                durationMs = mp.duration.coerceAtLeast(1)
            )
            startProgressLoop()
        } catch (_: Exception) {
            stopPlayback()
        }
    }

    fun seekTo(messageId: String, progressFraction: Float) {
        val mp = player ?: return
        val current = _playbackState.value
        if (current.activeMessageId != messageId || current.durationMs <= 0) return
        val targetMs = (progressFraction.coerceIn(0f, 1f) * current.durationMs).toInt()
        runCatching {
            mp.seekTo(targetMs)
            _playbackState.value = current.copy(positionMs = targetMs)
        }
    }

    fun stopPlayback() {
        progressJob?.cancel()
        progressJob = null
        runCatching {
            player?.stop()
        }
        runCatching {
            player?.release()
        }
        player = null
        _playbackState.value = VoicePlaybackState()
    }

    private fun startProgressLoop() {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (isActive && _playbackState.value.isPlaying) {
                val mp = player ?: break
                val pos = runCatching { mp.currentPosition }.getOrDefault(0)
                val dur = runCatching { mp.duration.coerceAtLeast(1) }.getOrDefault(_playbackState.value.durationMs)
                _playbackState.value = _playbackState.value.copy(
                    positionMs = pos.coerceIn(0, dur),
                    durationMs = dur
                )
                delay(65L)
            }
        }
    }

    fun getVoiceStorageUsedBytes(): Long =
        voiceDir.listFiles()?.sumOf { it.length() } ?: 0L

    fun clearAllVoiceFiles() {
        cancelRecording()
        stopPlayback()
        voiceDir.listFiles()?.forEach { it.delete() }
    }

    fun formatDuration(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val mins = totalSec / 60L
        val secs = totalSec % 60L
        return "%d:%02d".format(mins, secs)
    }
}
