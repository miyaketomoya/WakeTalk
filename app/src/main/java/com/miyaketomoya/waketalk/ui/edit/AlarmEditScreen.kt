package com.miyaketomoya.waketalk.ui.edit

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import com.miyaketomoya.waketalk.AppContainer
import com.miyaketomoya.waketalk.conversation.external.ExternalAppLauncher
import com.miyaketomoya.waketalk.conversation.gemini.Topics
import com.miyaketomoya.waketalk.data.Alarm
import com.miyaketomoya.waketalk.data.ConversationTrigger
import com.miyaketomoya.waketalk.data.DayOfWeekMask
import com.miyaketomoya.waketalk.data.ExternalTarget
import com.miyaketomoya.waketalk.data.ProviderMode
import kotlinx.coroutines.launch

/** S2: アラーム編集 (要件 §6.2) */
@Composable
fun AlarmEditScreen(
    container: AppContainer,
    alarmId: Long,
    onClose: () -> Unit,
) {
    var initial by remember {
        mutableStateOf<Alarm?>(if (alarmId < 0) Alarm() else null)
    }
    LaunchedEffect(alarmId) {
        if (alarmId >= 0) {
            initial = container.alarmRepository.get(alarmId) ?: Alarm()
        }
    }
    val scope = rememberCoroutineScope()

    initial?.let { alarm ->
        EditorContent(
            initial = alarm,
            isNew = alarmId < 0,
            onSave = { edited ->
                scope.launch {
                    container.alarmRepository.save(edited)
                    onClose()
                }
            },
            onDelete = {
                scope.launch {
                    container.alarmRepository.delete(alarm)
                    onClose()
                }
            },
            onBack = onClose,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditorContent(
    initial: Alarm,
    isNew: Boolean,
    onSave: (Alarm) -> Unit,
    onDelete: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var draft by remember { mutableStateOf(initial) }
    val timeState = rememberTimePickerState(
        initialHour = initial.hour,
        initialMinute = initial.minute,
        is24Hour = true,
    )

    // モードB選択時にマイク権限を先に取っておく (鳴動時に慌てないため)
    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* 結果は鳴動時に再チェックされる */ }

    val ringtoneLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val uri = IntentCompat.getParcelableExtra(
                result.data!!,
                RingtoneManager.EXTRA_RINGTONE_PICKED_URI,
                Uri::class.java,
            )
            draft = draft.copy(soundUri = uri?.toString())
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (isNew) "アラームを作成" else "アラームを編集") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "戻る")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            // 時刻
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                TimePicker(state = timeState)
            }

            // 曜日 (FR-2)
            SectionTitle("繰り返し")
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val names = listOf("月", "火", "水", "木", "金", "土", "日")
                names.forEachIndexed { index, name ->
                    val iso = index + 1
                    FilterChip(
                        selected = DayOfWeekMask.contains(draft.daysOfWeek, iso),
                        onClick = {
                            draft = draft.copy(
                                daysOfWeek = DayOfWeekMask.toggle(draft.daysOfWeek, iso)
                            )
                        },
                        label = { Text(name) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            if (draft.daysOfWeek == 0) {
                Text("繰り返しなし (1回のみ)", style = MaterialTheme.typography.bodySmall)
            }

            // ラベル
            SectionTitle("ラベル")
            OutlinedTextField(
                value = draft.label,
                onValueChange = { draft = draft.copy(label = it) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("例: 朝の英会話") },
            )

            // 音 (FR-3)
            SectionTitle("アラーム音")
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    soundTitle(draft.soundUri),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyLarge,
                )
                TextButton(onClick = {
                    val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                        .putExtra(
                            RingtoneManager.EXTRA_RINGTONE_TYPE,
                            RingtoneManager.TYPE_ALARM
                        )
                        .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                        .putExtra(
                            RingtoneManager.EXTRA_RINGTONE_EXISTING_URI,
                            draft.soundUri?.let(Uri::parse)
                        )
                    runCatching { ringtoneLauncher.launch(intent) }
                }) { Text("変更") }
            }
            LabeledSwitch(
                label = "音量フェードイン (${draft.fadeInSec}秒)",
                checked = draft.fadeInSec > 0,
                onCheckedChange = { draft = draft.copy(fadeInSec = if (it) 30 else 0) },
            )

            // スヌーズ (FR-7)
            SectionTitle("スヌーズ")
            SliderRow(
                label = "間隔: ${draft.snoozeIntervalMin}分",
                value = draft.snoozeIntervalMin.toFloat(),
                range = 1f..30f,
                steps = 28,
                onChange = { draft = draft.copy(snoozeIntervalMin = it.toInt()) },
            )
            SliderRow(
                label = if (draft.snoozeMaxCount == 0) "スヌーズなし"
                else "最大回数: ${draft.snoozeMaxCount}回",
                value = draft.snoozeMaxCount.toFloat(),
                range = 0f..10f,
                steps = 9,
                onChange = { draft = draft.copy(snoozeMaxCount = it.toInt()) },
            )

            HorizontalDivider(Modifier.padding(vertical = 16.dp))

            // 英会話 (FR-20〜23)
            Text("英会話", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            SectionTitle("開始タイミング")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                val options = listOf(
                    ConversationTrigger.OFF to "オフ",
                    ConversationTrigger.IMMEDIATE to "解除後すぐ",
                    ConversationTrigger.COUNTDOWN to "カウントダウン",
                )
                options.forEachIndexed { index, (trigger, name) ->
                    SegmentedButton(
                        selected = draft.conversationTrigger == trigger,
                        onClick = { draft = draft.copy(conversationTrigger = trigger) },
                        shape = SegmentedButtonDefaults.itemShape(index, options.size),
                    ) { Text(name) }
                }
            }

            if (draft.conversationTrigger == ConversationTrigger.COUNTDOWN) {
                SliderRow(
                    label = "カウントダウン: ${draft.countdownSec}秒",
                    value = draft.countdownSec.toFloat(),
                    range = 5f..300f,
                    steps = 58,
                    onChange = { draft = draft.copy(countdownSec = (it / 5).toInt() * 5) },
                )
            }

            if (draft.conversationTrigger != ConversationTrigger.OFF) {
                LabeledSwitch(
                    label = "「今日はスキップ」を許可 (長押し3秒)",
                    checked = draft.skipEnabled,
                    onCheckedChange = { draft = draft.copy(skipEnabled = it) },
                )

                SectionTitle("会話の方法")
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    val modes = listOf(
                        ProviderMode.IN_APP_API to "アプリ内英会話",
                        ProviderMode.EXTERNAL_APP to "外部アプリ",
                    )
                    modes.forEachIndexed { index, (mode, name) ->
                        SegmentedButton(
                            selected = draft.providerMode == mode,
                            onClick = {
                                draft = draft.copy(providerMode = mode)
                                if (mode == ProviderMode.IN_APP_API) {
                                    micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            },
                            shape = SegmentedButtonDefaults.itemShape(index, modes.size),
                        ) { Text(name) }
                    }
                }

                if (draft.providerMode == ProviderMode.IN_APP_API) {
                    InAppConversationOptions(
                        draft = draft,
                        onChange = { draft = it },
                    )
                } else {
                    ExternalTargetOptions(
                        draft = draft,
                        onChange = { draft = it },
                    )
                }
            }

            Spacer(Modifier.height(24.dp))
            Button(
                onClick = {
                    onSave(draft.copy(hour = timeState.hour, minute = timeState.minute))
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("保存") }

            if (!isNew) {
                TextButton(
                    onClick = onDelete,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("このアラームを削除", color = MaterialTheme.colorScheme.error) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** モードB: トピック・目標時間 (FR-33〜36) */
@Composable
private fun InAppConversationOptions(
    draft: Alarm,
    onChange: (Alarm) -> Unit,
) {
    SectionTitle("トピック")
    val choices = buildList {
        addAll(Topics.PRESETS.map { it.name })
        add(Topics.RANDOM)
        add(Topics.CUSTOM)
    }
    choices.forEach { name ->
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(
                selected = draft.topicName == name,
                onClick = {
                    val prompt = when (name) {
                        Topics.RANDOM -> ""
                        Topics.CUSTOM -> if (draft.topicName == Topics.CUSTOM) draft.topicPrompt else ""
                        else -> Topics.PRESETS.first { it.name == name }.prompt
                    }
                    onChange(draft.copy(topicName = name, topicPrompt = prompt))
                },
            )
            Text(name, style = MaterialTheme.typography.bodyLarge)
        }
    }
    if (draft.topicName == Topics.CUSTOM) {
        OutlinedTextField(
            value = draft.topicPrompt,
            onValueChange = { onChange(draft.copy(topicPrompt = it)) },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("例: Talk about the news I care about: AI and technology.") },
            supportingText = { Text("AIへの指示 (英語推奨)。会話のテーマとして使われます") },
        )
    }

    SliderRow(
        label = "目標時間: ${draft.targetDurationMin}分",
        value = draft.targetDurationMin.toFloat(),
        range = 1f..15f,
        steps = 13,
        onChange = { onChange(draft.copy(targetDurationMin = it.toInt())) },
    )
    Text(
        "※ アプリ内英会話にはGemini APIキーが必要です (設定画面から登録)。ロック解除なしで会話できます。",
        style = MaterialTheme.typography.bodySmall,
    )
}

/** モードA: 起動先アプリ (FR-22) */
@Composable
private fun ExternalTargetOptions(
    draft: Alarm,
    onChange: (Alarm) -> Unit,
) {
    val context = LocalContext.current
    SectionTitle("起動するアプリ")
    val targets = listOf(
        ExternalTarget.GEMINI_ASSISTANT to "Gemini (アシスタント起動)",
        ExternalTarget.GEMINI_APP to "Gemini (アプリを開く)",
        ExternalTarget.CHATGPT_APP to "ChatGPT (アプリを開く)",
    )
    targets.forEach { (target, name) ->
        val available = remember(target) {
            ExternalAppLauncher.isAvailable(context, target)
        }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(
                selected = draft.externalTarget == target,
                onClick = { onChange(draft.copy(externalTarget = target)) },
                enabled = available,
            )
            Column {
                Text(
                    name,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (available) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.outline,
                )
                if (!available) {
                    Text(
                        "利用できません (未インストール)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline,
                    )
                }
            }
        }
    }
    Text(
        "※ 外部アプリでは1問1答で会話が終わる制約があります (実機検証済み)。" +
            "継続会話は「アプリ内英会話」を使ってください。",
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
    )
}

@Composable
private fun LabeledSwitch(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onChange: (Float) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Slider(value = value, onValueChange = onChange, valueRange = range, steps = steps)
    }
}

@Composable
private fun soundTitle(soundUri: String?): String {
    if (soundUri == null) return "既定のアラーム音"
    val context = LocalContext.current
    return remember(soundUri) {
        runCatching {
            RingtoneManager.getRingtone(context, Uri.parse(soundUri))?.getTitle(context)
        }.getOrNull() ?: "カスタム"
    }
}
