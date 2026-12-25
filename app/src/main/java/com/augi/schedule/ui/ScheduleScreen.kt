package com.augi.schedule.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.augi.schedule.data.db.ScheduleEventEntity
import com.augi.schedule.domain.*
import com.augi.schedule.notify.PomodoroStore
import kotlinx.coroutines.delay
import java.time.LocalDate

@Composable
fun ScheduleScreen(vm: MainViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val semester by vm.activeSemester.collectAsStateWithLifecycle()
    val courses by vm.courses.collectAsStateWithLifecycle()
    val slots by vm.slots.collectAsStateWithLifecycle()
    val sectionTimes by vm.sectionTimes.collectAsStateWithLifecycle()
    val events by vm.events.collectAsStateWithLifecycle()

    var selectedEpochDay by rememberSaveable { mutableLongStateOf(LocalDate.now().toEpochDay()) }
    val selectedDate = LocalDate.ofEpochDay(selectedEpochDay)
    val todayEpoch = LocalDate.now().toEpochDay()

    var editingEvent by remember { mutableStateOf<ScheduleEventEntity?>(null) }
    var showNewEvent by remember { mutableStateOf(false) }

    val requestNotif = rememberNotificationPermissionRequester { granted ->
        if (!granted) vm.emitMessage("未授予通知权限，日程提醒可能无法在通知栏弹出；可在「我的 → 提醒权限设置」开启")
    }

    val weekNum: Int? = semester?.week1MondayEpochDay?.let { ep ->
        ScheduleLogic.weekNumberOfDate(LocalDate.ofEpochDay(ep), selectedDate)
    }

    val courseMap = courses.associateBy { it.id }
    val daySlots = remember(slots, selectedDate, weekNum) {
        val w = weekNum ?: return@remember emptyList()
        if (w < 1 || w > (semester?.totalWeeks ?: 20)) return@remember emptyList()
        slots.filter { it.dayOfWeek == selectedDate.dayOfWeek.value && w in WeekCodec.decode(it.weeksCsv) }
            .sortedBy { it.startSection }
    }

    // 课程的绝对时间区间（需要已配置小节上下课时刻）
    val courseWindows = daySlots.mapNotNull { s ->
        val c = courseMap[s.courseId] ?: return@mapNotNull null
        val st = sectionTimes.firstOrNull { it.sectionNo == s.startSection }?.startMinute ?: return@mapNotNull null
        val en = sectionTimes.firstOrNull { it.sectionNo == s.endSection }?.endMinute ?: return@mapNotNull null
        ConflictWindow("${c.name}（${ScheduleLogic.sectionLabel(s.startSection, s.endSection)}）", selectedEpochDay, st, selectedEpochDay, en)
    }

    val dayEvents = remember(events, selectedEpochDay) {
        events.filter { it.startEpochDay <= selectedEpochDay && selectedEpochDay <= it.endEpochDay }
            .sortedBy { it.startMinute }
    }

    val allOtherEventWindows = events.map { e ->
        ConflictWindow("日程「${e.title}」", e.startEpochDay, e.startMinute, e.endEpochDay, e.endMinute)
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { selectedEpochDay = selectedDate.minusDays(1).toEpochDay() }) {
                Icon(Icons.Default.KeyboardArrowLeft, contentDescription = "前一天")
            }
            Column(
                modifier = Modifier.weight(1f).clickable {
                    showDatePicker(context, selectedDate) { selectedEpochDay = it.toEpochDay() }
                },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("${formatEpochDay(selectedEpochDay)} ${ScheduleLogic.dayLabel(selectedDate.dayOfWeek.value)}", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(
                    when {
                        weekNum == null -> "未设第 1 周周一，仅按日程查看"
                        weekNum in 1..(semester?.totalWeeks ?: 20) -> "第 $weekNum 教学周"
                        else -> "非学期周（第 $weekNum 周）"
                    },
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = { selectedEpochDay = selectedDate.plusDays(1).toEpochDay() }) {
                Icon(Icons.Default.KeyboardArrowRight, contentDescription = "后一天")
            }
            if (selectedEpochDay != todayEpoch) {
                TextButton(onClick = { selectedEpochDay = todayEpoch }) { Text("今天", fontSize = 12.sp) }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // 番茄钟入口卡：正在计时时显示实时剩余时间，点按进入番茄钟页面
            item {
                var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
                LaunchedEffect(Unit) {
                    while (true) {
                        nowMs = System.currentTimeMillis()
                        val st = PomodoroStore.state(context)
                        if (st.isRunning && st.remainingMs(nowMs) <= 0L) {
                            PomodoroStore.completeIfDueInForeground(context, nowMs)
                        }
                        delay(500)
                    }
                }
                val pState = remember(nowMs) { PomodoroStore.state(context) }
                Card(
                    modifier = Modifier.fillMaxWidth().clickable { vm.showPomodoroScreen.value = true },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f))
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("番茄钟", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text(
                                when {
                                    pState.isRunning -> "专注中 · 剩余 ${PomodoroLogic.formatRemaining(pState.remainingMs(nowMs))}"
                                    pState.isPaused -> "已暂停 · 剩余 ${PomodoroLogic.formatRemaining(pState.pausedRemainingMs)}"
                                    else -> "默认 ${pState.defaultMinutes} 分钟（可自定义）· 到点系统通知"
                                },
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = { vm.showPomodoroScreen.value = true }) {
                            Text(if (pState.isRunning || pState.isPaused) "查看" else "进入", fontSize = 13.sp)
                        }
                    }
                }
            }

            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("课程安排", fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Button(onClick = { showNewEvent = true }) { Text("+ 添加日程", fontSize = 12.sp) }
                }
            }

            if (daySlots.isEmpty()) {
                item {
                    Text(
                        if (weekNum == null) "设置第 1 周周一后，这里会显示当天有哪几节课" else "这一天没有固定课程",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(daySlots, key = { "slot_${it.id}" }) { s ->
                    val c = courseMap[s.courseId]
                    val times = slotTimeText(s, sectionTimes).removePrefix(" · ")
                    Card(
                        Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = courseColors(c?.colorIndex ?: 0).first)
                    ) {
                        Column(Modifier.padding(10.dp)) {
                            Text(c?.name ?: "未知课程", fontWeight = FontWeight.Bold, color = courseColors(c?.colorIndex ?: 0).second, fontSize = 14.sp)
                            Text(
                                "${ScheduleLogic.sectionLabel(s.startSection, s.endSection)}${if (times.isNotEmpty()) " · $times" else ""} · ${if (s.room.isNullOrBlank()) "地点待定" else s.room}",
                                fontSize = 12.sp, color = courseColors(c?.colorIndex ?: 0).second
                            )
                        }
                    }
                }
            }

            if (sectionTimes.isEmpty()) {
                item {
                    Text(
                        "提示：在“我的 → 小节上下课时间”填入作息时刻后，日程会自动比对与课程的时间重叠（仅提示，不禁止保存）。",
                        fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item {
                Spacer(Modifier.height(4.dp))
                Text("当日日程（${dayEvents.size}）", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
            if (dayEvents.isEmpty()) {
                item { Text("暂无日程安排", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            items(dayEvents, key = { "event_${it.id}" }) { e ->
                val ew = ConflictWindow("self", e.startEpochDay, e.startMinute, e.endEpochDay, e.endMinute)
                val realOverlaps = conflictsWith(
                    ew,
                    courseWindows + events.filter { it.id != e.id }.map {
                        ConflictWindow("日程「${it.title}」", it.startEpochDay, it.startMinute, it.endEpochDay, it.endMinute)
                    }
                )
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp)) {
                        val startStr = if (e.startEpochDay == e.endEpochDay) {
                            "${ScheduleLogic.formatMinutes(e.startMinute)} - ${ScheduleLogic.formatMinutes(e.endMinute)}"
                        } else {
                            "${formatShortDate(LocalDate.ofEpochDay(e.startEpochDay))} ${ScheduleLogic.formatMinutes(e.startMinute)} → ${formatShortDate(LocalDate.ofEpochDay(e.endEpochDay))} ${ScheduleLogic.formatMinutes(e.endMinute)}"
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(e.title, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                            TextButton(onClick = { editingEvent = e }) { Text("编辑", fontSize = 12.sp) }
                            TextButton(onClick = { vm.deleteEvent(e) }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("删除", fontSize = 12.sp) }
                        }
                        Text(startStr, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
                        if (e.location.isNotBlank()) Text("地点：${e.location}", fontSize = 12.sp)
                        if (e.remindBeforeMinutes != null) {
                            Text("提醒：${ReminderLogic.remindLabel(e.remindBeforeMinutes)}", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                        }
                        if (e.note.isNotBlank()) Text("备注：${e.note}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (realOverlaps.isNotEmpty()) {
                            Text("时间重叠提示：与 ${realOverlaps.joinToString("、") { it.label }} 重叠（仅提示）", fontSize = 11.sp, color = MaterialTheme.colorScheme.tertiary)
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(60.dp)) }
        }
    }

    if (showNewEvent || editingEvent != null) {
        EditEventDialog(
            initial = editingEvent,
            defaultDate = selectedDate,
            computeConflicts = { draft ->
                val dw = ConflictWindow("draft", draft.startEpochDay, draft.startMinute, draft.endEpochDay, draft.endMinute)
                val others = events.filter { it.id != draft.id }.map {
                    ConflictWindow("日程「${it.title}」", it.startEpochDay, it.startMinute, it.endEpochDay, it.endMinute)
                }
                val courseConflicts = mutableListOf<String>()
                if (draft.startEpochDay == draft.endEpochDay) {
                    val dDate = LocalDate.ofEpochDay(draft.startEpochDay)
                    val wn = semester?.week1MondayEpochDay?.let { ep -> ScheduleLogic.weekNumberOfDate(LocalDate.ofEpochDay(ep), dDate) }
                    if (wn != null && wn in 1..(semester?.totalWeeks ?: 20)) {
                        for (s in slots.filter { it.dayOfWeek == dDate.dayOfWeek.value && wn in WeekCodec.decode(it.weeksCsv) }) {
                            val st = sectionTimes.firstOrNull { it.sectionNo == s.startSection }?.startMinute ?: continue
                            val en = sectionTimes.firstOrNull { it.sectionNo == s.endSection }?.endMinute ?: continue
                            val cw = ConflictWindow("", draft.startEpochDay, st, draft.startEpochDay, en)
                            if (conflictsWith(dw, listOf(cw)).isNotEmpty()) {
                                courseConflicts.add("课程「${courseMap[s.courseId]?.name ?: ""}」(${ScheduleLogic.formatMinutes(st)}-${ScheduleLogic.formatMinutes(en)})")
                            }
                        }
                    }
                }
                courseConflicts + conflictsWith(dw, others).map { it.label }
            },
            onDismiss = {
                showNewEvent = false
                editingEvent = null
            },
            onSave = { e ->
                if (e.remindBeforeMinutes != null) requestNotif()
                vm.upsertEvent(e)
                showNewEvent = false
                editingEvent = null
            }
        )
    }
}

@Composable
fun EditEventDialog(
    initial: ScheduleEventEntity?,
    defaultDate: LocalDate,
    computeConflicts: (ScheduleEventEntity) -> List<String>,
    onDismiss: () -> Unit,
    onSave: (ScheduleEventEntity) -> Unit
) {
    val context = LocalContext.current
    var title by remember { mutableStateOf(initial?.title ?: "") }
    var location by remember { mutableStateOf(initial?.location ?: "") }
    var note by remember { mutableStateOf(initial?.note ?: "") }
    var startDay by remember { mutableLongStateOf(initial?.startEpochDay ?: defaultDate.toEpochDay()) }
    var startMin by remember { mutableIntStateOf(initial?.startMinute ?: 14 * 60) }
    var endDay by remember { mutableLongStateOf(initial?.endEpochDay ?: defaultDate.toEpochDay()) }
    var endMin by remember { mutableIntStateOf(initial?.endMinute ?: 15 * 60 + 30) }
    var remindBefore by remember { mutableStateOf(ReminderLogic.normalizeEventAdvance(initial?.remindBeforeMinutes)) }

    val startAbs = startDay * 1440L + startMin
    val endAbs = endDay * 1440L + endMin
    val timeValid = endAbs > startAbs

    val draft = ScheduleEventEntity(
        id = initial?.id ?: 0L,
        title = title.trim().ifBlank { "（未命名）" },
        note = note.trim(),
        location = location.trim(),
        startEpochDay = startDay,
        startMinute = startMin,
        endEpochDay = endDay,
        endMinute = endMin,
        remindBeforeMinutes = remindBefore
    )
    val conflicts = if (timeValid) computeConflicts(draft) else emptyList()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "新建日程" else "编辑日程") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("日程标题 *") }, singleLine = true, modifier = Modifier.fillMaxWidth())

                Text("开始：${formatEpochDay(startDay)} ${ScheduleLogic.formatMinutes(startMin)}", fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        showDatePicker(context, LocalDate.ofEpochDay(startDay)) {
                            startDay = it.toEpochDay()
                            if (endDay < startDay) endDay = startDay
                        }
                    }) { Text("开始日期") }
                    OutlinedButton(onClick = {
                        showTimePicker(context, startMin) { m ->
                            startMin = m
                            if (endDay == startDay && endMin <= startMin) {
                                val nm = startMin + 60
                                if (nm >= 1440) { endDay += 1; endMin = nm - 1440 } else endMin = nm
                            }
                        }
                    }) { Text("开始时间") }
                }

                Text("结束：${formatEpochDay(endDay)} ${ScheduleLogic.formatMinutes(endMin)}", fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { showDatePicker(context, LocalDate.ofEpochDay(endDay)) { endDay = it.toEpochDay() } }) { Text("结束日期") }
                    OutlinedButton(onClick = { showTimePicker(context, endMin) { m -> endMin = m } }) { Text("结束时间") }
                }

                if (!timeValid) {
                    Text("结束时间需晚于开始时间", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }

                OutlinedTextField(value = location, onValueChange = { location = it }, label = { Text("地点（选填）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("备注（选填）") }, modifier = Modifier.fillMaxWidth())

                RemindBeforeSelector(
                    value = remindBefore,
                    onChange = { remindBefore = it },
                    label = "开始提醒（按上面的开始日期与时间）"
                )

                if (conflicts.isNotEmpty()) {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                        Column(Modifier.padding(10.dp)) {
                            Text("时间重叠提示（允许保存）", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            conflicts.take(5).forEach { Text("• $it", fontSize = 11.sp) }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = title.trim().isNotEmpty() && timeValid, onClick = { onSave(draft.copy(title = title.trim())) }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
