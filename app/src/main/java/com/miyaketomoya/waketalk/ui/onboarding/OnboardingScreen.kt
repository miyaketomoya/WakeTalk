package com.miyaketomoya.waketalk.ui.onboarding

import android.Manifest
import android.os.Build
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.miyaketomoya.waketalk.util.Permissions

/** S0: オンボーディング (FR-50) */
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        refresh++
        onPauseOrDispose { }
    }
    val items = remember(refresh) { Permissions.check(context) }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refresh++ }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
    ) {
        Spacer(Modifier.height(32.dp))
        Text("Wake Talk", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            "目覚ましを止めると英会話が始まる、朝専用の英語学習アラームです。" +
                "確実にアラームを鳴らすため、以下の権限を許可してください。",
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(24.dp))

        items.forEach { item ->
            Card(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Row(
                    Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(item.title, fontWeight = FontWeight.Bold)
                        Text(item.description, style = MaterialTheme.typography.bodyMedium)
                    }
                    Spacer(Modifier.width(8.dp))
                    if (item.granted) {
                        Icon(
                            Icons.Filled.CheckCircle,
                            contentDescription = "許可済み",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    } else {
                        TextButton(onClick = {
                            if (item.id == Permissions.ID_NOTIFICATIONS &&
                                Build.VERSION.SDK_INT >= 33
                            ) {
                                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                item.settingsIntent?.let {
                                    runCatching { context.startActivity(it) }
                                }
                            }
                        }) { Text("許可する") }
                    }
                }
            }
        }

        Card(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            Row(
                Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("電池の最適化を除外 (推奨)", fontWeight = FontWeight.Bold)
                    Text(
                        "一部の端末では、電池最適化によりアラームが遅れることがあります",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                TextButton(onClick = {
                    runCatching {
                        context.startActivity(Permissions.batteryOptimizationSettingsIntent())
                    }
                }) { Text("開く") }
            }
        }

        Spacer(Modifier.height(32.dp))
        Button(
            onClick = onDone,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("はじめる") }
        Spacer(Modifier.height(8.dp))
        Text(
            "権限は後から設定画面でも変更できます。",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        Spacer(Modifier.height(24.dp))
    }
}
