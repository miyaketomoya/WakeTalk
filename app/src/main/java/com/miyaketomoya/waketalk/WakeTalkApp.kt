package com.miyaketomoya.waketalk

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.room.Room
import com.miyaketomoya.waketalk.alarm.AlarmScheduler
import com.miyaketomoya.waketalk.data.AlarmRepository
import com.miyaketomoya.waketalk.data.ApiKeyStore
import com.miyaketomoya.waketalk.data.AppDatabase
import com.miyaketomoya.waketalk.data.SettingsRepository

class WakeTalkApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ALARM,
                getString(R.string.channel_alarm),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                // 音はサービス側で USAGE_ALARM ストリームで鳴らす (FR-4)
                setSound(null, null)
                enableVibration(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_MISSED,
                getString(R.string.channel_missed),
                NotificationManager.IMPORTANCE_DEFAULT
            )
        )
    }

    companion object {
        const val CHANNEL_ALARM = "alarm"
        const val CHANNEL_MISSED = "missed"
    }
}

/** 手動DI (要件 §7.8: 規模が小さいためDIフレームワークは導入しない) */
class AppContainer(context: Context) {
    val scheduler = AlarmScheduler(context)
    private val database =
        Room.databaseBuilder(context, AppDatabase::class.java, "waketalk.db")
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3)
            .build()
    val alarmRepository = AlarmRepository(database.alarmDao(), scheduler)
    val conversationLogDao = database.conversationLogDao()
    val settingsRepository = SettingsRepository(context)
    val apiKeyStore = ApiKeyStore(context)
}

val Context.appContainer: AppContainer
    get() = (applicationContext as WakeTalkApp).container
