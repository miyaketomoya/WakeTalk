package com.miyaketomoya.waketalk.ui.settings

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.miyaketomoya.waketalk.AppContainer
import com.miyaketomoya.waketalk.conversation.gemini.Topics
import com.miyaketomoya.waketalk.data.EnglishLevel
import com.miyaketomoya.waketalk.ui.conversation.ConversationActivity
import com.miyaketomoya.waketalk.util.Permissions
import kotlinx.coroutines.launch

/** S5: 設定 (要件 §6.5)。APIキー管理 (FR-30)、レベル (FR-35)、権限、会話テスト。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    container: AppContainer,
    onHistory: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        refresh++
        onPauseOrDispose { }
    }
    val permissionItems = remember(refresh) { Permissions.check(context) }

    val hasApiKey by container.apiKeyStore.hasKey.collectAsState(initial = false)
    val proactiveAudio by container.settingsRepository.proactiveAudio
        .collectAsState(initial = true)
    val level by container.settingsRepository.englishLevel
        .collectAsState(initial = EnglishLevel.INTERMEDIATE)
    var apiKeyInput by remember { mutableStateOf("") }
    var modelInput by remember { mutableStateOf<String?>(null) }
    val storedModel by container.settingsRepository.modelName.collectAsState(initial = "")
    LaunchedEffect(storedModel) {
        if (modelInput == null && storedModel.isNotBlank()) modelInput = storedModel
    }
    var customInstructionInput by remember { mutableStateOf<String?>(null) }
    val storedInstruction by container.settingsRepository.customInstruction
        .collectAsState(initial = null)
    LaunchedEffect(storedInstruction) {
        if (customInstructionInput == null && storedInstruction != null) {
            customInstructionInput = storedInstruction
        }
    }

    var pendingTest by remember { mutableStateOf(false) }
    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted && pendingTest) {
            pendingTest = false
            context.startActivity(
                ConversationActivity.intent(context, Topics.RANDOM, "", durationMin = 2)
            )
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("設定") },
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
            // --- アプリ内英会話 (モードB) ---
            Text(
                "アプリ内英会話",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(8.dp))
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Gemini APIキー", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        if (hasApiKey) {
                            Icon(
                                Icons.Filled.CheckCircle,
                                contentDescription = "登録済み",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(" 登録済み", style = MaterialTheme.typography.bodyMedium)
                        } else {
                            Text("未登録", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = apiKeyInput,
                        onValueChange = { apiKeyInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text(if (hasApiKey) "変更する場合のみ入力" else "AIza…") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        supportingText = {
                            Text("aistudio.google.com/apikey で無料作成できます。端末内に暗号化保存され、外部送信はGoogle APIへの接続のみです。")
                        },
                    )
                    Row {
                        Button(
                            onClick = {
                                scope.launch {
                                    container.apiKeyStore.save(apiKeyInput.trim())
                                    apiKeyInput = ""
                                }
                            },
                            enabled = apiKeyInput.isNotBlank(),
                        ) { Text("保存") }
                        Spacer(Modifier.padding(4.dp))
                        if (hasApiKey) {
                            TextButton(onClick = {
                                scope.launch { container.apiKeyStore.clear() }
                            }) { Text("削除", color = MaterialTheme.colorScheme.error) }
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                    Text("英語レベル", fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        val levels = EnglishLevel.entries
                        levels.forEachIndexed { index, l ->
                            SegmentedButton(
                                selected = level == l,
                                onClick = {
                                    scope.launch {
                                        container.settingsRepository.setEnglishLevel(l)
                                    }
                                },
                                shape = SegmentedButtonDefaults.itemShape(index, levels.size),
                            ) { Text(l.label) }
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("スマート応答判定", fontWeight = FontWeight.Bold)
                            Text(
                                "AIが発話の中身から「話し終わり」を判断します (推奨)。" +
                                    "接続エラーになる場合はOFFにしてください",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Switch(
                            checked = proactiveAudio,
                            onCheckedChange = {
                                scope.launch {
                                    container.settingsRepository.setProactiveAudio(it)
                                }
                            },
                        )
                    }

                    Spacer(Modifier.height(16.dp))
                    Text("カスタム指示 (プロンプト追記)", fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = customInstructionInput ?: "",
                        onValueChange = { customInstructionInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3,
                        placeholder = {
                            Text("例: Correct my grammar more strictly. / Use business vocabulary.")
                        },
                        supportingText = {
                            Text("AIへの追加指示 (英語推奨)。書き方の例は docs/prompt-guide.md 参照")
                        },
                    )
                    TextButton(onClick = {
                        scope.launch {
                            container.settingsRepository.setCustomInstruction(
                                customInstructionInput.orEmpty()
                            )
                        }
                    }) { Text("カスタム指示を保存") }

                    Spacer(Modifier.height(16.dp))
                    OutlinedTextField(
                        value = modelInput ?: "",
                        onValueChange = { modelInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("Liveモデル名") },
                        supportingText = {
                            Text("接続エラーになる場合は ai.google.dev/gemini-api/docs/models で最新のLive対応モデル名を確認してください")
                        },
                    )
                    TextButton(onClick = {
                        scope.launch {
                            container.settingsRepository.setModelName(modelInput.orEmpty())
                        }
                    }) { Text("モデル名を保存") }

                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            pendingTest = true
                            micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = hasApiKey,
                    ) { Text("会話テスト (2分・ランダムトピック)") }
                    TextButton(onClick = onHistory, modifier = Modifier.fillMaxWidth()) {
                        Text("会話履歴を見る")
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
            // --- 権限 (FR-51) ---
            Text("権限", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            permissionItems.forEach { item ->
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Row(
                        Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(item.title, fontWeight = FontWeight.Bold)
                            Text(item.description, style = MaterialTheme.typography.bodyMedium)
                        }
                        if (item.granted) {
                            Icon(
                                Icons.Filled.CheckCircle,
                                contentDescription = "許可済み",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        } else {
                            TextButton(onClick = {
                                item.settingsIntent?.let {
                                    runCatching { context.startActivity(it) }
                                }
                            }) { Text("設定") }
                        }
                    }
                }
            }
            Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Row(
                    Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "電池の最適化を除外 (推奨)",
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = {
                        runCatching {
                            context.startActivity(Permissions.batteryOptimizationSettingsIntent())
                        }
                    }) { Text("開く") }
                }
            }

            Spacer(Modifier.height(24.dp))
            Text(
                "このアプリについて",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Wake Talk v0.3.0\n目覚ましを止めると英会話が始まるアラームアプリ。",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}
