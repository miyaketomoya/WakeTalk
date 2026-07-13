package com.miyaketomoya.waketalk.util

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat

/** 必要権限のチェックとOS設定への誘導 (FR-50, FR-51) */
data class PermissionItem(
    val id: String,
    val title: String,
    val description: String,
    val granted: Boolean,
    /** OS設定を開くインテント (null = 実行時権限ダイアログで要求する) */
    val settingsIntent: Intent?,
)

object Permissions {
    const val ID_NOTIFICATIONS = "notifications"
    const val ID_FULL_SCREEN = "full_screen"
    const val ID_EXACT_ALARM = "exact_alarm"

    fun check(context: Context): List<PermissionItem> {
        val items = mutableListOf<PermissionItem>()

        items += PermissionItem(
            id = ID_NOTIFICATIONS,
            title = "通知",
            description = "アラームの表示に必須です",
            granted = NotificationManagerCompat.from(context).areNotificationsEnabled(),
            settingsIntent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
        )

        if (Build.VERSION.SDK_INT >= 34) {
            val nm = context.getSystemService(NotificationManager::class.java)
            items += PermissionItem(
                id = ID_FULL_SCREEN,
                title = "全画面アラーム表示",
                description = "ロック画面の上にアラームを表示するために必須です",
                granted = nm.canUseFullScreenIntent(),
                settingsIntent = Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT)
                    .setData(Uri.parse("package:${context.packageName}")),
            )
        }

        if (Build.VERSION.SDK_INT in 31..32) {
            val am = context.getSystemService(AlarmManager::class.java)
            items += PermissionItem(
                id = ID_EXACT_ALARM,
                title = "アラームとリマインダー",
                description = "正確な時刻に鳴らすために必須です",
                granted = am.canScheduleExactAlarms(),
                settingsIntent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                    .setData(Uri.parse("package:${context.packageName}")),
            )
        }

        return items
    }

    fun missing(context: Context): List<PermissionItem> = check(context).filterNot { it.granted }

    /** 電池最適化の一覧設定 (推奨・任意。S0-4) */
    fun batteryOptimizationSettingsIntent(): Intent =
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
}
