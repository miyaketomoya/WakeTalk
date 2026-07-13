package com.miyaketomoya.waketalk.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 会話履歴 (FR-38)。
 * v0.3.0 から会話全文も端末内にのみ保存する (FR-41。オーナー要望による NFR-5 の改訂)。
 */
@Entity(tableName = "conversation_logs")
data class ConversationLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** epoch millis */
    val startedAt: Long,
    val durationSec: Int,
    val topicName: String,
    /** false = 早期終了 */
    val completed: Boolean,
    /** 会話全文 ("You: …" / "AI: …" 形式)。端末外に出さない */
    val transcript: String = "",
)

@Dao
interface ConversationLogDao {
    @Query("SELECT * FROM conversation_logs ORDER BY startedAt DESC")
    fun observeAll(): Flow<List<ConversationLog>>

    @Insert
    suspend fun insert(log: ConversationLog)
}

/** 連続日数の計算 (純粋関数。NFR-8 のテスト対象) */
object StreakCalculator {
    /**
     * 会話した日の集合から連続日数を返す。
     * 今日または昨日を終端とする連続を数える(今朝まだ話していなくても昨日までの連続は生きている)。
     */
    fun streak(days: Set<LocalDate>, today: LocalDate): Int {
        var anchor = when {
            today in days -> today
            today.minusDays(1) in days -> today.minusDays(1)
            else -> return 0
        }
        var count = 0
        while (anchor in days) {
            count++
            anchor = anchor.minusDays(1)
        }
        return count
    }

    fun toLocalDate(epochMillis: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate =
        Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate()
}
