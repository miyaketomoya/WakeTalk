package com.miyaketomoya.waketalk.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [Alarm::class, ConversationLog::class],
    version = 3,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun alarmDao(): AlarmDao
    abstract fun conversationLogDao(): ConversationLogDao

    companion object {
        /** v1 (Phase 1) → v2 (Phase 2: モードB用カラムと会話履歴) */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE alarms ADD COLUMN topicName TEXT NOT NULL DEFAULT 'フリートーク'"
                )
                db.execSQL(
                    "ALTER TABLE alarms ADD COLUMN topicPrompt TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "ALTER TABLE alarms ADD COLUMN targetDurationMin INTEGER NOT NULL DEFAULT 3"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS conversation_logs (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "startedAt INTEGER NOT NULL, " +
                        "durationSec INTEGER NOT NULL, " +
                        "topicName TEXT NOT NULL, " +
                        "completed INTEGER NOT NULL)"
                )
            }
        }

        /** v2 → v3: 会話全文の保存 (FR-41) */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE conversation_logs ADD COLUMN transcript TEXT NOT NULL DEFAULT ''"
                )
            }
        }
    }
}
