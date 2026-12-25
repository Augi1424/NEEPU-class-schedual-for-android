package com.augi.schedule.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.augi.schedule.domain.PomodoroLogic
import com.augi.schedule.notify.PomodoroState
import com.augi.schedule.notify.PomodoroStore
import kotlinx.coroutines.delay

/**
 * 番茄钟页面：可自定义时长，初始默认 25 分钟；到点通过系统通知提醒。
 * 不做正计时器与通用倒计时器（手机自带计时器已有）。
 */
@Composable
fun PomodoroScreen(
    vm: MainViewModel,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var state by remember { mutableStateOf(PomodoroStore.state(context)) }
    var inputMinutes by remember { mutableStateOf(state.defaultMinutes.toString()) }

    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            val before = PomodoroStore.state(context)
            if (before.isRunning && before.remainingMs(nowMs) <= 0L) {
                PomodoroStore.completeIfDueInForeground(context, nowMs)
            }
            state = PomodoroStore.state(context)
            delay(250)
        }
    }

    // 状态回到空闲时（例如结束本轮），让输入框同步显示当前记住的默认时长
    LaunchedEffect(state.status) {
        if (state.status == PomodoroStore.STATUS_IDLE) {
            inputMinutes = state.defaultMinutes.toString()
        }
    }

    val requestNotif = rememberNotificationPermissionRequester { granted ->
        if (!granted) vm.emitMessage("未授予通知权限，后台可能收不到番茄钟提醒；可在「我的 → 提醒权限设置」中开启")
    }

    val idlePreviewMinutes = PomodoroLogic.parseMinutesInput(inputMinutes)
    val displayRemainingMs = when (state.status) {
        PomodoroStore.STATUS_RUNNING -> state.remainingMs(nowMs)
        PomodoroStore.STATUS_PAUSED -> state.pausedRemainingMs.coerceAtLeast(0L)
        else -> (idlePreviewMinutes ?: PomodoroLogic.DEFAULT_MINUTES) * 60_000L
    }
    val displayTotalMs = when (state.status) {
        PomodoroStore.STATUS_IDLE -> (idlePreviewMinutes ?: PomodoroLogic.DEFAULT_MINUTES) * 60_000L
        else -> state.totalDurationMs.coerceAtLeast(1L)
    }
    val progress = if (state.status == PomodoroStore.STATUS_IDLE) 0f else PomodoroLogic.progress(displayTotalMs, displayRemainingMs)

    val primaryColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.surfaceVariant

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.Default.ArrowBack, contentDescription = "返回（计时在后台继续）")
            }
            Text("番茄钟", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (state.isRunning || state.isPaused) {
                Text(
                    "后台计时中",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(end = 8.dp)
                )
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (state.lastCompletedAtMs > 0L && state.status == PomodoroStore.STATUS_IDLE) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Text(
                        "上一轮 ${state.lastCompletedDurationMin} 分钟专注已完成，休息一下吧",
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }

            Spacer(Modifier.height(4.dp))

            // 圆环进度 + 中央大字时间
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(248.dp)) {
                Canvas(modifier = Modifier.size(232.dp)) {
                    val stroke = Stroke(width = 14.dp.toPx(), cap = StrokeCap.Round)
                    val diameter = size.minDimension - stroke.width
                    val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
                    val arcSize = Size(diameter, diameter)
                    drawArc(
                        color = trackColor,
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = stroke
                    )
                    if (progress > 0f) {
                        drawArc(
                            color = primaryColor,
                            startAngle = -90f,
                            sweepAngle = 360f * progress,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = stroke
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        PomodoroLogic.formatRemaining(displayRemainingMs),
                        fontSize = 50.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        when (state.status) {
                            PomodoroStore.STATUS_RUNNING -> "专注中 · 共 ${state.durationMinutes} 分钟"
                            PomodoroStore.STATUS_PAUSED -> "已暂停 · 共 ${state.durationMinutes} 分钟"
                            else -> "准备开始 · 默认 ${state.defaultMinutes} 分钟"
                        },
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (state.status == PomodoroStore.STATUS_IDLE) {
                Text("设置本次番茄钟时长（分钟）", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = inputMinutes,
                        onValueChange = { inputMinutes = it.filter { ch -> ch.isDigit() }.take(3) },
                        label = { Text("分钟数（1～240）", fontSize = 11.sp) },
                        singleLine = true,
                        isError = inputMinutes.isNotEmpty() && idlePreviewMinutes == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        inputMinutes = PomodoroLogic.DEFAULT_MINUTES.toString()
                    }) { Text("默认 ${PomodoroLogic.DEFAULT_MINUTES} 分钟", fontSize = 12.sp) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(15, 25, 30, 45, 60).forEach { m ->
                        FilterChip(
                            selected = idlePreviewMinutes == m,
                            onClick = { inputMinutes = m.toString() },
                            label = { Text("${m}分", fontSize = 11.sp) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                if (inputMinutes.isNotEmpty() && idlePreviewMinutes == null) {
                    Text("请输入 ${PomodoroLogic.MIN_MINUTES}～${PomodoroLogic.MAX_MINUTES} 之间的整数分钟", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
                Spacer(Modifier.height(4.dp))
                Button(
                    enabled = idlePreviewMinutes != null,
                    onClick = {
                        requestNotif()
                        vm.startPomodoro(inputMinutes)
                        state = PomodoroStore.state(context)
                    },
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) { Text("开始番茄钟", fontSize = 17.sp, fontWeight = FontWeight.Bold) }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            vm.resetPomodoro(false)
                            state = PomodoroStore.state(context)
                        },
                        modifier = Modifier.weight(1f).height(50.dp)
                    ) { Text("结束本轮", fontSize = 15.sp) }

                    Button(
                        onClick = {
                            if (state.isRunning) vm.pausePomodoro() else {
                                requestNotif()
                                vm.resumePomodoro()
                            }
                            state = PomodoroStore.state(context)
                        },
                        modifier = Modifier.weight(1f).height(50.dp)
                    ) { Text(if (state.isRunning) "暂停" else "继续专注", fontSize = 15.sp) }
                }
                Text(
                    "切到后台、息屏或关闭本页计时都不会停，到点会发系统通知。",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            HorizontalDivider(modifier = Modifier.padding(top = 4.dp))
            Text(
                "说明：初始默认值为 ${PomodoroLogic.DEFAULT_MINUTES} 分钟；你设定的新时长会记为下次默认时长，也可点「默认 25 分钟」随时恢复。正计时和通用倒计时功能本 App 不做（手机自带计时器已具备）。",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 17.sp
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}
