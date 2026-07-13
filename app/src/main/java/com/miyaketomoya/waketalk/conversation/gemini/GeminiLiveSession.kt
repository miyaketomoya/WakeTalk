package com.miyaketomoya.waketalk.conversation.gemini

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/** チャット表示・履歴用の1発話 (FR-41) */
data class ChatMessage(val fromUser: Boolean, val text: String)

/**
 * 1回の英会話セッションの状態機械 (要件 §4.3, §7.6)。
 * - AIから先に話しかける (FR-32)
 * - 半二重: AI再生中はマイク送信を止め、エコーによる自己割り込みを防ぐ
 * - マイク音量から発話終了を推定し「考え中」を表示する (FR-42)
 * - 目標時間経過でAIに締めさせ、60秒以内に終わらなければ強制終了 (FR-36)
 */
class GeminiLiveSession(
    private val scope: CoroutineScope,
    apiKey: String,
    model: String,
    systemPrompt: String,
    private val targetDurationMin: Int,
    proactiveAudio: Boolean = true,
) : GeminiLiveClient.Callbacks {

    sealed interface State {
        data object Connecting : State
        data object AiSpeaking : State
        data object UserTurn : State

        /** ユーザーが話し終わった(と推定される)後、AIの応答待ち (FR-42) */
        data object Thinking : State
        data class Finished(val durationSec: Int, val completed: Boolean) : State
        data class Failed(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Connecting)
    val state: StateFlow<State> = _state

    /** 会話全体 (進行中の発話も末尾に含む)。FR-41 */
    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages

    private val client = GeminiLiveClient(apiKey, model, systemPrompt, proactiveAudio, this)
    private val audio = AudioIo()
    private var startedAtMs = 0L
    private var timerJob: Job? = null
    private var thinkingJob: Job? = null
    @Volatile
    private var wrapUpRequested = false
    private val ended = AtomicBoolean(false)

    // チャット蓄積: 確定分 + 進行中バッファ
    private val committed = mutableListOf<ChatMessage>()
    private val userBuffer = StringBuilder()
    private val aiBuffer = StringBuilder()

    // 発話終了推定 (FR-42)
    @Volatile
    private var lastVoiceAtMs = 0L
    @Volatile
    private var spokeThisTurn = false

    fun start() {
        startedAtMs = System.currentTimeMillis()
        client.connect()
    }

    /** ユーザー操作による途中終了 (早期終了として記録される) */
    fun endEarly() = finish(completed = false)

    /** 反応がないときにAIの返答を強制する (FR-43) */
    fun nudge() {
        if (ended.get()) return
        client.sendUserText("(Please respond now to what I just said.)")
        _state.value = State.Thinking
    }

    val elapsedSec: Int
        get() = ((System.currentTimeMillis() - startedAtMs) / 1000L).toInt()

    /** 履歴保存用の会話全文 (FR-41) */
    fun transcript(): String {
        flushBuffers()
        return committed.joinToString("\n") {
            (if (it.fromUser) "You: " else "AI: ") + it.text.trim()
        }
    }

    // --- GeminiLiveClient.Callbacks ---

    override fun onSetupComplete() {
        scope.launch(Dispatchers.Main) {
            if (ended.get()) return@launch
            audio.startPlayback(scope)
            audio.startCapture(scope) { chunk -> onMicChunk(chunk) }
            // AIから話しかけさせる (FR-32)
            client.sendUserText(
                "(The morning alarm just rang and I woke up. " +
                    "Please greet me in English and start today's conversation.)"
            )
            _state.value = State.AiSpeaking

            // 目標時間で締めさせる (FR-36)
            timerJob = scope.launch {
                delay(targetDurationMin * 60_000L)
                wrapUpRequested = true
                client.sendUserText(
                    "(System: the practice time is over. Wrap up the conversation now " +
                        "with a short positive summary and say goodbye.)"
                )
                delay(60_000L)
                finish(completed = true)
            }

            // 「考え中」判定 (FR-42): 話し終わって1.2秒無音になったら表示
            thinkingJob = scope.launch {
                while (isActive) {
                    delay(250)
                    if (_state.value == State.UserTurn && spokeThisTurn &&
                        System.currentTimeMillis() - lastVoiceAtMs > 1_200
                    ) {
                        _state.value = State.Thinking
                    }
                }
            }
        }
    }

    private fun onMicChunk(chunk: ByteArray) {
        val s = _state.value
        // 半二重: 自分のターン(考え中含む)のときだけ送る
        if ((s == State.UserTurn || s == State.Thinking) && !wrapUpRequested) {
            if (isVoice(chunk)) {
                lastVoiceAtMs = System.currentTimeMillis()
                spokeThisTurn = true
                if (s == State.Thinking) _state.value = State.UserTurn
            }
            client.sendAudio(chunk)
        }
    }

    /** PCM16 の平均振幅で声かどうかを推定 */
    private fun isVoice(pcm: ByteArray): Boolean {
        var sum = 0L
        var i = 0
        while (i + 1 < pcm.size) {
            val sample = (pcm[i].toInt() and 0xFF) or (pcm[i + 1].toInt() shl 8)
            sum += abs(sample.toShort().toInt())
            i += 2
        }
        val avg = sum / (pcm.size / 2).coerceAtLeast(1)
        return avg > VOICE_THRESHOLD
    }

    override fun onAudio(pcm: ByteArray) {
        if (ended.get()) return
        audio.enqueuePlayback(pcm)
        if (_state.value != State.AiSpeaking) _state.value = State.AiSpeaking
    }

    override fun onTranscription(text: String) {
        // AIの応答が始まった時点で、直前のユーザー発話を確定する
        if (aiBuffer.isEmpty() && userBuffer.isNotEmpty()) flushUserBuffer()
        aiBuffer.append(text)
        publish()
    }

    override fun onInputTranscription(text: String) {
        // AI発話中に混ざる自声エコー等は無視 (半二重のため通常発生しない)
        if (aiBuffer.isNotEmpty()) flushAiBuffer()
        userBuffer.append(text)
        publish()
    }

    override fun onTurnComplete() {
        if (ended.get()) return
        scope.launch {
            // 再生し切ってからユーザーのターンへ
            while (audio.isPlaying && !ended.get()) delay(100)
            if (ended.get()) return@launch
            flushBuffers()
            if (wrapUpRequested) {
                finish(completed = true)
            } else {
                spokeThisTurn = false
                _state.value = State.UserTurn
            }
        }
    }

    override fun onInterrupted() {
        audio.clearPlayback()
    }

    override fun onClosed() {
        if (!ended.get()) finish(completed = wrapUpRequested)
    }

    override fun onError(message: String) {
        if (ended.compareAndSet(false, true)) {
            cleanup()
            _state.value = State.Failed(message)
        }
    }

    // --- チャット蓄積 ---

    private fun flushUserBuffer() {
        if (userBuffer.isNotEmpty()) {
            committed += ChatMessage(fromUser = true, text = userBuffer.toString())
            userBuffer.clear()
        }
    }

    private fun flushAiBuffer() {
        if (aiBuffer.isNotEmpty()) {
            committed += ChatMessage(fromUser = false, text = aiBuffer.toString())
            aiBuffer.clear()
        }
    }

    private fun flushBuffers() {
        flushUserBuffer()
        flushAiBuffer()
        publish()
    }

    private fun publish() {
        _messages.value = buildList {
            addAll(committed)
            if (userBuffer.isNotEmpty()) add(ChatMessage(true, userBuffer.toString()))
            if (aiBuffer.isNotEmpty()) add(ChatMessage(false, aiBuffer.toString()))
        }
    }

    // --- 終了処理 ---

    private fun cleanup() {
        timerJob?.cancel()
        thinkingJob?.cancel()
        audio.stopAll()
        runCatching { client.close() }
    }

    private fun finish(completed: Boolean) {
        if (!ended.compareAndSet(false, true)) return
        cleanup()
        flushBuffers()
        _state.value = State.Finished(durationSec = elapsedSec, completed = completed)
    }

    private companion object {
        /** VOICE_COMMUNICATION ソースの平均振幅しきい値 (経験値。要実機調整) */
        const val VOICE_THRESHOLD = 500
    }
}
