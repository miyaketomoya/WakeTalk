# プロンプト調整ガイド

アプリ内英会話のAIの振る舞いは「システムプロンプト」で決まる。いじる場所は2つ。

## 1. 設定画面の「カスタム指示」(再ビルド不要・推奨)

設定 → アプリ内英会話 → カスタム指示。ここに書いた内容はシステムプロンプトの末尾に
「ユーザーからの追加指示」として毎回追記される。英語推奨(日本語でも概ね通じる)。

### コピペで使える例

**文法指摘を厳しめに:**
```
Correct every grammar mistake I make. After responding naturally, always show the corrected
sentence starting with "✏️ Better:".
```

**発音の指摘を積極的に:**
```
Pay close attention to my pronunciation. If a word seems mispronounced or unclear from the
transcription, stop and coach me: show the word, its stress pattern, and ask me to repeat it.
```

**新しい語彙を仕込む:**
```
In each of your turns, use one slightly advanced word or idiom, and briefly gloss it in
parentheses so I can learn it.
```

**ビジネス英語モード:**
```
Roleplay as my colleague in a global tech company. Use business vocabulary and occasionally
ask me to explain my work as if in a stand-up meeting.
```

**話す量を増やさせる:**
```
If my answer is shorter than two sentences, ask a follow-up question that forces me to
elaborate before moving on.
```

## 2. ベーステンプレート (コード変更)

`app/src/main/java/com/miyaketomoya/waketalk/conversation/gemini/Topics.kt` の
`buildSystemPrompt()` がベース。ここには「AIから挨拶で始める」「1ターン2〜3文」
「文法はrecast方式でさりげなく直す」「時間切れの締め方」などの土台が書いてある。
恒久的に変えたい振る舞いはここを編集して再ビルドする。

トピックのプリセット(`Topics.PRESETS`)も同ファイル。プリセットを増やすと
アラーム編集画面の選択肢に自動で並ぶ。

## 3. 仕組みの補足

- レベル(初級/中級/上級)は `SettingsRepository.EnglishLevel` の `promptDescriptor` が
  プロンプトに埋め込まれる。語彙・速度の指示はここで効く。
- 「時間です」の合図はアプリがタイマーで
  `(System: the practice time is over. ...)` というテキストを送ることで実現している
  (`GeminiLiveSession`)。締めの挙動を変えたい場合はこの文言も対象。
- 会話開始の挨拶はアプリが
  `(The morning alarm just rang and I woke up. Please greet me ...)` を送って誘発している。
