# アーキテクチャ

Wake Talk の内部構造。**このドキュメントと [development.md](development.md) だけで、経緯を知らない開発者が把握・変更できること**を目的とする。要求仕様は [requirements.md](requirements.md)(FR/NFR番号は本書からも参照する)。

## 1. 全体像

```
┌─────────────────────────── app (単一モジュール) ───────────────────────────┐
│                                                                             │
│  ui/                          alarm/                    conversation/       │
│  ├ MainActivity (Nav)         ├ AlarmScheduler          ├ external/         │
│  ├ list/ AlarmListScreen      ├ NextTriggerCalculator   │  └ ExternalAppLauncher
│  ├ edit/ AlarmEditScreen      ├ AlarmReceiver           └ gemini/           │
│  ├ ring/ RingActivity ────────├ AlarmRingService           ├ GeminiLiveClient
│  ├ conversation/              └ BootReceiver               ├ GeminiLiveSession
│  │  └ ConversationActivity ◄──────────────────────────────├ AudioIo        │
│  ├ settings/ SettingsScreen                                └ Topics        │
│  └ history/ HistoryScreen                                                   │
│                                                                             │
│  data/  Alarm / AlarmDao / ConversationLog / AppDatabase (Room v3)          │
│         AlarmRepository / SettingsRepository (DataStore) / ApiKeyStore      │
│  WakeTalkApp ─ AppContainer (手動DI。全依存の生成はここだけ)               │
└─────────────────────────────────────────────────────────────────────────────┘
```

**依存の向きの鉄則** (NFR-1): `alarm/` は `conversation/` に依存しない。会話機能がどれだけ
壊れてもアラームは鳴る。会話への橋渡しは `RingActivity` が一方向に行うだけ。

## 2. アラームの信頼性設計 (Phase 1)

### 2.1 スケジューリング

- `AlarmManager.setAlarmClock()` を使用(Doze免除・ステータスバー表示)。`AlarmScheduler`。
- 次回時刻計算は純粋関数 `NextTriggerCalculator.next()`(単体テスト済み)。
  曜日は bit0=月 … bit6=日 のビットマスク(`DayOfWeekMask`)。
- repeating系APIは使わず、**発火のたびに次回分を再登録**する(鳴動サービス内)。
- 再起動/時刻変更/TZ変更 → `BootReceiver` が全アラーム再登録 (FR-8)。
- DBとAlarmManagerの整合は `AlarmRepository` に集約。保存/削除/ON-OFFは必ずここを通す。

### 2.2 発火 → 鳴動の流れ

```
AlarmManager ─(PendingIntent)→ AlarmReceiver ─(startForegroundService)→ AlarmRingService
                                                        │ startForeground(mediaPlayback)
                                                        │ fullScreenIntent 通知
                                                        ▼
                                              RingActivity (ロック上に表示)
```

- `AlarmRingService`: 音の再生(`USAGE_ALARM`・フェードイン)、スヌーズ、5分タイムアウト
  (FR-10)、部分WakeLock。**Activityは表示に徹する**(回転・誤バックで音が止まらない)。
- サービス⇔画面の共有状態は `AlarmRingService.session: MutableStateFlow<RingSession?>`
  (companion object のプロセス内シングルトン)。null = 鳴動していない。
- 通知の「止める」ボタンも RingActivity 経由にして会話トリガーを迂回させない (§4.2)。

### 2.3 RingActivity の状態遷移

```
RINGING ─スライド解除→ (トリガー設定で分岐)
   │                     OFF       → 終了
   │                     IMMEDIATE → LAUNCHING
   │                     COUNTDOWN → COUNTDOWN ─満了→ LAUNCHING
   │                                    └─「今日はスキップ」3秒長押し(許可時のみ)→ 終了
   └─スヌーズ/タイムアウト(session=null を観測)→ 終了

LAUNCHING: providerMode により分岐
   IN_APP_API   → ConversationActivity 起動 (ロック解除不要。自アプリのため)
   EXTERNAL_APP → requestDismissKeyguard → ExternalAppLauncher (解除必須。F6)
```

## 3. アプリ内英会話 (Phase 2 / モードB)

### 3.1 コンポーネント

