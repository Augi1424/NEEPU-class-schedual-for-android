package com.augi.schedule.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.augi.schedule.data.db.SectionTimeEntity
import com.augi.schedule.data.db.SemesterEntity
import com.augi.schedule.domain.CreditFormat
import com.augi.schedule.domain.ScheduleLogic
import com.augi.schedule.domain.WeekCodec
import java.time.LocalDate

@Composable
fun SettingsScreen(
    vm: MainViewModel,
    onImportSchedule: () -> Unit,
    onImportPlan: () -> Unit,
    onExportCsv: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val semesters by vm.semesters.collectAsStateWithLifecycle()
    val semester by vm.activeSemester.collectAsStateWithLifecycle()
    val planCourses by vm.planCourses.collectAsStateWithLifecycle()
    val planCohortYear by vm.planCohortYear.collectAsStateWithLifecycle()
    val planTitle by vm.planTitle.collectAsStateWithLifecycle()
    val sectionTimes by vm.sectionTimes.collectAsStateWithLifecycle()

    val strictExclude by vm.settings.strictExcludeCompleted.collectAsStateWithLifecycle()
    val showCredits by vm.settings.showCreditsOnCard.collectAsStateWithLifecycle()
    val showWeekend by vm.settings.showWeekend.collectAsStateWithLifecycle()
    val defaultCohort by vm.settings.defaultCohortYear.collectAsStateWithLifecycle()

    var query by remember { mutableStateOf("") }
    var showSemDialog by remember { mutableStateOf(false) }
    var showSectionDialog by remember { mutableStateOf(false) }
    var showRules by rememberSaveable { mutableStateOf(false) }
    var showPlanDetail by rememberSaveable { mutableStateOf(false) }
    var cohortInput by remember { mutableStateOf(defaultCohort.toString()) }

    LaunchedEffect(defaultCohort) { cohortInput = defaultCohort.toString() }

    val filteredPlan = remember(planCourses, query) {
        val q = query.trim()
        val list = if (q.isEmpty()) planCourses else planCourses.filter {
            it.name.contains(q, ignoreCase = true) || it.courseCode.contains(q) || CreditFormat.format(it.credit).contains(q)
        }
        list.take(200)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { Text("我的与设置", fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.padding(horizontal = 4.dp)) }

        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // 标题行始终可点击展开/收起；默认折叠，隐藏学分导入后的全部展示内容
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { showPlanDetail = !showPlanDetail },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("1. 培养方案学分库", fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        Text(if (planCourses.isEmpty()) "未导入" else "${planCourses.size}条", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(4.dp))
                        Text(if (showPlanDetail) "收起" else "展开", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                        Icon(
                            imageVector = if (showPlanDetail) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = if (showPlanDetail) "收起学分库展示" else "展开学分库展示",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onImportPlan) { Text("导入培养方案", fontSize = 12.sp) }
                        OutlinedButton(onClick = { vm.rematchCurrentSemesterCredits() }, enabled = planCourses.isNotEmpty()) {
                            Text("重算未锁定学分", fontSize = 12.sp)
                        }
                    }

                    HorizontalDivider()
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text("完全排除“已修”记录", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text("默认关闭：未修优先，同名全部已修才回退（兼容本学期已结课出分的课）。开启：绝不使用已修记录。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = strictExclude, onCheckedChange = { vm.settings.setStrictExcludeCompleted(it) })
                    }

                    if (showPlanDetail) {
                        HorizontalDivider()
                        if (planCourses.isEmpty()) {
                            Text("尚未导入培养方案。导入后会自动给未匹配学分的课程补上学分。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            Text("已保存 ${planCourses.size} 条课程明细", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text(
                                "${planTitle.orEmpty().take(30)}${if (planCohortYear != null) " · ${planCohortYear}级" else ""}",
                                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedTextField(
                                value = query,
                                onValueChange = { query = it },
                                label = { Text("搜索培养方案课程名/编号核对学分") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text("匹配到 ${if (query.isBlank()) planCourses.size else "（显示前 ${filteredPlan.size} 条）"}，逐条如下：", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        items(if (showPlanDetail) filteredPlan else emptyList(), key = { "plan_${it.id}" }) { p ->
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.name, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text("${p.courseCode} · 学期 ${WeekCsvText(p.openTermsCsv)} · 学时 ${p.totalHours?.let { CreditFormat.format(it) } ?: "?"} · ${p.categoryGroup}", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(p.credit?.let { "${CreditFormat.format(it)}分" } ?: "空", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text(if (p.completionStatus.isBlank()) "未修" else p.completionStatus, fontSize = 10.sp, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("2. 当前学期与显示", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    SimpleDropdown(
                        selectedLabel = semester?.termCode ?: "无学期",
                        options = semesters.map { it.id to it.termCode },
                        onSelect = { vm.selectSemester(it) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    semester?.let { s ->
                        Text(
                            "第 1 周周一：${s.week1MondayEpochDay?.let { formatEpochDay(it) } ?: "未设置"} · 共 ${s.totalWeeks} 周 · 入学年份：${s.cohortYear ?: "未设"}",
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { showSemDialog = true }, enabled = semester != null) { Text("编辑本学期日历", fontSize = 12.sp) }
                        OutlinedButton(onClick = onImportSchedule) { Text("导入课表", fontSize = 12.sp) }
                        OutlinedButton(onClick = onExportCsv, enabled = semester != null) { Text("导出CSV", fontSize = 12.sp) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = cohortInput,
                            onValueChange = { cohortInput = it.filter { ch -> ch.isDigit() }.take(4) },
                            label = { Text("默认入学年份") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.width(150.dp)
                        )
                        TextButton(onClick = {
                            val y = cohortInput.toIntOrNull()
                            if (y != null && y in 2000..2100) {
                                vm.settings.setDefaultCohortYear(y)
                                vm.emitMessage("默认入学年份已保存为 $y")
                            } else vm.emitMessage("入学年份格式不对")
                        }) { Text("保存") }
                    }

                    HorizontalDivider()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("课程卡片显示学分", fontSize = 13.sp)
                            Text("开启后在课表小卡底部显示 X 分；学分未填显示“学分?”", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = showCredits, onCheckedChange = { vm.settings.setShowCreditsOnCard(it) })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("显示周末（周六、周日）", fontSize = 13.sp)
                            Text("你的课表含周六形势与政策、周六/周日 C 语言，建议保持开启", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = showWeekend, onCheckedChange = { vm.settings.setShowWeekend(it) })
                    }
                }
            }
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("3. 小节上下课时刻（选填）", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    val filled = sectionTimes.count { it.startMinute != null || it.endMinute != null }
                    Text(
                        if (filled > 0) "已设置 $filled 个小节的时间，用于日程页比对课程时间冲突" else "尚未填写。App 不预填学校作息，避免编造上下课时间。",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(onClick = { showSectionDialog = true }, enabled = semester != null) { Text("设置第 1～12 小节时间", fontSize = 12.sp) }
                }
            }
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { showRules = !showRules }) {
                        Text("学分自动匹配规则说明（点这里展开/收起）", fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        Text(if (showRules) "收起" else "展开", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                    }
                    if (showRules) {
                        Text("① 优先在“未修”记录里找同名课程。", fontSize = 12.sp)
                        Text("② 未修同名记录学分全部一样 → 视为同一门课，直接用该学分（不管课程编号不同）。", fontSize = 12.sp)
                        Text("③ 未修学分不一样 → 按开设学期吻合（+50）与总学时吻合（相等 +40、差≤2 加 +15）打分；最高分唯一且明显领先才自动定，否则列出候选请你确认。", fontSize = 12.sp)
                        Text("④ 同名记录全部已修（常见于前 5～10 周已结课出分的本学期课）→ 默认回退已修记录按同样规则取学分并标注“已修回退”；开启“完全排除已修”则不回退。", fontSize = 12.sp)
                        Text("⑤ 培养方案未收录的课（如公选课/党史）学分留空，绝不编造；0.0 学分的课（如毕业教育）会正确识别为 0 而非未匹配。", fontSize = 12.sp)
                        Text("⑥ 手动改过或手动填写的学分默认锁定：重导课表、重导培养方案都不会覆盖；点课程详情里的“按方案重算学分”可解除锁定恢复自动。", fontSize = 12.sp)
                    }
                }
            }
        }

        item {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f))) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("隐私、离线与本版本说明", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text("• 纯离线：App 不声明网络权限、不联网，课表、培养方案与成绩完成情况只保存在本机数据库。", fontSize = 11.sp)
                    Text("• 本版本按你的要求暂不做提醒/推送/闹钟；待办与日程只在 App 内管理。", fontSize = 11.sp)
                    Text("• 数据保存在 App 私有空间：卸载 App 或清除应用数据会删掉课表/待办/日程。重要数据请定期用“导出 CSV”备份课表。", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                    Text("• 版本 v0.1.1 · 原生 Kotlin + Jetpack Compose + Room · minSdk 26 / targetSdk 35", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    if (showSemDialog && semester != null) {
        SemesterSettingsDialog(
            initial = semester!!,
            onDismiss = { showSemDialog = false },
            onSave = { updated ->
                vm.saveSemester(updated)
                showSemDialog = false
                vm.emitMessage("本学期日历已保存")
            }
        )
    }

    if (showSectionDialog) {
        SectionTimeDialog(
            initial = sectionTimes,
            onDismiss = { showSectionDialog = false },
            onSave = { entries ->
                vm.replaceSectionTimes(entries)
                showSectionDialog = false
            }
        )
    }
}

private fun WeekCsvText(csv: String): String = WeekCodec.parseTermSet(csv).joinToString(",").ifEmpty { "-" }

@Composable
private fun SemesterSettingsDialog(
    initial: SemesterEntity,
    onDismiss: () -> Unit,
    onSave: (SemesterEntity) -> Unit
) {
    val context = LocalContext.current
    var week1Text by remember { mutableStateOf(initial.week1MondayEpochDay?.let { formatEpochDay(it) } ?: "") }
    var totalWeeksText by remember { mutableStateOf(initial.totalWeeks.toString()) }
    var cohortText by remember { mutableStateOf(initial.cohortYear?.toString() ?: "") }
    val weeksNum = totalWeeksText.toIntOrNull()
    val dateValid = week1Text.isBlank() || parseFlexibleDate(week1Text) != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑 ${initial.termCode} 日历") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("第 1 周周一：${week1Text.ifBlank { "未设置" }}", fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        showDatePicker(context, parseFlexibleDate(week1Text) ?: LocalDate.now()) { picked ->
                            week1Text = formatEpochDay(alignMonday(picked).toEpochDay())
                        }
                    }) { Text("选择日期") }
                    TextButton(onClick = { week1Text = "" }) { Text("清空") }
                }
                OutlinedTextField(
                    value = totalWeeksText,
                    onValueChange = { totalWeeksText = it.filter { ch -> ch.isDigit() }.take(2) },
                    label = { Text("学期总周数（1～60）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = cohortText,
                    onValueChange = { cohortText = it.filter { ch -> ch.isDigit() }.take(4) },
                    label = { Text("入学年份（如 2025）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (!dateValid || weeksNum == null || weeksNum !in 1..60) {
                    Text("请检查日期与总周数格式", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = dateValid && weeksNum != null && weeksNum in 1..60,
                onClick = {
                    onSave(
                        initial.copy(
                            cohortYear = cohortText.toIntOrNull() ?: initial.cohortYear,
                            week1MondayEpochDay = week1Text.takeIf { it.isNotBlank() }?.let { parseFlexibleDate(it) }?.let { alignMonday(it).toEpochDay() },
                            totalWeeks = weeksNum ?: 20
                        )
                    )
                }
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun SectionTimeDialog(
    initial: List<SectionTimeEntity>,
    onDismiss: () -> Unit,
    onSave: (List<SectionTimeEntity>) -> Unit
) {
    val context = LocalContext.current
    var values by remember {
        mutableStateOf(
            (1..12).associateWith { sec ->
                val s = initial.firstOrNull { it.sectionNo == sec }
                Pair(ScheduleLogic.formatMinutes(s?.startMinute), ScheduleLogic.formatMinutes(s?.endMinute))
            }
        )
    }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("小节上下课时间") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).imePadding(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("格式 HH:mm（如 08:00）；点框直接改或点小按钮选时间。全部留空可清除已保存时刻。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                for (sec in 1..12) {
                    val pair = values[sec] ?: Pair("", "")
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("第${sec}节", modifier = Modifier.width(46.dp), fontSize = 12.sp)
                        OutlinedTextField(
                            value = pair.first,
                            onValueChange = { t ->
                                val clean = t.filter { it.isDigit() || it == ':' }.take(5)
                                values = values + (sec to Pair(clean, pair.second))
                            },
                            placeholder = { Text("开始", fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = {
                            val init = ScheduleLogic.minutesOf(pair.first) ?: 8 * 60
                            showTimePicker(context, init) { m -> values = values + (sec to Pair(ScheduleLogic.formatMinutes(m), pair.second)) }
                        }) { Text("选", fontSize = 11.sp) }
                        OutlinedTextField(
                            value = pair.second,
                            onValueChange = { t ->
                                val clean = t.filter { it.isDigit() || it == ':' }.take(5)
                                values = values + (sec to Pair(pair.first, clean))
                            },
                            placeholder = { Text("结束", fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error, fontSize = 11.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val out = ArrayList<SectionTimeEntity>()
                var bad: String? = null
                for (sec in 1..12) {
                    val (aText, bText) = values[sec] ?: Pair("", "")
                    val a = if (aText.isBlank()) null else ScheduleLogic.minutesOf(aText)
                    val b = if (bText.isBlank()) null else ScheduleLogic.minutesOf(bText)
                    if ((aText.isNotBlank() && a == null) || (bText.isNotBlank() && b == null)) {
                        bad = "第 $sec 节时间格式不对（需 HH:mm，如 08:00）"
                        break
                    }
                    if (a != null && b != null && b <= a) {
                        bad = "第 $sec 节结束时间需晚于开始时间"
                        break
                    }
                    if (a != null || b != null) {
                        out.add(SectionTimeEntity(semesterId = 0L, sectionNo = sec, startMinute = a, endMinute = b))
                    }
                }
                if (bad != null) error = bad else onSave(out)
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
