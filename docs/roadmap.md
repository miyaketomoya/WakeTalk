# 改善ロードマップ / バックログ

v0.3.0 時点でのさらなる改善案。**各項目はそのままGitHub Issue化できる粒度**で、
背景(なぜ)・提案(何を)・起点(どこから読むか)を書いてある。
着手前に [architecture.md](architecture.md) と [requirements.md](requirements.md) を読むこと。
優先度は作者の毎朝の体験への影響順(P1=体験に直結 / P2=学習価値の拡大 / P3=配布・拡張)。

---

## P1: 毎朝の体験に直結

### 1. 会話のフォアグラウンドサービス化(画面オフでも会話継続)
- **背景**: 会話は `ConversationActivity` のライフサイクルに乗っており、誤って画面を消す・
  ホームに戻ると会話が切れる。寝起きの誤操作に弱い。
- **提案**: `GeminiLiveSession` を `foregroundServiceType="microphone"` のFGSに移し、
  Activityは表示だけにする(鳴動の `AlarmRingService` と同じ思想)。通知に経過時間と終了ボタン。
- **起点**: `ui/conversation/ConversationActivity.kt` → セッション保持部分の移設。
  `alarm/AlarmRingService.kt` が構造の参考になる。
- **注意**: Android 14+ はFGS microphone の起動元制約あり(アラーム経由の起動は
  full-screen intent からの起動で満たせるはず。要検証)。
- 難易度: 中

### 2. 全二重会話(barge-in: AIの発話に割り込めるようにする)
- **背景**: 現在は半二重(AI再生中マイク停止)でエコー自己割り込みを防いでいる
  (architecture.md §3.3)。自然さでは全二重が上。Live API 自体は `interrupted` 通知で
  barge-in をサポート済み。
- **提案**: 出力を `USAGE_VOICE_COMMUNICATION` 系に変えてハードウェアAECを効かせ、
  AI再生中もマイク送信する実験モードを設定に追加。エコーで自己割り込みが頻発するなら
  「再生音量に応じた送信ゲート」等のハイブリッドに後退。
- **起点**: `conversation/gemini/AudioIo.kt`(AudioAttributes)、
  `GeminiLiveSession.onMicChunk()`(送信ゲート)、`onInterrupted()`(既に実装済み)。
- **トレードオフ**: VOICE_COMMUNICATION系は通話ストリーム音量になり、
  「アラーム音量で確実に聞こえる」現仕様(FR-4の思想)と衝突する。音量制御の設計が必要。
- 難易度: 中〜高(実機でのエコー検証が本体)

### 3. ハードモード: 会話を完了するまで再アラーム
- **背景**: 現在、会話画面を閉じても何も起きない。「強制英会話」の強制力が最後だけ甘い。
- **提案**: アラームごとに「ハードモード」トグルを追加。会話が
  `Finished(completed=true)` にならずに終わった場合、N分後(既定5分)に再鳴動を
  スケジュールする。スヌーズ上限と同様の回数上限も。
- **起点**: `ConversationActivity` の終了ハンドリング → `AlarmScheduler.scheduleSnooze()`
  の流用。`Alarm` エンティティにフィールド追加(DBマイグレーション手順は
  development.md §4)。
- 難易度: 小〜中

### 4. 会話終了時の学習フィードバック画面
- **背景**: プロンプトで「締めに良かった点と改善点を言う」ようにしたが、音声なので
  流れて消える。振り返れる形で残したい。
- **提案**: 締めのタイミングでAIに構造化テキスト(今日の訂正一覧・良かった表現・
  推奨フレーズ)を出させ、結果画面と履歴に保存する。実装は wrap-up 時の
  テキストターンで「JSONで要約も出せ」と指示し、`outputTranscription` とは別に
  パースする方式が簡単(モデルの応答形式ゆらぎに注意)。
- **起点**: `GeminiLiveSession`(wrap-upメッセージ)、`data/ConversationLog.kt`
  (フィールド追加)、`ui/conversation/`(結果画面)。
- 難易度: 中

### 5. 「考え中」判定の較正UI
- **背景**: `VOICE_THRESHOLD=500` は経験値で、環境・話者依存(development.md §3)。
- **提案**: 設定に「マイク感度テスト」画面を追加し、リアルタイム音量バーを見ながら
  しきい値をスライダー調整して保存できるようにする。
- **起点**: `GeminiLiveSession.isVoice()` のしきい値を DataStore 化。
- 難易度: 小

## P2: 学習価値の拡大

