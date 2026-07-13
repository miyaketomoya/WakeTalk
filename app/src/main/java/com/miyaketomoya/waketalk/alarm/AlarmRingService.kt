package com.miyaketomoya.waketalk.alarm

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import com.miyaketomoya.waketalk.R
import com.miyaketomoya.waketalk.WakeTalkApp
import com.miyaketomoya.waketalk.appContainer
import com.miyaketomoya.waketalk.data.Alarm
import com.miyaketomoya.waketalk.ui.ring.RingActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * 鳴動中のフォアグラウンドサービス (要件 §7.3)。
 * 音の再生・スヌーズ・5分タイムアウト (FR-10) を担当する。
 * 会話機能には一切依存しない (NFR-1)。
 */
class AlarmRingService : Service() {

    data class RingSession(val alarm: Alarm, val snoozeRemaining: Int)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var player: MediaPlayer? = null
    private var fadeJob: Job? = null
    private var timeoutJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val alarmId = intent.getLongExtra(AlarmReceiver.EXTRA_ALARM_ID, -1L)
                val snoozeRemaining = intent.getIntExtra(AlarmReceiver.EXTRA_SNOOZE_REMAINING, 0)
                val isSnooze = intent.getBooleanExtra(AlarmReceiver.EXTRA_IS_SNOOZE, false)
                if (alarmId >= 0) startRinging(alarmId, snoozeRemaining, isSnooze)
            }
            ACTION_SNOOZE -> snooze()
            ACTION_DISMISS_SOUND -> finishRinging()
        }
        return START_NOT_STICKY
    }

    private fun startRinging(alarmId: Long, snoozeRemaining: Int, isSnooze: Boolean) {
        scope.launch {
            val alarm = appContainer.alarmRepository.get(alarmId)
            if (alarm == null || !alarm.enabled && !isSnooze) {
                stopSelf()
                return@launch
            }
            session.value = RingSession(alarm, snoozeRemaining)

            acquireWakeLock()
            ServiceCompat.startForeground(
                this@AlarmRingService,
                NOTIFICATION_ID,
                buildRingNotification(alarm, snoozeRemaining),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
            startSound(alarm)

            // 初回発火時のみ、次回の繰り返しを登録 / 1回のみは無効化 (§7.1)
            if (!isSnooze) {
                runCatching {
                    if (alarm.daysOfWeek == 0) {
                        appContainer.alarmRepository.disableOneShot(alarm.id)
                    } else {
                        appContainer.scheduler.schedule(alarm)
                    }
                }
            }

            // 5分放置で自動停止し「聞き逃し」通知 (FR-10)
            timeoutJob = scope.launch {
                delay(TIMEOUT_MILLIS)
                showMissedNotification(alarm)
                finishRinging()
            }
        }
    }

    private fun snooze() {
        val s = session.value ?: return
        if (s.snoozeRemaining > 0) {
            runCatching {
                appContainer.scheduler.scheduleSnooze(s.alarm, s.snoozeRemaining - 1)
            }
        }
        finishRinging()
    }

    /** 音・通知・セッションを終了する。会話フローは RingActivity 側が継続する。 */
    private fun finishRinging() {
        timeoutJob?.cancel()
        stopSound()
        session.value = null
        releaseWakeLock()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    // --- 音の再生 (FR-3, FR-4) ---

    private fun startSound(alarm: Alarm) {
        stopSound()
        val uri: Uri = alarm.soundUri?.let(Uri::parse)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: return
        val mp = MediaPlayer()
        player = mp
        runCatching {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            mp.setDataSource(this, uri)
            mp.isLooping = true
            if (alarm.fadeInSec > 0) mp.setVolume(0f, 0f) else mp.setVolume(1f, 1f)
            mp.setOnPreparedListener {
                it.start()
                if (alarm.fadeInSec > 0) startFadeIn(alarm.fadeInSec)
            }
            mp.prepareAsync()
        }.onFailure {
            // 音源の異常でも鳴動画面とスヌーズは生かす (NFR-1 に準じ、静かな失敗にする)
            stopSound()
        }
    }

    private fun startFadeIn(fadeInSec: Int) {
        fadeJob?.cancel()
        fadeJob = scope.launch {
            val steps = fadeInSec * 10
            for (i in 1..steps) {
                delay(100)
                val v = i.toFloat() / steps
                runCatching { player?.setVolume(v, v) }
            }
        }
    }

    private fun stopSound() {
        fadeJob?.cancel()
        fadeJob = null
        player?.run {
            runCatching { stop() }
            release()
        }
        player = null
    }

    // --- 通知 (要件 §7.2) ---

    private fun buildRingNotification(alarm: Alarm, snoozeRemaining: Int) =
        NotificationCompat.Builder(this, WakeTalkApp.CHANNEL_ALARM).apply {
            setSmallIcon(R.drawable.ic_alarm)
            setContentTitle(alarm.label.ifBlank { getString(R.string.app_name) })
            setContentText(String.format(Locale.US, "%d:%02d", alarm.hour, alarm.minute))
            setCategory(NotificationCompat.CATEGORY_ALARM)
            priority = NotificationCompat.PRIORITY_MAX
            setOngoing(true)
            setAutoCancel(false)
            val fullScreen = ringActivityIntent(alarm.id, autoDismiss = false)
            setFullScreenIntent(fullScreen, true)
            setContentIntent(fullScreen)
            if (snoozeRemaining > 0) {
                addAction(
                    0, getString(R.string.action_snooze),
                    PendingIntent.getService(
                        this@AlarmRingService, 1,
                        Intent(this@AlarmRingService, AlarmRingService::class.java)
                            .setAction(ACTION_SNOOZE),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                )
            }
            // 「止める」も RingActivity 経由にし、会話トリガーを迂回させない (§4.2)
            addAction(0, getString(R.string.action_dismiss), ringActivityIntent(alarm.id, autoDismiss = true))
        }.build()

    private fun ringActivityIntent(alarmId: Long, autoDismiss: Boolean): PendingIntent =
        PendingIntent.getActivity(
            this,
            if (autoDismiss) 3 else 2,
            RingActivity.intent(this, alarmId, autoDismiss),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun showMissedNotification(alarm: Alarm) {
        val n = NotificationCompat.Builder(this, WakeTalkApp.CHANNEL_MISSED)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(getString(R.string.missed_title))
            .setContentText(
                getString(
                    R.string.missed_text,
                    String.format(Locale.US, "%d:%02d", alarm.hour, alarm.minute)
                )
            )
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(this).notify(MISSED_NOTIFICATION_ID, n) }
    }

    // --- WakeLock (鳴動中のみ。NFR-7) ---

    private fun acquireWakeLock() {
        if (wakeLock != null) return
        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "waketalk:ring").apply {
            acquire(TIMEOUT_MILLIS + 60_000L)
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.run { if (isHeld) release() }
        wakeLock = null
    }

    override fun onDestroy() {
        stopSound()
        releaseWakeLock()
        session.value = null
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.miyaketomoya.waketalk.action.RING_START"
        const val ACTION_SNOOZE = "com.miyaketomoya.waketalk.action.RING_SNOOZE"
        const val ACTION_DISMISS_SOUND = "com.miyaketomoya.waketalk.action.RING_DISMISS_SOUND"

        private const val NOTIFICATION_ID = 1
        private const val MISSED_NOTIFICATION_ID = 2
        private const val TIMEOUT_MILLIS = 5 * 60_000L

        /** 鳴動中セッション。RingActivity が購読する。null = 鳴動していない。 */
        val session = MutableStateFlow<RingSession?>(null)

        fun snoozeIntent(context: Context): Intent =
            Intent(context, AlarmRingService::class.java).setAction(ACTION_SNOOZE)

        fun dismissSoundIntent(context: Context): Intent =
            Intent(context, AlarmRingService::class.java).setAction(ACTION_DISMISS_SOUND)
    }
}