| クラス | 責務 |
|--------|------|
| `GeminiLiveClient` | Gemini Live API (BidiGenerateContent) のWebSocketプロトコル。JSONの組立/解析はここに閉じる |
| `AudioIo` | マイク録音 (16kHz mono PCM16, `VOICE_COMMUNICATION`+AEC/NS) と再生 (24kHz mono PCM16, `USAGE_ALARM`)。再生残量カウンタを持つ |
| `GeminiLiveSession` | **会話の状態機械**(下記)。ターン管理・タイマー・チャット蓄積 |
| `ConversationActivity` | S4画面。APIキー/設定の読込、セッション生成、履歴保存 |

接続はアプリ→Googleの直接WebSocket。バックエンドなし (§3.2)。
APIキーは Android Keystore の鍵でAES-GCM暗号化してDataStoreに保存 (`ApiKeyStore`)。

### 3.2 WebSocketプロトコル (GeminiLiveClient)

- URL: `wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.{ver}.GenerativeService.BidiGenerateContent?key=API_KEY`
  - `{ver}` = `v1alpha`(スマート応答判定ON時。Proactive Audioがプレビューのため)/ `v1beta`(OFF時)
- 送信メッセージ:
  - `setup`: モデル名、`responseModalities:["AUDIO"]`、システムプロンプト、
    `outputAudioTranscription`(AI字幕)、`inputAudioTranscription`(ユーザー文字起こし)、
    `realtimeInputConfig.automaticActivityDetection`(VAD調整)、
    `proactivity.proactiveAudio`(ON時のみ)
  - `realtimeInput.audio`: マイクPCMのbase64 (100ms=3200バイト単位)
  - `clientContent`(テキストターン): 挨拶トリガー・時間切れ通告・「返事を促す」に使用
- 受信メッセージ:
  - `setupComplete` → セッション開始
  - `serverContent.modelTurn.parts[].inlineData.data` → AI音声PCM
  - `serverContent.outputTranscription.text` / `inputTranscription.text` → 字幕(増分)
  - `serverContent.turnComplete` / `interrupted`
- サーバーはJSONを**バイナリフレーム**で送ることがある → text/bytes両方の `onMessage` を処理。
- エラー変換 (FR-39): HTTP 401/403=キー無効, 404=モデル名, 429=上限, 他=接続エラー。

### 3.3 会話セッションの状態機械 (GeminiLiveSession)

```
                    ┌──────────────────────────────────────────────┐
                    ▼                                              │
Connecting ─setupComplete→ AiSpeaking ─turnComplete＆再生完了→ UserTurn
                    ▲          ▲                                   │ 無音1.2s(発話後)
     音声チャンク受信│          │音声チャンク受信                    ▼
                    └──────────┴────────────────────────────── Thinking
                                                                   │
              endEarly() / タイマー満了+締めturn完了 / onClosed     ▼
                                    Finished(durationSec, completed) / Failed(msg)
```

**会話終わり検知は3層構造** (FR-42/43/45):

1. **セマンティック判定 (Proactive Audio, FR-45)** — サーバー側。ネイティブオーディオ
   モデル自身が発話の中身から「話し終わった・応答すべき」を判断する。設定でON/OFF
   (既定ON)。OFF時やモデル非対応時は次の層に落ちる。
2. **サーバーVAD (FR-42)** — `endOfSpeechSensitivity: END_SENSITIVITY_HIGH`,
   `silenceDurationMs: 600`。音量ベースの発話終了検出。
3. **手動ナッジ (FR-43)** — UI「返事が来ないときはタップ」→ `nudge()` が
   `clientContent` テキストを送り、モデルに応答を強制する。最後の保険。

**クライアント側の「考え中」表示 (FR-42)** はUX演出であり判定には関与しない:
- マイク各チャンクの平均振幅 > `VOICE_THRESHOLD`(=500, 経験値)なら「声」とみなし
  `lastVoiceAtMs` を更新。
- 250ms周期のループが「UserTurn ∧ このターンで一度話した ∧ 1.2秒無音」で
  `Thinking` に遷移。声が再開したら `UserTurn` に戻す。

