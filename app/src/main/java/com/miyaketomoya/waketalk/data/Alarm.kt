package com.miyaketomoya.waketalk.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/** 会話トリガー (FR-20) */
enum class ConversationTrigger { OFF, IMMEDIATE, COUNTDOWN }

/** 会話モード (要件 §3.1)。IN_APP_API = アプリ内 Gemini Live 会話 (本命, §13-5)。 */
enum class ProviderMode { EXTERNAL_APP, IN_APP_API }

/** モードAの起動先 (FR-22) */
enum class ExternalTarget { GEMINI_ASSISTANT, GEMINI_APP, CHATGPT_APP }

/** アラーム (要件 §8.1) */
@Entity(tableName = "alarms")
data class Alarm(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val hour: Int = 7,
    val minute: Int = 0,
    /** bit0=月 … bit6=日。0 = 繰り返しなし(1回のみ) */
    val daysOfWeek: Int = 0,
    val label: String = "",
    val enabled: Boolean = true,
    val soundUri: String? = null,
    val fadeInSec: Int = 30,
    val snoozeIntervalMin: Int = 9,
    val snoozeMaxCount: Int = 3,
    val conversationTrigger: ConversationTrigger = ConversationTrigger.IMMEDIATE,
    val countdownSec: Int = 30,
    /** 「今日はスキップ」長押しの許可。既定は無効 (FR-23) */
    val skipEnabled: Boolean = false,
    val providerMode: ProviderMode = ProviderMode.IN_APP_API,
    val externalTarget: ExternalTarget = ExternalTarget.GEMINI_ASSISTANT,
    /** モードB: トピック表示名 (FR-33)。"ランダム" はセッション開始時に抽選 */
    val topicName: String = "フリートーク",
    /** モードB: システムプロンプトに挿入するトピック指示 (FR-33〜34) */
    val topicPrompt: String = "",
    /** モードB: 目標会話時間 (分, FR-36) */
    val targetDurationMin: Int = 3,
)

/** daysOfWeek ビットマスクの補助。ISO 準拠で月曜=bit0。 */
object DayOfWeekMask {
    fun bitOf(isoDayOfWeek: Int): Int = 1 shl (isoDayOfWeek - 1)
    fun contains(mask: Int, isoDayOfWeek: Int): Boolean = mask and bitOf(isoDayOfWeek) != 0
    fun toggle(mask: Int, isoDayOfWeek: Int): Int = mask xor bitOf(isoDayOfWeek)
}
