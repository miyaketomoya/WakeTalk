package com.miyaketomoya.waketalk.data

import com.miyaketomoya.waketalk.alarm.AlarmScheduler
import kotlinx.coroutines.flow.Flow

/**
 * アラームの永続化とスケジューリングの同期を一手に引き受ける。
 * UI・サービスは必ずここを経由する(DB と AlarmManager の不整合を防ぐ)。
 */
class AlarmRepository(
    private val dao: AlarmDao,
    private val scheduler: AlarmScheduler,
) {
    fun observeAll(): Flow<List<Alarm>> = dao.observeAll()

    suspend fun get(id: Long): Alarm? = dao.getById(id)

    suspend fun save(alarm: Alarm): Alarm {
        val id = dao.upsert(alarm)
        val saved = if (alarm.id == 0L) alarm.copy(id = id) else alarm
        if (saved.enabled) scheduler.schedule(saved) else scheduler.cancel(saved.id)
        return saved
    }

    suspend fun delete(alarm: Alarm) {
        dao.delete(alarm)
        scheduler.cancel(alarm.id)
    }

    suspend fun setEnabled(id: Long, enabled: Boolean) {
        dao.setEnabled(id, enabled)
        val alarm = dao.getById(id) ?: return
        if (enabled) scheduler.schedule(alarm) else scheduler.cancel(id)
    }

    /** 1回のみのアラームが鳴った後に無効化する (発火時に呼ぶ) */
    suspend fun disableOneShot(id: Long) {
        dao.setEnabled(id, false)
    }

    /** 再起動・時刻変更時の全再登録 (FR-8) */
    suspend fun rescheduleAll() {
        dao.getAll().filter { it.enabled }.forEach { scheduler.schedule(it) }
    }
}
