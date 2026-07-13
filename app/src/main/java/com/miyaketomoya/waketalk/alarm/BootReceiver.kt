package com.miyaketomoya.waketalk.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.miyaketomoya.waketalk.appContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** 再起動・時刻/タイムゾーン変更で全アラームを再登録する (FR-8, §7.1) */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> {
                val result = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        context.appContainer.alarmRepository.rescheduleAll()
                    } finally {
                        result.finish()
                    }
                }
            }
        }
    }
}
