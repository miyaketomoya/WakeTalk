package com.miyaketomoya.waketalk.conversation.gemini

import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Gemini Live API (BidiGenerateContent) の WebSocket クライアント (要件 §7.6)。
 * 自前バックエンドを経由せず、端末から直接 Google に接続する (§3.2)。
 * プロトコルの知識はこのクラスに閉じ込める。
 */
class GeminiLiveClient(
    private val apiKey: String,
    private val model: String,
    private val systemPrompt: String,
    /**
     * セマンティックな会話終わり検知 (FR-45)。モデル自身が「返答すべきか」を判断する。
     * 要 v1alpha エンドポイント + ネイティブオーディオ系モデル。
     */
    private val proactiveAudio: Boolean,
    private val callbacks: Callbacks,
) {
    interface Callbacks {
        fun onSetupComplete()
        fun onAudio(pcm: ByteArray)
        /** AI発話の文字起こし (FR-37) */
        fun onTranscription(text: String)
        /** ユーザー発話の文字起こし (FR-41: チャット表示・履歴用) */
        fun onInputTranscription(text: String)
        fun onTurnComplete()
        fun onInterrupted()
        fun onClosed()
        fun onError(message: String)
    }

    private val httpClient = OkHttpClient.Builder()
        .pingInterval(20, TimeUnit.SECONDS)
        .build()
    private var webSocket: WebSocket? = null
    @Volatile
    private var closedByUs = false

    fun connect() {
        // Proactive Audio はプレビューAPI (v1alpha) でのみ提供される
        val apiVersion = if (proactiveAudio) "v1alpha" else "v1beta"
        val url = "wss://generativelanguage.googleapis.com/ws/" +
            "google.ai.generativelanguage.$apiVersion.GenerativeService.BidiGenerateContent" +
            "?key=$apiKey"
        webSocket = httpClient.newWebSocket(Request.Builder().url(url).build(), listener)
    }

    /** マイク音声チャンク (16kHz mono PCM16) を送る */
    fun sendAudio(pcm: ByteArray) {
        val msg = JSONObject().put(
            "realtimeInput",
            JSONObject().put(
                "audio",
                JSONObject()
                    .put("mimeType", "audio/pcm;rate=16000")
                    .put("data", Base64.encodeToString(pcm, Base64.NO_WRAP))
            )
        )
        webSocket?.send(msg.toString())
    }

    /** テキストのユーザーターンを送る (挨拶トリガー・時間切れ通告に使用) */
    fun sendUserText(text: String) {
        val msg = JSONObject().put(
            "clientContent",
            JSONObject()
                .put(
                    "turns",
                    JSONArray().put(
                        JSONObject()
                            .put("role", "user")
                            .put("parts", JSONArray().put(JSONObject().put("text", text)))
                    )
                )
                .put("turnComplete", true)
        )
        webSocket?.send(msg.toString())
    }

    fun close() {
        closedByUs = true
        webSocket?.close(1000, "bye")
        webSocket = null
        httpClient.dispatcher.executorService.shutdown()
    }

    private val listener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            val setupBody = JSONObject()
                .put("model", "models/$model")
                .put(
                    "generationConfig",
                    JSONObject().put("responseModalities", JSONArray().put("AUDIO"))
                )
                .put(
                    "systemInstruction",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", systemPrompt))
                    )
                )
                // AI発話の字幕用テキスト (FR-37)
                .put("outputAudioTranscription", JSONObject())
                // ユーザー発話の文字起こし (FR-41)
                .put("inputAudioTranscription", JSONObject())
                // 発話終了の検出を明示設定し、返答までの間を短くする (FR-42)
                .put(
                    "realtimeInputConfig",
                    JSONObject().put(
                        "automaticActivityDetection",
                        JSONObject()
                            .put("endOfSpeechSensitivity", "END_SENSITIVITY_HIGH")
                            .put("silenceDurationMs", 600)
                    )
                )
            if (proactiveAudio) {
                // セマンティックな応答判定 (FR-45)
                setupBody.put("proactivity", JSONObject().put("proactiveAudio", true))
            }
            webSocket.send(JSONObject().put("setup", setupBody).toString())
        }

        override fun onMessage(webSocket: WebSocket, text: String) = handle(text)

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) = handle(bytes.utf8())

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            if (!closedByUs && code != 1000 && reason.isNotBlank()) {
                callbacks.onError(reason)
            }
            webSocket.close(code, null)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            callbacks.onClosed()
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            if (closedByUs) return
            val message = when (response?.code) {
                400 -> "リクエストが不正です (モデル名を確認してください)"
                401, 403 -> "APIキーが無効です (FR-39)"
                404 -> "モデルが見つかりません (設定のモデル名を確認してください)"
                429 -> "利用上限に達しました。しばらくして再試行してください"
                else -> "接続エラー: ${t.message ?: "不明"}"
            }
            callbacks.onError(message)
        }
    }

    private fun handle(json: String) {
        runCatching {
            val obj = JSONObject(json)
            if (obj.has("setupComplete")) {
                callbacks.onSetupComplete()
                return
            }
            val serverContent = obj.optJSONObject("serverContent") ?: return
            if (serverContent.optBoolean("interrupted")) callbacks.onInterrupted()
            serverContent.optJSONObject("outputTranscription")
                ?.optString("text")
                ?.takeIf { it.isNotEmpty() }
                ?.let(callbacks::onTranscription)
            serverContent.optJSONObject("inputTranscription")
                ?.optString("text")
                ?.takeIf { it.isNotEmpty() }
                ?.let(callbacks::onInputTranscription)
            serverContent.optJSONObject("modelTurn")?.optJSONArray("parts")?.let { parts ->
                for (i in 0 until parts.length()) {
                    val data = parts.optJSONObject(i)
                        ?.optJSONObject("inlineData")
                        ?.optString("data")
                        ?.takeIf { it.isNotEmpty() }
                        ?: continue
                    callbacks.onAudio(Base64.decode(data, Base64.NO_WRAP))
                }
            }
            if (serverContent.optBoolean("turnComplete")) callbacks.onTurnComplete()
        }
    }
}
