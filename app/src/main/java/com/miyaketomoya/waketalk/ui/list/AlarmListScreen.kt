package com.miyaketomoya.waketalk.ui.list

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.miyaketomoya.waketalk.AppContainer
import com.miyaketomoya.waketalk.data.Alarm
import com.miyaketomoya.waketalk.data.ConversationTrigger
import com.miyaketomoya.waketalk.util.Permissions
import kotlinx.coroutines.launch
import java.util.Locale

/** S1: アラーム一覧 (要件 §6.1) */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlarmListScreen(
    container: AppContainer,
    onAdd: () -> Unit,
    onEdit: (Long) -> Unit,
    onSettings: () -> Unit,
) {
    val alarms by container.alarmRepository.observeAll().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    // 権限状態は復帰のたびに再チェック (FR-51)
    var permissionRefresh by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        permissionRefresh++
        onPauseOrDispose { }
    }
    val missingPermissions = remember(permissionRefresh) { Permissions.missing(context) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Wake Talk") },
                actions = {
                    IconButton(onClick = onSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = "設定")
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onAdd) {
                Icon(Icons.Filled.Add, contentDescription = "アラームを追加")
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (missingPermissions.isNotEmpty()) {
                Card(
                    Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    ),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            "アラームに必要な権限が不足しています",
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            missingPermissions.joinToString("、") { it.title },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        TextButton(onClick = onSettings) { Text("設定を開く") }
                    }
                }
            }
            if (alarms.isEmpty()) {
                Column(
                    Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text("アラームがありません", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "「+」から最初のアラームを作成しましょう",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        horizontal = 16.dp, vertical = 8.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(alarms, key = { it.id }) { alarm ->
                        AlarmCard(
                            alarm = alarm,
                            onClick = { onEdit(alarm.id) },
                            onToggle = { enabled ->
                                scope.launch {
                                    container.alarmRepository.setEnabled(alarm.id, enabled)
                                }
                            },
                            onDelete = {
                                scope.launch {
                                    container.alarmRepository.delete(alarm)
                                    val result = snackbarHostState.showSnackbar(
                                        message = "アラームを削除しました",
                                        actionLabel = "元に戻す",
                                    )
                                    if (result == SnackbarResult.ActionPerformed) {
                                        container.alarmRepository.save(alarm.copy(id = 0))
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AlarmCard(
    alarm: Alarm,
    onClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        String.format(Locale.US, "%d:%02d", alarm.hour, alarm.minute),
                        fontSize = 40.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    if (alarm.conversationTrigger != ConversationTrigger.OFF) {
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            Icons.AutoMirrored.Filled.Chat,
                            contentDescription = "英会話あり",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                Text(
                    daysLabel(alarm.daysOfWeek) +
                        if (alarm.label.isNotBlank()) " ・ ${alarm.label}" else "",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, contentDescription = "削除")
            }
            Switch(checked = alarm.enabled, onCheckedChange = onToggle)
        }
    }
    Spacer(Modifier.height(0.dp))
}

internal fun daysLabel(mask: Int): String = when (mask) {
    0 -> "1回のみ"
    0b1111111 -> "毎日"
    0b0011111 -> "平日"
    0b1100000 -> "週末"
    else -> {
        val names = listOf("月", "火", "水", "木", "金", "土", "日")
        names.filterIndexed { i, _ -> mask and (1 shl i) != 0 }.joinToString("")
    }
}
