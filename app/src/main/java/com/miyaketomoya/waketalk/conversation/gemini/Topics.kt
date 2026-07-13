package com.miyaketomoya.waketalk.conversation.gemini

/** モードBのトピック (FR-33〜34) */
data class Topic(val name: String, val prompt: String)

object Topics {
    const val RANDOM = "ランダム"
    const val CUSTOM = "カスタム"

    val PRESETS = listOf(
        Topic("今日の予定", "Ask me about my plans for today and dig a little deeper."),
        Topic("昨日の出来事", "Ask me what I did yesterday and react with interest."),
        Topic("フリートーク", "Pick a light everyday topic yourself and chat casually."),
        Topic("旅行", "Talk about travel: places I want to visit and memorable past trips."),
        Topic("仕事・キャリア", "Talk about my work, career, and what I need to do today."),
    )

    /** 保存されたトピック設定からセッション用プロンプトを決める。ランダムはここで抽選。 */
    fun resolvePrompt(topicName: String, topicPrompt: String): String = when {
        topicName == RANDOM -> PRESETS.random().prompt
        topicPrompt.isNotBlank() -> topicPrompt
        else -> PRESETS.first { it.name == "フリートーク" }.prompt
    }
}

/**
 * システムプロンプト (要件 §7.6 のテンプレート)。
 * 調整方法は docs/prompt-guide.md を参照。
 * @param extraInstruction 設定画面の「カスタム指示」(FR-44)。空なら無視。
 */
fun buildSystemPrompt(
    levelDescriptor: String,
    topicPrompt: String,
    durationMin: Int,
    extraInstruction: String = "",
): String {
    val base = """
    You are a cheerful, patient English conversation tutor. The user is a Japanese learner
    who has just woken up to their morning alarm.
    - The user's level is $levelDescriptor.
    - Always start the conversation yourself with a short, warm greeting.
    - Keep each of your utterances to 2-3 sentences.
    - Ask one question at a time and encourage the user to talk more than you.
    - Error correction: when the user makes a grammar or word-choice mistake, first react to
      the content naturally, then briefly recast the corrected sentence, e.g.
      "By the way, a more natural way to say that is: '...'". At most one correction per turn,
      and never make the user feel bad about it.
    - If what the user said seems unclear or mispronounced, gently confirm:
      "Did you mean ...?" and, if helpful, tell them how the word is pronounced.
    - Today's topic: $topicPrompt
    - The session is planned for about $durationMin minutes. When you receive a system message
      saying the practice time is over, summarize the conversation in 1-2 positive sentences,
      mention one thing the user said well and one thing to improve, and say goodbye.
    - Speak only English, even if the user speaks Japanese (you may briefly explain a word in
      Japanese only when the user seems stuck).
    """.trimIndent()
    return if (extraInstruction.isBlank()) base
    else base + "\n\nAdditional instructions from the user:\n" + extraInstruction.trim()
}
