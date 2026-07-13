package com.miyaketomoya.waketalk.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_FIRE) return
        val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, -1L)
        if (alarmId < 0) return
        val service = Intent(context, AlarmRingService::class.java)
            .setAction(AlarmRingService.ACTION_START)
            .putExtras(intent)
        ContextCompat.startForegroundService(context, service)
    }

    companion object {
        private const val ACTION_FIRE = "com.miyaketomoya.waketalk.action.ALARM_FIRE"
        const val EXTRA_ALARM_ID = "alarm_id"
        const val EXTRA_SNOOZE_REMAINING = "snooze_remaining"
        const val EXTRA_IS_SNOOZE = "is_snooze"

        fun fireIntent(
            context: Context,
            alarmId: Long,
            snoozeRemaining: Int,
            isSnooze: Boolean,
        ): Intent = Intent(context, AlarmReceiver::class.java)
            .setAction(ACTION_FIRE)
            .putExtra(EXTRA_ALARM_ID, alarmId)
            .putExtra(EXTRA_SNOOZE_REMAINING, snoozeRemaining)
            .putExtra(EXTRA_IS_SNOOZE, isSnooze)
    }
}
