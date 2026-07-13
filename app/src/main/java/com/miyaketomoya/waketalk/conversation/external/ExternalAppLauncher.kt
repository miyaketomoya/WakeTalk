package com.miyaketomoya.waketalk.conversation.external

import android.content.Context
import android.content.Intent
import com.miyaketomoya.waketalk.data.ExternalTarget

/**
 * モードA: 外部アプリ(Gemini / ChatGPT)の起動 (要件 §7.4)。
 * ベストエフォートで候補インテントを順に試す。M0 PoC の検証対象。
 */
object ExternalAppLauncher {

    private const val PKG_GEMINI = "com.google.android.apps.bard"
    private const val PKG_GOOGLE_APP = "com.google.android.googlequicksearchbox"
    private const val PKG_CHATGPT = "com.openai.chatgpt"

    /** 設定画面で選択肢をグレーアウトするための可用性判定 (FR-22) */
    fun isAvailable(context: Context, target: ExternalTarget): Boolean =
        candidates(context, target).isNotEmpty()

    /** 起動を試みる。成功なら true (FR-24: 失敗してもクラッシュさせない)。 */
    fun launch(context: Context, target: ExternalTarget): Boolean {
        for (intent in candidates(context, target)) {
            val ok = runCatching {
                context.startActivity(
                    intent.addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    )
                )
            }.isSuccess
            if (ok) return true
        }
        return false
    }

    /** 優先順に解決可能なインテントを返す (§7.4 の表) */
    private fun candidates(context: Context, target: ExternalTarget): List<Intent> {
        val pm = context.packageManager
        val list = mutableListOf<Intent?>()
        when (target) {
            ExternalTarget.GEMINI_ASSISTANT -> {
                // デフォルトアシスタント(Gemini設定時)を音声待機で起動
                list += Intent(Intent.ACTION_VOICE_COMMAND)
                list += pm.getLaunchIntentForPackage(PKG_GEMINI)
                list += pm.getLaunchIntentForPackage(PKG_GOOGLE_APP)
            }
            ExternalTarget.GEMINI_APP -> {
                list += pm.getLaunchIntentForPackage(PKG_GEMINI)
                list += pm.getLaunchIntentForPackage(PKG_GOOGLE_APP)
            }
            ExternalTarget.CHATGPT_APP -> {
                list += pm.getLaunchIntentForPackage(PKG_CHATGPT)
            }
        }
        return list.filterNotNull().filter {
            it.component != null || it.resolveActivity(pm) != null
        }
    }
}
