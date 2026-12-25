package com.augi.schedule.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.augi.schedule.data.db.TodoEntity
import com.augi.schedule.domain.ReminderLogic
import com.augi.schedule.domain.ScheduleLogic
import java.time.LocalDate
import java.time.LocalTime

@Composable
fun TodoScreen(vm: MainViewModel, modifier: Modifier = Modifier) {
    val todos by vm.todos.collectAsStateWithLifecycle()
    val allCourses by vm.allCourses.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf("active") }
    var editingTodo by remember { mutableStateOf<TodoEntity?>(null) }
    var showNew by remember { mutableStateOf(false) }
    val requestNotif = rememberNotificationPermissionRequester { granted ->
        if (!granted) vm.emitMessage("未授予通知权限，待办提醒可能无法在通知栏弹出；可在「我的 → 提醒权限设置」开启")
    }

    val today = LocalDate.now()
    val todayEpoch = today.toEpochDay()
    val nowMinute = LocalTime.now().hour * 60 + LocalTime.now().minute

    fun isOverdue(t: TodoEntity): Boolean {
        if (t.isDone) return false
        val d = t.dueDateEpochDay ?: return false
        return d < todayEpoch || (d == todayEpoch && t.dueMinuteOfDay != null && t.dueMinuteOfDay <= nowMinute)
    }

    val overdueCount = todos.count { isOverdue(it) }
    val todayDueCount = todos.count { !it.isDone && it.dueDateEpochDay == todayEpoch }

    val filtered = when (filter) {
        "active" -> todos.filter { !it.isDone }
        "today" -> todos.filter { !it.isDone && it.dueDateEpochDay == todayEpoch }
        "overdue" -> todos.filter { isOverdue(it) }
        "done" -> todos.filter { it.isDone }
        else -> todos
    }

    val courseMap = allCourses.associateBy { it.id }

    Box(modifier = modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
        Card(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (overdueCount > 0) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer
            )
        ) {
            Column(Modifier.padding(12.dp)) {
                Text(
                    "已逾期 $overdueCount 项 · 今日到期 $todayDueCount 项",
                    fontWeight = FontWeight.Bold, fontSize = 15.sp
                )
                Text("仅在你设置了提前提醒时发本地系统通知（纯离线、不联网）", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf("active" to "未完成", "today" to "今天", "overdue" to "已逾期", "done" to "已完成", "all" to "全部").forEach { (k, label) ->
                FilterChip(selected = filter == k, onClick = { filter = k }, label = { Text(label, fontSize = 12.sp) })
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (filtered.isEmpty()) {
                item {
                    Text("这一栏暂时没有待办事项。点右下角“＋ 待办”添加。", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(filtered, key = { it.id }) { t ->
                val overdue = isOverdue(t)
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(horizontal = 6.dp, vertical = 8.dp), verticalAlignment = Alignment.Top) {
                        Checkbox(checked = t.isDone, onCheckedChange = { vm.toggleTodo(t) })
                        Column(Modifier.weight(1f).padding(top = 8.dp)) {
                            Text(
                                t.title,
                                fontWeight = FontWeight.Medium,
                                fontSize = 15.sp,
                                textDecoration = if (t.isDone) TextDecoration.LineThrough else null,
                                color = if (t.isDone) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                            )
                            t.dueDateEpochDay?.let { d ->
                                val timePart = t.dueMinuteOfDay?.let { " ${ScheduleLogic.formatMinutes(it)}" } ?: ""
                                val dueLine = (if (overdue) "已逾期 · " else "") + "${formatEpochDay(d)}$timePart"
                                Text(dueLine, fontSize = 12.sp, color = if (overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                            } ?: run {
                                if (!t.isDone) Text("未设截止日期", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (t.remindBeforeMinutes != null && !t.isDone && t.dueDateEpochDay != null && t.dueMinuteOfDay != null) {
                                Text("提醒：${ReminderLogic.remindLabel(t.remindBeforeMinutes)}", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                val (pLabel, pColor) = priorityStyle(t.priority)
                                Text(pLabel, fontSize = 11.sp, color = pColor, fontWeight = FontWeight.Medium)
                                t.courseId?.let { cid ->
                                    courseMap[cid]?.name?.let { cname ->
                                        Text("关联：$cname", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                            if (t.note.isNotBlank()) {
                                Text(t.note, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            IconButton(onClick = { editingTodo = t }) { Icon(Icons.Default.Edit, contentDescription = "编辑", modifier = Modifier.size(20.dp)) }
                            IconButton(onClick = { vm.deleteTodo(t) }) { Icon(Icons.Default.Delete, contentDescription = "删除", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp)) }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(60.dp)) }
        }
        }
        FloatingActionButton(
            onClick = { showNew = true },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)
        ) { Text("＋", fontSize = 22.sp) }
    }

    if (showNew || editingTodo != null) {
        EditTodoDialog(
            initial = editingTodo,
            courses = allCourses.map { it.id to it.name },
            onDismiss = {
                showNew = false
                editingTodo = null
            },
            onSave = { entity ->
                if (entity.remindBeforeMinutes != null) requestNotif()
                vm.upsertTodo(entity)
                showNew = false
                editingTodo = null
            }
        )
    }
}

private fun priorityStyle(p: Int): Pair<String, androidx.compose.ui.graphics.Color> = when (p) {
    3 -> "紧急" to androidx.compose.ui.graphics.Color(0xFFB3261E)
    2 -> "重要" to androidx.compose.ui.graphics.Color(0xFFD2691E)
    0 -> "低" to androidx.compose.ui.graphics.Color(0xFF6B7A80)
    else -> "普通" to androidx.compose.ui.graphics.Color(0xFF2B5B84)
}

@Composable
fun EditTodoDialog(
    initial: TodoEntity?,
    courses: List<Pair<Long, String>>,
    onDismiss: () -> Unit,
    onSave: (TodoEntity) -> Unit
) {
    val context = LocalContext.current
    var title by remember { mutableStateOf(initial?.title ?: "") }
    var note by remember { mutableStateOf(initial?.note ?: "") }
    var dueDay by remember { mutableStateOf(initial?.dueDateEpochDay) }
    var dueMin by remember { mutableStateOf(initial?.dueMinuteOfDay) }
    var priority by remember { mutableIntStateOf(initial?.priority ?: 1) }
    var courseId by remember { mutableStateOf(initial?.courseId) }
    var remindBefore by remember { mutableStateOf(ReminderLogic.normalizeEventAdvance(initial?.remindBeforeMinutes)) }
    val canRemind = dueDay != null && dueMin != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "新建待办" else "编辑待办") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("待办内容 *") }, singleLine = true, modifier = Modifier.fillMaxWidth())

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = {
                        showDatePicker(context, dueDay?.let { LocalDate.ofEpochDay(it) } ?: LocalDate.now()) { dueDay = it.toEpochDay() }
                    }) { Text(if (dueDay != null) formatEpochDay(dueDay) else "选择截止日期", fontSize = 12.sp) }
                    OutlinedButton(onClick = {
                        if (dueDay == null) dueDay = LocalDate.now().toEpochDay()
                        showTimePicker(context, dueMin ?: 20 * 60) { dueMin = it }
                    }) { Text(dueMin?.let { ScheduleLogic.formatMinutes(it) } ?: "选择具体时间", fontSize = 12.sp) }
                    if (dueDay != null) {
                        TextButton(onClick = { dueDay = null; dueMin = null; remindBefore = null }) { Text("清除", fontSize = 11.sp) }
                    }
                }

                RemindBeforeSelector(
                    value = if (canRemind) remindBefore else null,
                    onChange = { remindBefore = it },
                    enabled = canRemind,
                    disabledHint = "需先同时选择截止日期与具体时间（点「选择具体时间」设定时刻）后才能开启通知提醒",
                    label = "截止时间提醒"
                )

                Text("优先级", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0 to "低", 1 to "普通", 2 to "重要", 3 to "紧急").forEach { (p, label) ->
                        FilterChip(selected = priority == p, onClick = { priority = p }, label = { Text(label, fontSize = 12.sp) })
                    }
                }

                Text("关联课程", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                val opts = listOf(0L to "不关联课程") + courses
                val selectedLabel = opts.firstOrNull { it.first == (courseId ?: 0L) }?.second ?: "不关联课程"
                SimpleDropdown(
                    selectedLabel = selectedLabel,
                    options = opts,
                    onSelect = { courseId = if (it == 0L) null else it },
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("备注（选填）") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(
                enabled = title.trim().isNotEmpty(),
                onClick = {
                    onSave(
                        TodoEntity(
                            id = initial?.id ?: 0L,
                            title = title.trim(),
                            note = note.trim(),
                            dueDateEpochDay = dueDay,
                            dueMinuteOfDay = if (dueDay != null) dueMin else null,
                            priority = priority,
                            courseId = courseId,
                            isDone = initial?.isDone ?: false,
                            completedAt = initial?.completedAt,
                            createdAt = initial?.createdAt ?: System.currentTimeMillis(),
                            remindBeforeMinutes = if (canRemind) ReminderLogic.normalizeEventAdvance(remindBefore) else null
                        )
                    )
                }
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