**半二重制御(エコー対策)**: マイク送信は `UserTurn`/`Thinking` 状態のときだけ。
AI再生中は送らないため、スピーカー音の回り込みによる自己割り込みが起きない。
代償としてAI発話への割り込み(barge-in)はできない。`AudioIo.isPlaying`
(再生残量カウンタ>0)が「再生し切ったか」の判定に使われ、`turnComplete` 受信後も
再生が終わるまで `UserTurn` に遷移しない。

**時間管理 (FR-36)**: `setupComplete` から `targetDurationMin` 経過で
`(System: the practice time is over...)` をテキスト送信 → モデルが締めの発話 →
その `turnComplete` で `Finished(completed=true)`。60秒以内に締めない場合は強制終了。

**チャット蓄積 (FR-41)**: 確定リスト`committed` + 進行中バッファ2本(user/ai)。
- `inputTranscription` → userバッファへ追記(このときaiバッファが残っていれば先に確定)
- `outputTranscription` → aiバッファへ追記(このときuserバッファが残っていれば先に確定)
- `turnComplete` → 両バッファ確定
- UI公開値は `committed + 進行中バッファ` を都度合成(リアルタイム字幕になる)
- 終了時に `transcript()`("You: …\nAI: …" 形式)を `ConversationLog.transcript` に保存

### 3.4 プロンプト構成

システムプロンプト = `buildSystemPrompt(レベル記述, トピック指示, 目標分, カスタム指示)`
(`conversation/gemini/Topics.kt`)。詳細と調整例は [prompt-guide.md](prompt-guide.md)。
「AIから話しかける」(FR-32) は接続直後にアプリが送るテキストターンで誘発している。

## 4. データ

### 4.1 Room スキーマ (v3)

- `alarms`: 時刻・曜日マスク・音・スヌーズ設定 + 会話設定
  (`conversationTrigger`, `countdownSec`, `skipEnabled`, `providerMode`,
  `externalTarget`, `topicName`, `topicPrompt`, `targetDurationMin`)
- `conversation_logs`: `startedAt`(epoch ms), `durationSec`, `topicName`,
  `completed`(false=早期終了), `transcript`(全文。端末外に出さない)
- マイグレーション: `AppDatabase.MIGRATION_1_2`(モードB用カラム+ログ表),
  `MIGRATION_2_3`(transcript)。**破壊的再作成は禁止**(ユーザーのアラームが消える)。

### 4.2 DataStore

- `settings`: onboardingDone, modelName, englishLevel, customInstruction, proactiveAudio
- `secure_keys`: 暗号化済みAPIキー("base64(iv):base64(ct)")

### 4.3 連続日数 (streak)

`StreakCalculator.streak(会話した日の集合, today)`: 今日または昨日を終端とする連続日数。
今朝まだ話していなくても昨日までの連続は生きる仕様。単体テスト済み。

## 5. 権限と画面表示の仕組み

| 権限 | 用途 |
|------|------|
| `USE_EXACT_ALARM` / `SCHEDULE_EXACT_ALARM`(≤API32) | 正確な発火 |
| `POST_NOTIFICATIONS` + `USE_FULL_SCREEN_INTENT` | ロック上の全画面鳴動 (API34+は `canUseFullScreenIntent` 確認) |
| `FOREGROUND_SERVICE(_MEDIA_PLAYBACK)` | 鳴動サービス |
| `RECEIVE_BOOT_COMPLETED` | 再登録 |
| `INTERNET` / `RECORD_AUDIO` | モードB |

ロック上表示は `RingActivity`/`ConversationActivity` の
`setShowWhenLocked(true)` + `setTurnScreenOn(true)`。
権限チェックとOS設定への誘導は `util/Permissions.kt` に集約 (FR-50/51)。

## 6. 既知の設計上のトレードオフ

- **barge-in不可**(半二重)。エコーキャンセラ前提の全二重化は将来課題。
- 「考え中」判定はローカルの音量しきい値で、環境ノイズに依存する(調整箇所は
  development.md の定数表)。
- Proactive Audio は v1alpha(プレビュー)依存。壊れたら設定OFFでVADに戻す運用。
- 会話はActivityライフサイクルに乗る(サービス化していない)。画面を閉じると会話も
  終わる=仕様(FR上問題なし)。
