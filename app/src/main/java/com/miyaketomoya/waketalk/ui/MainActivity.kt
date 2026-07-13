package com.miyaketomoya.waketalk.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.miyaketomoya.waketalk.AppContainer
import com.miyaketomoya.waketalk.appContainer
import com.miyaketomoya.waketalk.ui.edit.AlarmEditScreen
import com.miyaketomoya.waketalk.ui.history.HistoryScreen
import com.miyaketomoya.waketalk.ui.list.AlarmListScreen
import com.miyaketomoya.waketalk.ui.onboarding.OnboardingScreen
import com.miyaketomoya.waketalk.ui.settings.SettingsScreen
import com.miyaketomoya.waketalk.ui.theme.WakeTalkTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            WakeTalkTheme {
                Surface(Modifier.fillMaxSize()) {
                    AppRoot(appContainer)
                }
            }
        }
    }
}

@Composable
private fun AppRoot(container: AppContainer) {
    val onboardingDone by container.settingsRepository.onboardingDone
        .collectAsState(initial = null)
    val scope = rememberCoroutineScope()

    when (onboardingDone) {
        null -> Unit // DataStore 読込中
        false -> OnboardingScreen(
            onDone = { scope.launch { container.settingsRepository.setOnboardingDone() } }
        )
        true -> {
            val nav = rememberNavController()
            NavHost(navController = nav, startDestination = "list") {
                composable("list") {
                    AlarmListScreen(
                        container = container,
                        onAdd = { nav.navigate("edit/-1") },
                        onEdit = { id -> nav.navigate("edit/$id") },
                        onSettings = { nav.navigate("settings") },
                    )
                }
                composable(
                    "edit/{id}",
                    arguments = listOf(navArgument("id") { type = NavType.LongType }),
                ) { entry ->
                    AlarmEditScreen(
                        container = container,
                        alarmId = entry.arguments?.getLong("id") ?: -1L,
                        onClose = { nav.popBackStack() },
                    )
                }
                composable("settings") {
                    SettingsScreen(
                        container = container,
                        onHistory = { nav.navigate("history") },
                        onBack = { nav.popBackStack() },
                    )
                }
                composable("history") {
                    HistoryScreen(
                        container = container,
                        onBack = { nav.popBackStack() },
                    )
                }
            }
        }
    }
}
