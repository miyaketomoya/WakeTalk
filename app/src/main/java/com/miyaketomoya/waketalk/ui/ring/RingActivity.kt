package com.miyaketomoya.waketalk.ui.ring

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.miyaketomoya.waketalk.R
import com.miyaketomoya.waketalk.alarm.AlarmRingService
import com.miyaketomoya.waketalk.conversation.external.ExternalAppLauncher
import com.miyaketomoya.waketalk.data.Alarm
import com.miyaketomoya.waketalk.data.ConversationTrigger
import com.miyaketomoya.waketalk.data.ProviderMode
import com.miyaketomoya.waketalk.ui.conversation.ConversationActivity
import com.miyaketomoya.waketalk.ui.theme.WakeTalkTheme
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * 鳴動画面 S3 (要件 §6.3)。ロック画面の上に表示され (§7.2)、
 * 解除後は会話トリガー設定に従いカウントダウン→外部アプリ起動 (§4.2)。
 */
class RingActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // 戻る操作でアラームを迂回させない
        onBackPressedDispatcher.addCallback(this) { /* no-op */ }

        val autoDismiss = intent.getBooleanExtra(EXTRA_AUTO_DISMISS, false)
        setContent {
            WakeTalkTheme {
                Surface(Modifier.fillMaxSize()) {
                    RingFlow(
                        autoDismiss = autoDismiss,
                        onSnooze = { startService(AlarmRingService.snoozeIntent(this)) },
                        onStopSound = { startService(AlarmRingService.dismissSoundIntent(this)) },
                        onLaunchConversation = ::launchConversation,
                        onClose = { finishAndRemoveTask() },
                    )
                }
            }
        }
    }

    /**
     * 会話の起動。
     * モードB: 自アプリ内会話なのでロック解除不要でそのまま遷移 (F7)。
     * モードA: ロック解除 (要件 §7.5) → 外部アプリ起動 (FR-24)。
     */
    private fun launchConversation(alarm: Alarm) {
        if (alarm.providerMode == ProviderMode.IN_APP_API) {
            startActivity(ConversationActivity.intentForAlarm(this, alarm))
            finishAndRemoveTask()
            return
        }
        val doLaunch = {
            val ok = ExternalAppLauncher.launch(this, alarm.externalTarget)
            if (!ok) {
                Toast.makeText(this, getString(R.string.launch_failed), Toast.LENGTH_LONG).show()
            }
            finishAndRemoveTask()
        }
        val km = getSystemService(KeyguardManager::class.java)
        if (km.isKeyguardLocked) {
            km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() {
                    doLaunch()
                }

                override fun onDismissCancelled() {
                    finishAndRemoveTask()
                }

                override fun onDismissError() {
                    finishAndRemoveTask()
                }
            })
        } else {
            doLaunch()
        }
    }

    companion object {
        private const val EXTRA_ALARM_ID = "alarm_id"
        private const val EXTRA_AUTO_DISMISS = "auto_dismiss"

        fun intent(context: Context, alarmId: Long, autoDismiss: Boolean): Intent =
            Intent(context, RingActivity::class.java)
                .putExtra(EXTRA_ALARM_ID, alarmId)
                .putExtra(EXTRA_AUTO_DISMISS, autoDismiss)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

private enum class RingPhase { RINGING, COUNTDOWN, LAUNCHING }

@Composable
private fun RingFlow(
    autoDismiss: Boolean,
    onSnooze: () -> Unit,
    onStopSound: () -> Unit,
    onLaunchConversation: (Alarm) -> Unit,
    onClose: () -> Unit,
) {
    val session by AlarmRingService.session.collectAsState()
    var alarm by remember { mutableStateOf<Alarm?>(null) }
    var phase by remember { mutableStateOf(RingPhase.RINGING) }

    fun dismiss(a: Alarm) {
        onStopSound()
        when (a.conversationTrigger) {
            ConversationTrigger.OFF -> onClose()
            ConversationTrigger.IMMEDIATE -> phase = RingPhase.LAUNCHING
            ConversationTrigger.COUNTDOWN -> phase = RingPhase.COUNTDOWN
        }
    }

    LaunchedEffect(Unit) {
        val s = AlarmRingService.session.value
        if (s == null) {
            onClose()
        } else {
            alarm = s.alarm
            if (autoDismiss) dismiss(s.alarm)
        }
    }
    // 鳴動中に他所(通知のスヌーズ/タイムアウト)で停止されたら閉じる
    LaunchedEffect(session) {
        if (session == null && phase == RingPhase.RINGING && alarm != null) onClose()
    }

    val a = alarm ?: return
    when (phase) {
        RingPhase.RINGING -> RingingContent(
            alarm = a,
            snoozeRemaining = session?.snoozeRemaining ?: 0,
            onSnooze = onSnooze,
            onDismissed = { dismiss(a) },
        )

        RingPhase.COUNTDOWN -> CountdownContent(
            totalSec = a.countdownSec,
            skipEnabled = a.skipEnabled,
            onFinished = { phase = RingPhase.LAUNCHING },
            onSkip = onClose,
        )

        RingPhase.LAUNCHING -> {
            LaunchedEffect(Unit) { onLaunchConversation(a) }
            LaunchingContent()
        }
    }
}

@Composable
private fun RingingContent(
    alarm: Alarm,
    snoozeRemaining: Int,
    onSnooze: () -> Unit,
    onDismissed: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            String.format(Locale.US, "%d:%02d", alarm.hour, alarm.minute),
            fontSize = 88.sp,
            fontWeight = FontWeight.Bold,
        )
        if (alarm.label.isNotBlank()) {
            Text(alarm.label, style = MaterialTheme.typography.titleLarge)
        }
        Spacer(Modifier.height(48.dp))
        if (snoozeRemaining > 0) {
            TextButton(onClick = onSnooze) {
                Text(
                    "スヌーズ (残り${snoozeRemaining}回)",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
        Spacer(Modifier.height(24.dp))
        SlideToDismiss(text = "スライドして止める", onComplete = onDismissed)
    }
}

@Composable
private fun SlideToDismiss(text: String, onComplete: () -> Unit) {
    val density = LocalDensity.current
    val thumbSize = 64.dp
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(72.dp)
            .clip(RoundedCornerShape(36.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        val maxOffset = with(density) { (maxWidth - thumbSize - 8.dp).toPx() }
        var offset by remember { mutableFloatStateOf(0f) }
        Text(text, Modifier.align(Alignment.Center), style = MaterialTheme.typography.bodyLarge)
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .padding(4.dp)
                .offset { IntOffset(offset.roundToInt(), 0) }
                .size(thumbSize)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary)
                .draggable(
                    orientation = Orientation.Horizontal,
                    state = rememberDraggableState { delta ->
                        offset = (offset + delta).coerceIn(0f, maxOffset)
                    },
                    onDragStopped = {
                        if (offset >= maxOffset * 0.9f) onComplete() else offset = 0f
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
            )
        }
    }
}

@Composable
private fun CountdownContent(
    totalSec: Int,
    skipEnabled: Boolean,
    onFinished: () -> Unit,
    onSkip: () -> Unit,
) {
    var remainingMs by remember { mutableLongStateOf(totalSec * 1000L) }
    LaunchedEffect(Unit) {
        val end = System.currentTimeMillis() + totalSec * 1000L
        while (true) {
            val r = end - System.currentTimeMillis()
            if (r <= 0) break
            remainingMs = r
            delay(100)
        }
        onFinished()
    }

    Column(
        Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("まもなく英会話が始まります", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(32.dp))
        Box(contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                progress = { remainingMs / (totalSec * 1000f) },
                modifier = Modifier.size(200.dp),
                strokeWidth = 10.dp,
            )
            Text(
                "${ceil(remainingMs / 1000.0).toInt()}",
                fontSize = 64.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.height(48.dp))
        if (skipEnabled) {
            SkipHoldButton(onSkip = onSkip)
        }
    }
}

/** 「今日はスキップ」長押し3秒 (FR-23)。skipEnabled のアラームのみ表示。 */
@Composable
private fun SkipHoldButton(onSkip: () -> Unit) {
    var holding by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(holding) {
        if (!holding) {
            progress = 0f
        } else {
            val start = System.currentTimeMillis()
            while (holding) {
                val p = (System.currentTimeMillis() - start) / 3000f
                progress = p.coerceAtMost(1f)
                if (p >= 1f) {
                    onSkip()
                    break
                }
                delay(50)
            }
        }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .pointerInput(Unit) {
                    detectTapGestures(onPress = {
                        holding = true
                        tryAwaitRelease()
                        holding = false
                    })
                }
                .padding(horizontal = 24.dp, vertical = 12.dp)
        ) {
            Text("今日はスキップ (3秒長押し)", style = MaterialTheme.typography.bodyMedium)
        }
        if (progress > 0f) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(0.5f))
        }
    }
}

@Composable
private fun LaunchingContent() {
    Column(
        Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator()
        Spacer(Modifier.height(16.dp))
        Text("英会話を起動中…", style = MaterialTheme.typography.titleMedium)
    }
}
