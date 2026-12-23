package com.augi.schedule.ui

import com.augi.schedule.domain.GpaCalculator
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

    val themeMode by vm.settings.themeMode.collectAsStateWithLifecycle()
    val showCredits by vm.settings.showCreditsOnCard.collectAsStateWithLifecycle()
    val showWeekend by vm.settings.showWeekend.collectAsStateWithLifecycle()
    val defaultCohort by vm.settings.defaultCohortYear.collectAsStateWithLifecycle()

    var query by remember { mutableStateOf("") }
    var showSemDialog by remember { mutableStateOf(false) }
    var showSectionDialog by remember { mutableStateOf(false) }
    var showAddPlanDialog by remember { mutableStateOf(false) }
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
                        OutlinedButton(onClick = { showAddPlanDialog = true }) { Text("手动添加课程", fontSize = 12.sp) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = { vm.rematchCurrentSemesterCredits() }, enabled = planCourses.isNotEmpty()) {
                            Text("重算未锁定学分", fontSize = 12.sp)
                        }
                        Text("同名不分已修未修；手动添加的课程重导方案也会保留", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                        Text(p.credit?.let { "${CreditFormat.format(it)}分" } ?: "学分未填", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("2. 当前学期与显示", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text("外观主题", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("SYSTEM" to "跟随系统", "LIGHT" to "亮色", "DARK" to "暗色").forEach { (modeKey, modeLabel) ->
                            FilterChip(
                                selected = themeMode == modeKey,
                                onClick = { vm.settings.setThemeMode(modeKey) },
                                label = { Text(modeLabel, fontSize = 12.sp) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    HorizontalDivider()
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
                        Text("① 不再区分“已修 / 未修”：培养方案里所有同名且学分非空的记录放在同一个候选池一起比对。", fontSize = 12.sp)
                        Text("② 同名记录学分全部一样 → 视为同一门课，直接用该学分（哪怕课程编号不同也合并）。", fontSize = 12.sp)
                        Text("③ 同名记录学分不同 → 按开设学期吻合（+50）与总学时吻合（相等 +40、差≤2 加 +15，实践环节不比学时）打分；最高分对应唯一学分且严格领先、得分≥50 才自动定。", fontSize = 12.sp)
                        Text("④ 学分不同且打分拉不开差距 → 预览页标“需确认候选”，列出候选芯片与明细供你点选，也可直接改学分。", fontSize = 12.sp)
                        Text("⑤ 培养方案未收录或学分缺失的课留空，绝不编造；可在本页点「手动添加课程」补进方案库（仅名称必填，添加后立即参与重算）。", fontSize = 12.sp)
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
                    Text("• 版本 v0.1.2 · 原生 Kotlin + Jetpack Compose + Room · minSdk 26 / targetSdk 35", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

    if (showAddPlanDialog) {
        AddPlanCourseDialog(
            onDismiss = { showAddPlanDialog = false },
            onSave = { name, credit, code, hours, terms, category ->
                vm.addManualPlanCourse(name, credit, code, hours, terms, category) {
                    showAddPlanDialog = false
                }
            }
        )
    }
}

@Composable
private fun AddPlanCourseDialog(
    onDismiss: () -> Unit,
    onSave: (name: String, credit: String, code: String, hours: String, terms: String, category: String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var credit by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var hours by remember { mutableStateOf("") }
    var terms by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("手动添加") }

    val nameValid = name.trim().isNotEmpty()
    val creditValid = credit.isBlank() || GpaCalculator.parseCredit(credit) != null
    val hoursVal = hours.trim().toDoubleOrNull()
    val hoursValid = hours.isBlank() || (hoursVal != null && hoursVal in 0.0..1000.0)
    val termsValid = terms.isBlank() || terms.all { it.isDigit() || it == ',' || it == '，' || it == '、' || it == '-' || it == ' ' || it == '~' }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("手动添加培养方案课程") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("仅「课程名称」为必填项，其余都可以留空。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("课程名称 *（必填）") },
                    placeholder = { Text("如：党史 / 公选课名称") },
                    singleLine = true,
                    isError = name.isNotEmpty() && !nameValid,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = credit,
                        onValueChange = { credit = it },
                        label = { Text("学分（选填）") },
                        singleLine = true,
                        isError = !creditValid,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = hours,
                        onValueChange = { hours = it },
                        label = { Text("总学时（选填）") },
                        singleLine = true,
                        isError = !hoursValid,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }
                if (!creditValid) Text("学分请输入 0～50 的数字（可留空）", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                if (!hoursValid) Text("学时请输入 0～1000 的数字（可留空）", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it },
                    label = { Text("课程编号（选填）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = terms,
                    onValueChange = { terms = it },
                    label = { Text("开设学期（选填，如 3 或 2,4）") },
                    singleLine = true,
                    isError = !termsValid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                if (!termsValid) Text("开设学期只填数字和逗号，如 3 或 2,4", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                OutlinedTextField(
                    value = category,
                    onValueChange = { category = it },
                    label = { Text("分类标签（选填）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("保存后会立即按新学分库重算未锁定课程学分（例如直接给课表里的同名课补上刚填的学分）；以后重新导入培养方案文件也不会删掉手动添加的行。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            Button(
                enabled = nameValid && creditValid && hoursValid && termsValid,
                onClick = { onSave(name, credit, code, hours, terms, category) }
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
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
