package com.miyaketomoya.waketalk.ui.conversation

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.miyaketomoya.waketalk.appContainer
import com.miyaketomoya.waketalk.conversation.gemini.ChatMessage
import com.miyaketomoya.waketalk.conversation.gemini.GeminiLiveSession
import com.miyaketomoya.waketalk.conversation.gemini.Topics
import com.miyaketomoya.waketalk.conversation.gemini.buildSystemPrompt
import com.miyaketomoya.waketalk.data.Alarm
import com.miyaketomoya.waketalk.data.ConversationLog
import com.miyaketomoya.waketalk.data.StreakCalculator
import com.miyaketomoya.waketalk.ui.theme.WakeTalkTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Locale

/** 画面状態 (ファイル内限定) */
private sealed interface ConversationUi {
    data object Preparing : ConversationUi
    data object NeedMicPermission : ConversationUi
    data object NoApiKey : ConversationUi
    data class Running(val session: GeminiLiveSession, val targetDurationMin: Int) : ConversationUi
    data class Done(val durationSec: Int, val completed: Boolean, val streak: Int) : ConversationUi
    data class Error(val message: String) : ConversationUi
}

/**
 * S4: アプリ内英会話画面 (要件 §6.4)。
 * ロック画面の上で動作するため、ロック解除なしで会話できる (F7)。
 */
class ConversationActivity : ComponentActivity() {

    private val ui = mutableStateOf<ConversationUi>(ConversationUi.Preparing)
    private var session: GeminiLiveSession? = null

    private val micPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) prepare() else ui.value = ConversationUi.NeedMicPermission
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent {
            WakeTalkTheme {
                Surface(Modifier.fillMaxSize()) {
                    ConversationRoot(
                        ui = ui.value,
                        onEnd = { session?.endEarly() },
                        onRequestMic = {
                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        },
                        onClose = { finishAndRemoveTask() },
                    )
                }
            }
        }

        if (hasMicPermission()) prepare()
        else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun prepare() {
        lifecycleScope.launch {
            val container = appContainer
            val apiKey = container.apiKeyStore.load()
            if (apiKey.isNullOrBlank()) {
                ui.value = ConversationUi.NoApiKey
                return@launch
            }
            val model = container.settingsRepository.snapshotModelName()
            val level = container.settingsRepository.snapshotEnglishLevel()
            val topicName = intent.getStringExtra(EXTRA_TOPIC_NAME) ?: Topics.RANDOM
            val topicPrompt = Topics.resolvePrompt(
                topicName,
                intent.getStringExtra(EXTRA_TOPIC_PROMPT).orEmpty(),
            )
            val durationMin = intent.getIntExtra(EXTRA_DURATION_MIN, 3)

            val extraInstruction = container.settingsRepository.snapshotCustomInstruction()
            val proactive = container.settingsRepository.snapshotProactiveAudio()
            val s = GeminiLiveSession(
                scope = lifecycleScope,
                apiKey = apiKey,
                model = model,
                systemPrompt = buildSystemPrompt(
                    level.promptDescriptor, topicPrompt, durationMin, extraInstruction
                ),
                targetDurationMin = durationMin,
                proactiveAudio = proactive,
            )
            session = s
            ui.value = ConversationUi.Running(s, durationMin)
            s.start()

            // 終了・失敗を監視して履歴保存 (FR-38) → 結果表示
            launch {
                s.state.collect { state ->
                    when (state) {
                        is GeminiLiveSession.State.Finished -> {
                            val streak = saveLogAndGetStreak(topicName, state, s.transcript())
                            ui.value = ConversationUi.Done(
                                state.durationSec, state.completed, streak
                            )
                        }
                        is GeminiLiveSession.State.Failed ->
                            ui.value = ConversationUi.Error(state.message)
                        else -> Unit
                    }
                }
            }
        }
    }

    private suspend fun saveLogAndGetStreak(
        topicName: String,
        state: GeminiLiveSession.State.Finished,
        transcript: String,
    ): Int {
        val dao = appContainer.conversationLogDao
        runCatching {
            dao.insert(
                ConversationLog(
                    startedAt = System.currentTimeMillis() - state.durationSec * 1000L,
                    durationSec = state.durationSec,
                    topicName = topicName,
                    completed = state.completed,
                    transcript = transcript,
                )
            )
        }
        return runCatching {
            val days = dao.observeAll().first()
                .map { StreakCalculator.toLocalDate(it.startedAt) }
                .toSet()
            StreakCalculator.streak(days, LocalDate.now())
        }.getOrDefault(0)
    }

    override fun onDestroy() {
        session?.endEarly()
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_TOPIC_NAME = "topic_name"
        private const val EXTRA_TOPIC_PROMPT = "topic_prompt"
        private const val EXTRA_DURATION_MIN = "duration_min"

        fun intent(
            context: Context,
            topicName: String,
            topicPrompt: String,
            durationMin: Int,
        ): Intent = Intent(context, ConversationActivity::class.java)
            .putExtra(EXTRA_TOPIC_NAME, topicName)
            .putExtra(EXTRA_TOPIC_PROMPT, topicPrompt)
            .putExtra(EXTRA_DURATION_MIN, durationMin)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        fun intentForAlarm(context: Context, alarm: Alarm): Intent =
            intent(context, alarm.topicName, alarm.topicPrompt, alarm.targetDurationMin)
    }
}

