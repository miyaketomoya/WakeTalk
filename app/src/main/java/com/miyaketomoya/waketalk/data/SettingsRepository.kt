package com.miyaketomoya.waketalk.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

/** 英語レベル (FR-35) */
enum class EnglishLevel(val label: String, val promptDescriptor: String) {
    BEGINNER(
        "初級",
        "beginner (around CEFR A2): use simple everyday vocabulary, short sentences, and speak slowly",
    ),
    INTERMEDIATE(
        "中級",
        "intermediate (around CEFR B1-B2): use natural everyday English at a moderate pace",
    ),
    ADVANCED(
        "上級",
        "advanced (around CEFR C1): speak naturally with rich vocabulary at native-like speed",
    ),
}

class SettingsRepository(private val context: Context) {
    private val keyOnboardingDone = booleanPreferencesKey("onboarding_done")
    private val keyModelName = stringPreferencesKey("gemini_live_model")
    private val keyEnglishLevel = stringPreferencesKey("english_level")
    private val keyCustomInstruction = stringPreferencesKey("custom_instruction")
    private val keyProactiveAudio = booleanPreferencesKey("proactive_audio")

    val onboardingDone: Flow<Boolean> =
        context.dataStore.data.map { it[keyOnboardingDone] ?: false }

    suspend fun setOnboardingDone() {
        context.dataStore.edit { it[keyOnboardingDone] = true }
    }

    /** Gemini Live モデル名 (要件 §7.6: ハードコードせず差し替え可能に) */
    val modelName: Flow<String> =
        context.dataStore.data.map { it[keyModelName] ?: DEFAULT_LIVE_MODEL }

    suspend fun setModelName(name: String) {
        context.dataStore.edit { it[keyModelName] = name.trim().ifBlank { DEFAULT_LIVE_MODEL } }
    }

    /**
     * セマンティックな会話終わり検知 (FR-45)。既定ON。
     * プレビューAPI (v1alpha) を使うため、接続不調時はOFFにして従来のVADに戻せる。
     */
    val proactiveAudio: Flow<Boolean> =
        context.dataStore.data.map { it[keyProactiveAudio] ?: true }

    suspend fun setProactiveAudio(enabled: Boolean) {
        context.dataStore.edit { it[keyProactiveAudio] = enabled }
    }

    suspend fun snapshotProactiveAudio(): Boolean = proactiveAudio.first()

    /** システムプロンプトへの追記 (FR-44) */
    val customInstruction: Flow<String> =
        context.dataStore.data.map { it[keyCustomInstruction] ?: "" }

    suspend fun setCustomInstruction(text: String) {
        context.dataStore.edit { it[keyCustomInstruction] = text.trim() }
    }

    suspend fun snapshotCustomInstruction(): String = customInstruction.first()

    val englishLevel: Flow<EnglishLevel> = context.dataStore.data.map {
        runCatching { EnglishLevel.valueOf(it[keyEnglishLevel] ?: "") }
            .getOrDefault(EnglishLevel.INTERMEDIATE)
    }

    suspend fun setEnglishLevel(level: EnglishLevel) {
        context.dataStore.edit { it[keyEnglishLevel] = level.name }
    }

    suspend fun snapshotModelName(): String = modelName.first()
    suspend fun snapshotEnglishLevel(): EnglishLevel = englishLevel.first()

    companion object {
        /** 無料枠のあるLiveモデル (実装時点)。変更は設定画面から可能 */
        const val DEFAULT_LIVE_MODEL = "gemini-2.5-flash-native-audio-preview-09-2025"
    }
}
