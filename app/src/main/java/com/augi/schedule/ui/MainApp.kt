package com.augi.schedule.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.augi.schedule.KebiaoApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun MainApp(
    pendingOpenTab: Int? = null,
    pendingOpenPomodoro: Boolean = false,
    onConsumedPendingNav: () -> Unit = {}
) {
    val context = LocalContext.current
    val app = context.applicationContext as KebiaoApp
    val vm: MainViewModel = viewModel(factory = MainViewModel.factory(app))
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        vm.messages.collect { snackbarHostState.showSnackbar(it) }
    }

    // 处理点击系统通知跳转对应页面 / 打开番茄钟
    LaunchedEffect(pendingOpenTab, pendingOpenPomodoro) {
        if (pendingOpenTab != null || pendingOpenPomodoro) {
            if (pendingOpenTab != null) selectedTab = pendingOpenTab.coerceIn(0, 4)
            if (pendingOpenPomodoro) vm.showPomodoroScreen.value = true
            onConsumedPendingNav()
        }
    }

    // 每次 App 回到前台自动重新同步提醒闹钟：用户在系统设置开完通知/精确闹钟权限返回后立即生效
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, vm) {
        val observer = object : DefaultLifecycleObserver {
            override fun onResume(owner: LifecycleOwner) {
                vm.onAppForeground()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val schedulePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.startScheduleImport(context, uri)
    }
    val planPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.startPlanImport(context, uri)
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val text = vm.buildExportCsvText()
                    withContext(Dispatchers.IO) {
                        val out = context.contentResolver.openOutputStream(uri, "wt")
                            ?: throw IllegalStateException("无法写入目标文件")
                        out.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                    }
                    vm.emitMessage("已导出 UTF-8 CSV（带 BOM，可直接用 Excel 打开或重新导入 App）")
                } catch (e: Exception) {
                    vm.emitMessage("导出 CSV 失败：${e.message}")
                }
            }
        }
    }

    val launchSchedulePicker = { schedulePicker.launch(arrayOf("*/*")) }
    val launchPlanPicker = { planPicker.launch(arrayOf("*/*")) }
    val triggerExport = {
        val sem = vm.activeSemester.value
        if (sem == null) vm.emitMessage("当前没有可导出的学期，请先导入课表") else exportLauncher.launch("${sem.termCode}_课表.csv")
    }

    val preview by vm.importPreview.collectAsStateWithLifecycle()
    val loading by vm.importLoading.collectAsStateWithLifecycle()
    val showPomodoro by vm.showPomodoroScreen.collectAsStateWithLifecycle()

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        icon = { Icon(Icons.Default.DateRange, contentDescription = null) },
                        label = { Text("课表") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        icon = { Icon(Icons.Default.List, contentDescription = null) },
                        label = { Text("日程") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        icon = { Icon(Icons.Default.Check, contentDescription = null) },
                        label = { Text("待办") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 3,
                        onClick = { selectedTab = 3 },
                        icon = { Icon(Icons.Default.Star, contentDescription = null) },
                        label = { Text("绩点") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 4,
                        onClick = { selectedTab = 4 },
                        icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                        label = { Text("我的") }
                    )
                }
            }
        ) { innerPadding ->
            val bodyModifier = Modifier.fillMaxSize().padding(innerPadding)
            when (selectedTab) {
                0 -> TimetableScreen(vm, launchSchedulePicker, launchPlanPicker, triggerExport, bodyModifier)
                1 -> ScheduleScreen(vm, bodyModifier)
                2 -> TodoScreen(vm, bodyModifier)
                3 -> GpaScreen(vm, bodyModifier)
                else -> SettingsScreen(vm, launchSchedulePicker, launchPlanPicker, triggerExport, bodyModifier)
            }
        }

        // 全屏番茄钟覆盖层：关闭页面或按返回键后计时仍在后台继续
        if (showPomodoro) {
            BackHandler { vm.showPomodoroScreen.value = false }
            Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, shadowElevation = 8.dp) {
                PomodoroScreen(vm, onClose = { vm.showPomodoroScreen.value = false }, modifier = Modifier.fillMaxSize())
            }
        }

        // 全屏导入预览覆盖层（不遮挡后单独跳路由，保证预览状态始终保留在 ViewModel）
        if (preview != null) {
            Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, shadowElevation = 8.dp) {
                ImportPreviewHost(vm, Modifier.fillMaxSize())
            }
        }

        loading?.let { label ->
            Dialog(
                onDismissRequest = {},
                properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)
            ) {
                Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
                    Row(Modifier.padding(24.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
                        Spacer(Modifier.width(16.dp))
                        Text(label)
                    }
                }
            }
        }
    }
}
