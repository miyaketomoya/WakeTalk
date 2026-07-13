package com.miyaketomoya.waketalk.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.miyaketomoya.waketalk.data.Alarm
import com.miyaketomoya.waketalk.ui.MainActivity
import java.time.ZonedDateTime

/**
 * AlarmManager.setAlarmClock によるスケジューリング (要件 §7.1)。
 * Doze の影響を受けず、ステータスバーに次アラームが表示される。
 */
class AlarmScheduler(private val context: Context) {
    private val alarmManager = context.getSystemService(AlarmManager::class.java)

    /** API 31-32 では SCHEDULE_EXACT_ALARM の付与が必要 (FR-51) */
    fun canScheduleExact(): Boolean =
        Build.VERSION.SDK_INT < 31 || alarmManager.canScheduleExactAlarms()

    /** 次回の通常発火を登録する。無効なアラームはキャンセル。 */
    fun schedule(alarm: Alarm) {
        if (!alarm.enabled) {
            cancel(alarm.id)
            return
        }
        val at = NextTriggerCalculator.next(
            ZonedDateTime.now(), alarm.hour, alarm.minute, alarm.daysOfWeek
        )
        scheduleAt(alarm.id, at.toInstant().toEpochMilli(), alarm.snoozeMaxCount, isSnooze = false)
    }

    /** スヌーズ発火を登録する (FR-7)。snoozeRemaining は残り許容回数。 */
    fun scheduleSnooze(alarm: Alarm, snoozeRemaining: Int) {
        val at = System.currentTimeMillis() + alarm.snoozeIntervalMin * 60_000L
        scheduleAt(alarm.id, at, snoozeRemaining, isSnooze = true)
    }

    private fun scheduleAt(alarmId: Long, triggerAtMillis: Long, snoozeRemaining: Int, isSnooze: Boolean) {
        if (!canScheduleExact()) return
        val fire = PendingIntent.getBroadcast(
            context,
            alarmId.toInt(),
            AlarmReceiver.fireIntent(context, alarmId, snoozeRemaining, isSnooze),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val show = PendingIntent.getActivity(
            context,
            alarmId.toInt(),
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAtMillis, show), fire)
    }

    fun cancel(alarmId: Long) {
        val existing = PendingIntent.getBroadcast(
            context,
            alarmId.toInt(),
            AlarmReceiver.fireIntent(context, alarmId, 0, false),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (existing != null) {
            alarmManager.cancel(existing)
            existing.cancel()
        }
    }
}
