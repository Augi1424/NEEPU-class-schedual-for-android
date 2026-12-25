package com.augi.schedule.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.augi.schedule.KebiaoApp
import com.augi.schedule.notify.PomodoroStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 底部导航 Tab 索引统一定义，通知 PendingIntent 跳转也引用同一组常量，避免增删 Tab 后索引错位。 */
object MainTabs {
    const val TIMETABLE = 0
    const val SCHEDULE = 1
    const val POMODORO = 2
    const val TODO = 3
    const val GPA = 4
    const val SETTINGS = 5
    const val COUNT = 6
}

/** 番茄钟导航图标：标准秒表造型（顶部按钮 + 圆表盘 + 指针），纯矢量绘制不依赖扩展图标库。 */
@Composable
private fun PomodoroTabIcon() {
    val tint = LocalContentColor.current
    Canvas(modifier = Modifier.size(24.dp)) {
        val strokePx = 2.dp.toPx()
        val cx = size.width / 2f
        val cy = size.height / 2f + 1.2.dp.toPx()
        val radius = 8.2.dp.toPx()
        drawCircle(color = tint, radius = radius, center = Offset(cx, cy), style = Stroke(width = strokePx))
        drawLine(
            color = tint,
            start = Offset(cx, cy),
            end = Offset(cx, cy - radius * 0.58f),
            strokeWidth = strokePx,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(cx - 3.dp.toPx(), cy - radius - 1.2.dp.toPx()),
            end = Offset(cx + 3.dp.toPx(), cy - radius - 1.2.dp.toPx()),
            strokeWidth = strokePx,
            cap = StrokeCap.Round
        )
    }
}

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

    var selectedTab by rememberSaveable { mutableIntStateOf(MainTabs.TIMETABLE) }

    LaunchedEffect(Unit) {
        vm.messages.collect { snackbarHostState.showSnackbar(it) }
    }

    // 全局番茄钟前台兜底：无论当前停留在哪个底部标签，App 在前台时到点都及时推进到下一阶段并发系统通知
    LaunchedEffect(Unit) {
        while (true) {
            val now = System.currentTimeMillis()
            val st = PomodoroStore.state(context)
            if (st.isRunning && st.remainingMs(now) <= 0L) {
                PomodoroStore.advanceIfDueInForeground(context, now)
            }
            delay(500)
        }
    }

    // 处理点击系统通知跳转对应页面（番茄钟通知直接切到底部「番茄钟」标签）
    LaunchedEffect(pendingOpenTab, pendingOpenPomodoro) {
        if (pendingOpenTab != null || pendingOpenPomodoro) {
            if (pendingOpenTab != null) selectedTab = pendingOpenTab.coerceIn(0, MainTabs.COUNT - 1)
            if (pendingOpenPomodoro) selectedTab = MainTabs.POMODORO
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

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(
                        selected = selectedTab == MainTabs.TIMETABLE,
                        onClick = { selectedTab = MainTabs.TIMETABLE },
                        icon = { Icon(Icons.Default.DateRange, contentDescription = null) },
                        label = { Text("课表", fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Clip) }
                    )
                    NavigationBarItem(
                        selected = selectedTab == MainTabs.SCHEDULE,
                        onClick = { selectedTab = MainTabs.SCHEDULE },
                        icon = { Icon(Icons.Default.List, contentDescription = null) },
                        label = { Text("日程", fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Clip) }
                    )
                    NavigationBarItem(
                        selected = selectedTab == MainTabs.POMODORO,
                        onClick = { selectedTab = MainTabs.POMODORO },
                        icon = { PomodoroTabIcon() },
                        label = { Text("番茄钟", fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Clip) }
                    )
                    NavigationBarItem(
                        selected = selectedTab == MainTabs.TODO,
                        onClick = { selectedTab = MainTabs.TODO },
                        icon = { Icon(Icons.Default.Check, contentDescription = null) },
                        label = { Text("待办", fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Clip) }
                    )
                    NavigationBarItem(
                        selected = selectedTab == MainTabs.GPA,
                        onClick = { selectedTab = MainTabs.GPA },
                        icon = { Icon(Icons.Default.Star, contentDescription = null) },
                        label = { Text("绩点", fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Clip) }
                    )
                    NavigationBarItem(
                        selected = selectedTab == MainTabs.SETTINGS,
                        onClick = { selectedTab = MainTabs.SETTINGS },
                        icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                        label = { Text("我的", fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Clip) }
                    )
                }
            }
        ) { innerPadding ->
            val bodyModifier = Modifier.fillMaxSize().padding(innerPadding)
            when (selectedTab) {
                MainTabs.TIMETABLE -> TimetableScreen(vm, launchSchedulePicker, launchPlanPicker, triggerExport, bodyModifier)
                MainTabs.SCHEDULE -> ScheduleScreen(vm, bodyModifier)
                MainTabs.POMODORO -> PomodoroScreen(vm, bodyModifier)
                MainTabs.TODO -> TodoScreen(vm, bodyModifier)
                MainTabs.GPA -> GpaScreen(vm, bodyModifier)
                else -> SettingsScreen(vm, launchSchedulePicker, launchPlanPicker, triggerExport, bodyModifier)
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
