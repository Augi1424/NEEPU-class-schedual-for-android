package com.augi.schedule.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.augi.schedule.domain.PomodoroLogic
import com.augi.schedule.notify.PomodoroStore
import kotlinx.coroutines.delay

/**
 * 底部导航独立「番茄钟」标签页：专注 + 休息按设定轮数连续循环，到点自动切换并发系统通知。
 * 可自定义进行轮数、每次专注分钟数、每次休息分钟数，记忆上次设定作为下次初始值。
 */
@Composable
fun PomodoroScreen(
    vm: MainViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var state by remember { mutableStateOf(PomodoroStore.state(context)) }

    var focusInput by remember { mutableStateOf(state.focusMinutes.toString()) }
    var restInput by remember { mutableStateOf(state.restMinutes.toString()) }
    var roundsInput by remember { mutableStateOf(state.totalRounds.toString()) }

    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            // 全局兜底推进在 MainApp 中运行；这里若处于本页且发现已到点也立即兜底一次，保证页面显示零延迟
            PomodoroStore.advanceIfDueInForeground(context, nowMs)
            state = PomodoroStore.state(context)
            delay(250)
        }
    }

    // 回到空闲状态（整组完成、手动结束等）时，输入框同步为当前记住的初始配置
    LaunchedEffect(state.status) {
        if (state.status == PomodoroStore.STATUS_IDLE) {
            focusInput = state.focusMinutes.toString()
            restInput = state.restMinutes.toString()
            roundsInput = state.totalRounds.toString()
        }
    }

    val requestNotif = rememberNotificationPermissionRequester { granted ->
        if (!granted) vm.emitMessage("未授予通知权限，后台可能收不到番茄钟提醒；可在「我的 → 提醒权限设置」中开启")
    }

    val idleFocus = PomodoroLogic.parseMinutesInput(focusInput)
    val idleRest = PomodoroLogic.parseRestMinutesInput(restInput)
    val idleRounds = PomodoroLogic.parseRoundsInput(roundsInput)
    val inputsValid = idleFocus != null && idleRest != null && idleRounds != null

    val isActive = state.status != PomodoroStore.STATUS_IDLE
    val displayRemainingMs = when (state.status) {
        PomodoroStore.STATUS_RUNNING -> state.remainingMs(nowMs)
        PomodoroStore.STATUS_PAUSED -> state.pausedRemainingMs.coerceAtLeast(0L)
        else -> (idleFocus ?: PomodoroLogic.DEFAULT_FOCUS_MINUTES) * 60_000L
    }
    val displayTotalMs = if (isActive) state.totalDurationMs else (idleFocus ?: PomodoroLogic.DEFAULT_FOCUS_MINUTES) * 60_000L
    val progress = if (isActive) PomodoroLogic.progress(displayTotalMs, displayRemainingMs) else 0f

    val primaryColor = MaterialTheme.colorScheme.primary
    val restColor = MaterialTheme.colorScheme.tertiary
    val ringColor = if (isActive && state.isRestPhase) restColor else primaryColor
    val trackColor = MaterialTheme.colorScheme.surfaceVariant

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("番茄钟", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (isActive) {
                Text(
                    if (state.isRunning) "后台计时中" else "已暂停",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(end = 4.dp)
                )
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (state.lastCompletedAtMs > 0L && !isActive) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Text(
                        "上次已完成 ${state.lastCompletedRounds} 轮专注，累计专注 ${state.lastCompletedFocusMin} 分钟",
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }

            // 圆环进度 + 中央大字倒计时（专注主题色、休息第三色区分）
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(236.dp)) {
                Canvas(modifier = Modifier.size(220.dp)) {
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
                            color = ringColor,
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
                    Spacer(Modifier.height(4.dp))
                    Text(
                        when {
                            state.status == PomodoroStore.STATUS_RUNNING && state.isFocusPhase ->
                                "专注中 · 第 ${state.completedFocusRounds + 1} / ${state.totalRounds} 轮"
                            state.status == PomodoroStore.STATUS_RUNNING && state.isRestPhase ->
                                "休息中 · 第 ${state.completedFocusRounds} 轮后休息"
                            state.status == PomodoroStore.STATUS_PAUSED && state.isFocusPhase ->
                                "已暂停 · 第 ${state.completedFocusRounds + 1} / ${state.totalRounds} 轮专注"
                            state.status == PomodoroStore.STATUS_PAUSED && state.isRestPhase ->
                                "已暂停 · 休息（第 ${state.completedFocusRounds} 轮后）"
                            else -> "准备开始 · 专注 ${idleFocus ?: 25} 分 / 休息 ${idleRest ?: 5} 分"
                        },
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (isActive && state.isRestPhase) restColor else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 整组轮次进度条
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val totalRoundsShown = if (isActive) state.totalRounds else (idleRounds ?: PomodoroLogic.DEFAULT_ROUNDS)
                val completedShown = if (isActive) state.completedFocusRounds else 0
                val frac = if (totalRoundsShown > 0) (completedShown.toFloat() / totalRoundsShown).coerceIn(0f, 1f) else 0f
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "整组进度：已完成 $completedShown / $totalRoundsShown 轮专注",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    if (isActive) {
                        Text(
                            "本轮专注 ${state.focusMinutes} 分 · 休息 ${state.restMinutes} 分",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Canvas(modifier = Modifier.fillMaxWidth().height(6.dp)) {
                    val r = CornerRadius(size.height / 2f, size.height / 2f)
                    drawRoundRect(color = trackColor, size = size, cornerRadius = r)
                    if (frac > 0f) {
                        drawRoundRect(color = primaryColor, size = Size(size.width * frac, size.height), cornerRadius = r)
                    }
                }
            }

            if (!isActive) {
                Spacer(Modifier.height(2.dp))
                Text("自定义循环设定", fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.align(Alignment.Start))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = focusInput,
                        onValueChange = { focusInput = it.filter { ch -> ch.isDigit() }.take(3) },
                        label = { Text("专注(分钟)", fontSize = 12.sp) },
                        singleLine = true,
                        isError = focusInput.isNotEmpty() && idleFocus == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = restInput,
                        onValueChange = { restInput = it.filter { ch -> ch.isDigit() }.take(3) },
                        label = { Text("休息(分钟)", fontSize = 12.sp) },
                        singleLine = true,
                        isError = restInput.isNotEmpty() && idleRest == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = roundsInput,
                        onValueChange = { roundsInput = it.filter { ch -> ch.isDigit() }.take(2) },
                        label = { Text("轮数", fontSize = 12.sp) },
                        singleLine = true,
                        isError = roundsInput.isNotEmpty() && idleRounds == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }

                if (!inputsValid) {
                    Text(
                        buildString {
                            append("请输入整数：")
                            val errs = mutableListOf<String>()
                            if (idleFocus == null) errs.add("专注 ${PomodoroLogic.MIN_MINUTES}～${PomodoroLogic.MAX_MINUTES} 分")
                            if (idleRest == null) errs.add("休息 ${PomodoroLogic.MIN_REST_MINUTES}～${PomodoroLogic.MAX_REST_MINUTES} 分")
                            if (idleRounds == null) errs.add("轮数 ${PomodoroLogic.MIN_ROUNDS}～${PomodoroLogic.MAX_ROUNDS} 轮")
                            append(errs.joinToString("；"))
                        },
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 12.sp,
                        modifier = Modifier.align(Alignment.Start)
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val estMin = if (inputsValid) PomodoroLogic.estimatedTotalMinutes(idleFocus!!, idleRest!!, idleRounds!!) else 0
                    val estText = if (!inputsValid) {
                        "预计总时长：--"
                    } else if (estMin >= 60) {
                        "预计总时长：${estMin / 60} 小时${if (estMin % 60 > 0) " ${estMin % 60} 分" else ""}（含休息）"
                    } else {
                        "预计总时长：$estMin 分钟（含休息）"
                    }
                    Text(estText, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        focusInput = PomodoroLogic.DEFAULT_FOCUS_MINUTES.toString()
                        restInput = PomodoroLogic.DEFAULT_REST_MINUTES.toString()
                        roundsInput = PomodoroLogic.DEFAULT_ROUNDS.toString()
                    }) {
                        Text(
                            "默认 ${PomodoroLogic.DEFAULT_FOCUS_MINUTES}/${PomodoroLogic.DEFAULT_REST_MINUTES}/${PomodoroLogic.DEFAULT_ROUNDS}轮",
                            fontSize = 12.sp
                        )
                    }
                }

                Button(
                    enabled = inputsValid,
                    onClick = {
                        requestNotif()
                        vm.startPomodoro(focusInput, restInput, roundsInput)
                        state = PomodoroStore.state(context)
                    },
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) { Text("开始番茄钟${if (idleRounds != null) "（共 $idleRounds 轮）" else ""}", fontSize = 17.sp, fontWeight = FontWeight.Bold) }
            } else {
                Text(
                    "本次设定：专注 ${state.focusMinutes} 分钟 · 休息 ${state.restMinutes} 分钟 · 共 ${state.totalRounds} 轮",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            vm.resetPomodoro(false)
                            state = PomodoroStore.state(context)
                        },
                        modifier = Modifier.weight(1f).height(50.dp)
                    ) { Text("结束计时", fontSize = 15.sp) }

                    Button(
                        onClick = {
                            if (state.isRunning) vm.pausePomodoro() else {
                                requestNotif()
                                vm.resumePomodoro()
                            }
                            state = PomodoroStore.state(context)
                        },
                        modifier = Modifier.weight(1f).height(50.dp)
                    ) {
                        val label = when {
                            state.isRunning -> "暂停"
                            state.isFocusPhase -> "继续专注"
                            else -> "继续休息"
                        }
                        Text(label, fontSize = 15.sp)
                    }
                }
                OutlinedButton(
                    onClick = {
                        requestNotif()
                        vm.skipPomodoroSegment()
                        state = PomodoroStore.state(context)
                    },
                    modifier = Modifier.fillMaxWidth().height(44.dp)
                ) {
                    val nextHint = when {
                        state.isRestPhase -> "下一轮专注"
                        state.completedFocusRounds + 1 >= state.totalRounds -> "完成整组"
                        else -> "休息"
                    }
                    Text("跳过本段（直接进入$nextHint）", fontSize = 14.sp)
                }
                Text(
                    "切到后台、息屏或切换到其他底部标签计时都不会停；专注与休息到点会自动切换并发系统通知。",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            HorizontalDivider(modifier = Modifier.padding(top = 2.dp))
            Text(
                "规则：按设定轮数连续进行「专注 → 休息」，到点自动切换阶段并弹系统通知；最后一轮专注完成后整组直接结束，不再计时休息。默认值为专注 ${PomodoroLogic.DEFAULT_FOCUS_MINUTES} 分钟、休息 ${PomodoroLogic.DEFAULT_REST_MINUTES} 分钟、共 ${PomodoroLogic.DEFAULT_ROUNDS} 轮；开始时的设定会记为下次初始值，点上方默认按钮可随时恢复。",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 17.sp
            )
            Spacer(Modifier.height(20.dp))
        }
    }
}