@Composable
private fun ConversationRoot(
    ui: ConversationUi,
    onEnd: () -> Unit,
    onRequestMic: () -> Unit,
    onClose: () -> Unit,
) {
    when (ui) {
        ConversationUi.Preparing -> CenterMessage {
            CircularProgressIndicator()
            Spacer(Modifier.height(16.dp))
            Text("準備中…")
        }

        ConversationUi.NeedMicPermission -> CenterMessage {
            Text("マイクの権限が必要です", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            Text("英会話にはマイクを使います。権限を許可してください。", textAlign = TextAlign.Center)
            Spacer(Modifier.height(16.dp))
            Button(onClick = onRequestMic) { Text("許可する") }
            OutlinedButton(onClick = onClose) { Text("閉じる") }
        }

        ConversationUi.NoApiKey -> CenterMessage {
            Text("APIキーが未設定です", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            Text(
                "設定画面から Gemini APIキーを登録すると、アプリ内英会話が使えます。",
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(16.dp))
            Button(onClick = onClose) { Text("閉じる") }
        }

        is ConversationUi.Running -> RunningContent(ui, onEnd)

        is ConversationUi.Done -> CenterMessage {
            Text(
                if (ui.completed) "お疲れさまでした!" else "また明日!",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(16.dp))
            Text(
                "会話時間: ${formatDuration(ui.durationSec)}",
                style = MaterialTheme.typography.titleMedium,
            )
            if (ui.streak > 0) {
                Text(
                    "🔥 連続 ${ui.streak} 日",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Spacer(Modifier.height(24.dp))
            Button(onClick = onClose) { Text("閉じる") }
        }

        is ConversationUi.Error -> CenterMessage {
            Text("会話を開始できませんでした", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            Text(ui.message, textAlign = TextAlign.Center)
            Spacer(Modifier.height(16.dp))
            Button(onClick = onClose) { Text("閉じる") }
        }
    }
}

@Composable
private fun RunningContent(ui: ConversationUi.Running, onEnd: () -> Unit) {
    val state by ui.session.state.collectAsState()
    val messages by ui.session.messages.collectAsState()
    var elapsedSec by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            elapsedSec = ui.session.elapsedSec
            delay(1000)
        }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(messages.size, messages.lastOrNull()?.text?.length) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
    }

    Column(
        Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(24.dp))
        Text(
            String.format(
                Locale.US, "%s / %d:00",
                formatDuration(elapsedSec), ui.targetDurationMin
            ),
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(8.dp))
        StatusIndicator(state)
        Spacer(Modifier.height(12.dp))

        // チャット (FR-41)
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(messages.size) { index ->
                ChatBubble(messages[index])
            }
        }

        Spacer(Modifier.height(12.dp))
        // 反応がないときの保険 (FR-43)
        if (state == GeminiLiveSession.State.UserTurn ||
            state == GeminiLiveSession.State.Thinking
        ) {
            TextButton(onClick = { ui.session.nudge() }) {
                Text("返事が来ないときはタップ")
            }
        }
        OutlinedButton(onClick = onEnd, modifier = Modifier.fillMaxWidth()) {
            Text("会話を終了する")
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun StatusIndicator(state: GeminiLiveSession.State) {
    when (state) {
        GeminiLiveSession.State.Connecting -> Row(
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(Modifier.height(20.dp).width(20.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
            Text("接続中…", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }

        GeminiLiveSession.State.AiSpeaking -> Text(
            "🗣 AIが話しています",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
        )

        GeminiLiveSession.State.UserTurn -> Text(
            "🎤 あなたの番です",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )

        GeminiLiveSession.State.Thinking -> Text(
            "💭 考え中…",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.tertiary,
        )

        else -> Unit
    }
}

/** LINE風の吹き出し。自分=右/プライマリ、AI=左/サーフェス */
@Composable
private fun ChatBubble(message: ChatMessage) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (message.fromUser) Arrangement.End else Arrangement.Start,
    ) {
        Surface(
            color = if (message.fromUser) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceVariant,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth(0.85f).wrapContentWidth(
                if (message.fromUser) Alignment.End else Alignment.Start
            ),
        ) {
            Text(
                message.text.trim(),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun CenterMessage(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        content()
    }
}

private fun formatDuration(sec: Int): String =
    String.format(Locale.US, "%d:%02d", sec / 60, sec % 60)
