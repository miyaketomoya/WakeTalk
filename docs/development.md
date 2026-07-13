# 開発ガイド

経緯を知らない開発者が、環境構築 → ビルド → 実機確認 → 変更、まで進められるための手引き。
内部構造は [architecture.md](architecture.md)、要求仕様は [requirements.md](requirements.md)。

## 1. 環境構築

必要なもの: **JDK 17** / **Android SDK (platform 35, build-tools 35.0.0)**。
Android Studio があれば全部入り。CLIだけなら:

```bash
# macOS (Homebrew) の例
brew install openjdk@17
export JAVA_HOME=$(brew --prefix openjdk@17)/libexec/openjdk.jdk/Contents/Home

# Android SDK (コマンドラインツール) — Studio利用者は不要
# https://developer.android.com/studio#command-line-tools-only を
# ~/Library/Android/sdk/cmdline-tools/latest に配置して:
sdkmanager "platform-tools" "platforms;android-35" "build-tools;35.0.0"
```

リポジトリ直下に `local.properties` を作成:

```
sdk.dir=/Users/<you>/Library/Android/sdk
```

## 2. ビルド・テスト・インストール

```bash
./gradlew :app:assembleDebug :app:testDebugUnitTest   # ビルド+単体テスト
adb install -r app/build/outputs/apk/debug/app-debug.apk  # 実機へ(上書き)
adb logcat -s AndroidRuntime:E                        # クラッシュ確認の最低限
```

- 単体テストの対象は「純粋関数」(発火時刻計算・streak計算)。UI/会話は実機確認。
- 会話機能の動作確認は **設定 → 会話テスト** が最短(アラームを待たなくてよい)。
  APIキーは https://aistudio.google.com/apikey で無料作成。

### 実機での一連の受け入れ確認 (変更後の推奨手順)

1. 2分後のテストアラーム(繰り返しなし・会話=解除後すぐ・アプリ内英会話)を作成
2. 画面消灯+ロックで待つ → 鳴動 → スライド解除 → 会話開始(ロック解除不要のはず)
3. 会話: AIから挨拶が来る / 自分の発話が右吹き出しに出る / 話し終わりに反応する /
   目標時間で締めて終了 / 履歴に全文が残る

## 3. チューニング可能な定数

体感調整はほぼ以下だけで完結する。

| 定数/設定 | 場所 | 既定値 | 意味 |
|-----------|------|--------|------|
| `VOICE_THRESHOLD` | `GeminiLiveSession` | 500 | 「声」とみなすPCM平均振幅。静かな声が拾われない→下げる。ノイズで考え中にならない→上げる |
| 考え中までの無音 | `GeminiLiveSession.thinkingJob` | 1200ms | 話し終わり→💭表示までの時間 |
| `silenceDurationMs` | `GeminiLiveClient` setup | 600 | サーバーVADの発話終了無音時間。短いほど反応が速いが食い気味になる |
| `endOfSpeechSensitivity` | 同上 | HIGH | サーバーVADの終了感度 |
| 再生ドレイン監視 | `GeminiLiveSession.onTurnComplete` | 100ms poll | AI音声を再生し切ってからターン交代 |
| マイクチャンク | `AudioIo.IN_CHUNK_BYTES` | 3200B (100ms) | 送信粒度 |
| タイムアウト(鳴動放置) | `AlarmRingService.TIMEOUT_MILLIS` | 5分 | FR-10 |
| 締め切りの猶予 | `GeminiLiveSession` timer | 60s | 時間切れ通告後の強制終了まで |
| 既定Liveモデル | `SettingsRepository.DEFAULT_LIVE_MODEL` | gemini-2.5-flash-native-audio-preview-09-2025 | 設定画面からも変更可 |

## 4. よくある変更の手順

### トピックのプリセットを増やす
`conversation/gemini/Topics.kt` の `PRESETS` に `Topic(表示名, 英語の指示)` を追加するだけ。
編集画面の選択肢に自動で並ぶ。

### プロンプトを変える
[prompt-guide.md](prompt-guide.md) 参照。恒久変更は `buildSystemPrompt()`、
実験は設定画面「カスタム指示」。

### DBスキーマを変える
1. `data/` のEntityにフィールド追加(デフォルト値必須)
2. `AppDatabase` の `version` を+1し、`MIGRATION_N_N+1` を追加(`ALTER TABLE …`)
3. `WakeTalkApp` の `addMigrations(...)` に登録
**注意**: fallbackToDestructiveMigration は使わない(アラーム・履歴が消える)。

### 会話プロバイダを追加する (例: OpenAI Realtime, FR-40)
`conversation/gemini/` を参考に `conversation/openai/` を作り、
`GeminiLiveSession` 相当(状態機械+`state`/`messages` Flow)を実装して
`ConversationActivity.prepare()` で分岐する。`alarm/` には手を入れないこと (NFR-1)。

### バージョンを上げる
`app/build.gradle.kts` の `versionCode`(+1)と `versionName`、
`SettingsScreen` の About 表記、`CHANGELOG.md` を更新。

## 5. デバッグの勘所

| 症状 | 見る場所 |
|------|----------|
| アラームが鳴らない | 権限3点(設定画面に一覧あり)→ 電池最適化 → `adb shell dumpsys alarm | grep waketalk` |
| ロック上に出ない | API34+: `canUseFullScreenIntent`。オンボーディングの「全画面アラーム表示」 |
| 会話が繋がらない | エラーメッセージが原因別(FR-39)。404ならモデル名、401/403ならキー。スマート応答判定(v1alpha)をOFFにして切り分け |
| AIが反応しない | ①「返事が来ないときはタップ」で強制 ②`VOICE_THRESHOLD` を下げる ③スマート応答判定OFFでVAD劣化か切り分け |
| 自分の声で会話が乱れる | 半二重制御が効いているか(AI発話中にマイク送信していないか)。architecture.md §3.3 |

## 6. リポジトリ構成

```
├ CLAUDE.md                 … AIアシスタント向けの入口(現状と資料への導線)
├ README.md                 … ユーザー向け概要
├ CHANGELOG.md              … 変更履歴
├ docs/
│  ├ requirements.md        … 要件定義書(正)。FR/NFR番号の出典
│  ├ architecture.md        … 内部構造・会話アルゴリズム
│  ├ development.md         … 本書
│  ├ prompt-guide.md        … プロンプト調整
│  └ poc-m0.md              … 外部アプリ起動PoCの結果(モードB昇格の根拠)
└ app/src/main/java/com/miyaketomoya/waketalk/…
```
