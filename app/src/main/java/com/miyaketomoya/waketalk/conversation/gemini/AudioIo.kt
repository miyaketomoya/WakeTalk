package com.miyaketomoya.waketalk.conversation.gemini

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

/**
 * 会話用の音声入出力 (要件 §7.6)。
 * 入力: 16kHz mono PCM16 / 出力: 24kHz mono PCM16 (Gemini Live API の仕様)。
 * 出力は USAGE_ALARM で再生し、寝起きでメディア音量が0でも聞こえるようにする。
 */
class AudioIo {
    private var record: AudioRecord? = null
    private var captureJob: Job? = null
    private var track: AudioTrack? = null
    private var playJob: Job? = null
    private val playQueue = Channel<ByteArray>(Channel.UNLIMITED)
    private val pendingPlaybackBytes = AtomicLong(0)

    /** AI音声の再生が残っているか (半二重制御・ターン切替判定に使う) */
    val isPlaying: Boolean
        get() = pendingPlaybackBytes.get() > 0

    @SuppressLint("MissingPermission")
    fun startCapture(scope: CoroutineScope, onChunk: (ByteArray) -> Unit) {
        if (record != null) return
        val minBuf = AudioRecord.getMinBufferSize(
            IN_SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            IN_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuf, IN_CHUNK_BYTES * 2),
        )
        runCatching {
            if (AcousticEchoCanceler.isAvailable()) {
                AcousticEchoCanceler.create(rec.audioSessionId)?.enabled = true
            }
            if (NoiseSuppressor.isAvailable()) {
                NoiseSuppressor.create(rec.audioSessionId)?.enabled = true
            }
        }
        record = rec
        rec.startRecording()
        captureJob = scope.launch(Dispatchers.IO) {
            val buf = ByteArray(IN_CHUNK_BYTES) // 100ms
            while (isActive) {
                val n = rec.read(buf, 0, buf.size)
                if (n > 0) onChunk(buf.copyOf(n))
            }
        }
    }

    fun startPlayback(scope: CoroutineScope) {
        if (track != null) return
        val minBuf = AudioTrack.getMinBufferSize(
            OUT_SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val t = AudioTrack(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
            AudioFormat.Builder()
                .setSampleRate(OUT_SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .build(),
            maxOf(minBuf * 4, 48_000),
            AudioTrack.MODE_STREAM,
            AudioManager.AUDIO_SESSION_ID_GENERATE,
        )
        track = t
        t.play()
        playJob = scope.launch(Dispatchers.IO) {
            for (chunk in playQueue) {
                runCatching { track?.write(chunk, 0, chunk.size) }
                pendingPlaybackBytes.addAndGet(-chunk.size.toLong())
            }
        }
    }

    fun enqueuePlayback(pcm: ByteArray) {
        pendingPlaybackBytes.addAndGet(pcm.size.toLong())
        playQueue.trySend(pcm)
    }

    /** 割り込み時: 溜まっている再生を破棄 */
    fun clearPlayback() {
        while (playQueue.tryReceive().isSuccess) { /* drain */ }
        pendingPlaybackBytes.set(0)
        runCatching {
            track?.pause()
            track?.flush()
            track?.play()
        }
    }

    fun stopAll() {
        captureJob?.cancel()
        captureJob = null
        record?.run {
            runCatching { stop() }
            release()
        }
        record = null
        playJob?.cancel()
        playJob = null
        while (playQueue.tryReceive().isSuccess) { /* drain */ }
        pendingPlaybackBytes.set(0)
        track?.run {
            runCatching { stop() }
            release()
        }
        track = null
    }

    companion object {
        const val IN_SAMPLE_RATE = 16_000
        const val OUT_SAMPLE_RATE = 24_000

        /** 100ms @16kHz mono PCM16 */
        private const val IN_CHUNK_BYTES = 3_200
    }
}