### 6. フレーズ帳(訂正・新出表現の蓄積)
- 会話中の訂正("Better: ...")や新出語を抽出して保存し、一覧・検索できるようにする。
  #4 の構造化出力が前提。将来は朝の会話の冒頭で「昨日のフレーズの復習クイズ」に発展可能。
- 難易度: 中(#4に依存)

### 7. トピックの自動多様化
- 履歴を見て直近のトピックを避ける「おまかせ」モード。曜日連動(金曜=週末の予定)。
  さらにRSS/ニュースの見出しをプロンプトに注入する「今日のニュース」トピック
  (通信が増える点と、端末外コンテンツ注入の安全性に注意)。
- **起点**: `conversation/gemini/Topics.kt` の `resolvePrompt()`。
- 難易度: 小(おまかせ)〜中(ニュース)

### 8. AIの声の選択
- Live API の `speechConfig.voiceConfig.prebuiltVoiceConfig.voiceName` を設定画面から
  選べるようにする(モデルにより対応voiceが異なるため、失敗時のフォールバック必須)。
- **起点**: `GeminiLiveClient` の setup JSON。
- 難易度: 小

### 9. レベルの自動調整
- streak・平均会話時間・早期終了率から、レベル(初級/中級/上級)の昇格を提案する
  通知またはバナー。判定ロジックは純粋関数にして単体テスト対象に。
- 難易度: 小〜中

### 10. 週間レポート
- 履歴から週1回(日曜夜など、`AlarmScheduler` 流用)通知で「今週: 5日連続・合計23分」
  を出す。モチベーション維持。
- 難易度: 小

## P3: 信頼性・配布・拡張

### 11. セッション再接続 (Live API の goAway / sessionResumption)
- 現在は切断=会話終了。Live APIはセッションレジュームをサポートしているので、
  Wi-Fi→モバイル切替等で数秒で復帰できるようにする。
- **起点**: `GeminiLiveClient`(`sessionResumption` setup + ハンドル保存)。
- 難易度: 中

### 12. モデル名の自動フォールバック
- 404(モデル名不正)時に、既知のLive対応モデルのリストを順に試して成功したものを
  保存する。プレビューモデルの改名に自動追従できる。
- **起点**: `GeminiLiveClient.onFailure` → `ConversationActivity.prepare()` のリトライ。
- 難易度: 小

### 13. メーカー別電池最適化への対策文書
- Pixel以外(Xiaomi/OPPO等)はアグレッシブキルでアラームが死ぬ報告が多い分野。
  https://dontkillmyapp.com を参考に、機種別の設定手順をオンボーディングに組み込む。
- 難易度: 小(文書)〜中(機種検知して誘導)

### 14. テストの拡充
- `RingActivity`/`GeminiLiveSession` の状態機械を Robolectric + フェイク
  (`GeminiLiveClient` をインターフェース化してモック)でテストする。
  現状の単体テストは純粋関数のみ(NFR-8の最低ライン)。
- 難易度: 中

### 15. モードC: OpenAI Realtime API プロバイダ (FR-40)
- `conversation/openai/` を追加し、ChatGPT課金ユーザー向けの選択肢に。
  手順は development.md §4「会話プロバイダを追加する」参照。
- 難易度: 中

### 16. Play Store / F-Droid 公開
- 署名鍵の管理(リポジトリに入れない・CI署名はGitHub Secrets)、プライバシーポリシー
  ページ(データは端末内のみ+Google APIへの音声送信の明記)、ターゲットAPI要件の追従。
  requirements.md §3.3 の通り現状はGitHub Releases配布で十分なので、需要が出たら。
- 難易度: 中(作業は少ないが運用が増える)

### 17. UI言語の英語対応 (FR-52 P3)
- strings.xml 整理(現状は画面内に日本語直書きが多い)+ values-en。
  アプリ自体を英語UIにすると学習没入感も上がる。
- 難易度: 小〜中

### 18. 無料枠の利用量目安表示
- Gemini APIの無料枠に対して「今月どれくらい使ったか」の概算(セッション時間から推定)
  を設定画面に表示。正確な課金情報はAPIで取れないため、あくまで目安。
- 難易度: 小

---

## 着手時の作法

1. 対象項目の番号でブランチを切る(例: `feat/3-hard-mode`)
2. 要件に影響する変更は `requirements.md` にFRを追記してから実装
3. DB変更は destructive migration 禁止(development.md §4)
4. `alarm/` は `conversation/` に依存させない(NFR-1)
5. 完了したら本ファイルの項目を CHANGELOG.md に移す
