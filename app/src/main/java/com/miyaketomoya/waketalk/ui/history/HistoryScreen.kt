package com.miyaketomoya.waketalk.ui.history

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.miyaketomoya.waketalk.AppContainer
import com.miyaketomoya.waketalk.data.StreakCalculator
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 会話履歴と連続日数 (FR-38) */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    container: AppContainer,
    onBack: () -> Unit,
) {
    val logs by container.conversationLogDao.observeAll().collectAsState(initial = emptyList())
    val streak = remember(logs) {
        StreakCalculator.streak(
            logs.map { StreakCalculator.toLocalDate(it.startedAt) }.toSet(),
            LocalDate.now(),
        )
    }
    val formatter = remember {
        DateTimeFormatter.ofPattern("M/d(E) HH:mm", Locale.JAPANESE)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("会話履歴") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "戻る")
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Text(
                if (streak > 0) "🔥 連続 $streak 日" else "まだ記録がありません",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(16.dp),
            )
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(logs, key = { it.id }) { log ->
                    var expanded by remember(log.id) { mutableStateOf(false) }
                    Card(
                        Modifier
                            .fillMaxWidth()
                            .clickable(enabled = log.transcript.isNotBlank()) {
                                expanded = !expanded
                            }
                    ) {
                        Column {
                            Row(
                                Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        java.time.Instant.ofEpochMilli(log.startedAt)
                                            .atZone(ZoneId.systemDefault())
                                            .format(formatter),
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        log.topicName +
                                            if (log.transcript.isNotBlank()) {
                                                if (expanded) " ▲" else " ▼ タップで会話を表示"
                                            } else "",
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        String.format(
                                            Locale.US, "%d:%02d",
                                            log.durationSec / 60, log.durationSec % 60
                                        ),
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        if (log.completed) "完了" else "早期終了",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (log.completed) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outline,
                                    )
                                }
                            }
                            if (expanded) {
                                // 会話全文 (FR-41)
                                Text(
                                    log.transcript,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(
                                        start = 16.dp, end = 16.dp, bottom = 16.dp
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
