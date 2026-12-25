package com.augi.schedule

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.augi.schedule.notify.NotificationHelper
import com.augi.schedule.ui.MainApp
import com.augi.schedule.ui.theme.KebiaoTheme

class MainActivity : ComponentActivity() {
    private val pendingOpenTab = mutableStateOf<Int?>(null)
    private val pendingOpenSubTab = mutableStateOf<Int?>(null)
    private val pendingOpenPomodoro = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NotificationHelper.createChannels(this)
        handleLaunchIntent(intent)

        enableEdgeToEdge()
        setContent {
            val app = application as KebiaoApp
            val themeMode by app.settingsStore.themeMode.collectAsStateWithLifecycle()
            val dark = when (themeMode) {
                "LIGHT" -> false
                "DARK" -> true
                else -> isSystemInDarkTheme()
            }
            KebiaoTheme(darkTheme = dark) {
                SystemBarAppearance(dark)
                MainApp(
                    pendingOpenTab = pendingOpenTab.value,
                    pendingOpenSubTab = pendingOpenSubTab.value,
                    pendingOpenPomodoro = pendingOpenPomodoro.value,
                    onConsumedPendingNav = {
                        pendingOpenTab.value = null
                        pendingOpenSubTab.value = null
                        pendingOpenPomodoro.value = false
                        intent?.removeExtra(NotificationHelper.EXTRA_OPEN_TAB)
                        intent?.removeExtra(NotificationHelper.EXTRA_OPEN_PLAN_SUB_TAB)
                        intent?.removeExtra(NotificationHelper.EXTRA_OPEN_POMODORO)
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLaunchIntent(intent)
    }

    private fun handleLaunchIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.hasExtra(NotificationHelper.EXTRA_OPEN_TAB)) {
            pendingOpenTab.value = intent.getIntExtra(NotificationHelper.EXTRA_OPEN_TAB, 0)
        }
        if (intent.hasExtra(NotificationHelper.EXTRA_OPEN_PLAN_SUB_TAB)) {
            pendingOpenSubTab.value = intent.getIntExtra(NotificationHelper.EXTRA_OPEN_PLAN_SUB_TAB, 0)
        } else {
            pendingOpenSubTab.value = null
        }
        if (intent.getBooleanExtra(NotificationHelper.EXTRA_OPEN_POMODORO, false)) {
            pendingOpenPomodoro.value = true
        }
    }
}

/** 手动切亮/暗色时同步调整状态栏与导航栏图标深浅，避免浅色背景配白图标看不清。 */
@Composable
private fun SystemBarAppearance(dark: Boolean) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
    }
}
