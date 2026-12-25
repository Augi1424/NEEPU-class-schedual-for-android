package com.augi.schedule.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.augi.schedule.data.db.SectionTimeEntity
import com.augi.schedule.data.db.SemesterEntity
import com.augi.schedule.domain.CreditFormat
import com.augi.schedule.domain.ReminderLogic
import com.augi.schedule.domain.ScheduleLogic
import com.augi.schedule.domain.WeekCodec
import com.augi.schedule.notify.NotificationHelper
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
    val sectionRemindStarts by vm.settings.sectionRemindStartSections.collectAsStateWithLifecycle()
    val sectionRemindEnds by vm.settings.sectionRemindEndSections.collectAsStateWithLifecycle()
    val sectionRemindAdvance by vm.settings.sectionRemindAdvanceMinutes.collectAsStateWithLifecycle()

    val themeMode by vm.settings.themeMode.collectAsStateWithLifecycle()
    val showCredits by vm.settings.showCreditsOnCard.collectAsStateWithLifecycle()
    val showWeekend by vm.settings.showWeekend.collectAsStateWithLifecycle()
    val defaultCohort by vm.settings.defaultCohortYear.collectAsStateWithLifecycle()

    var query by remember { mutableStateOf("") }
    var showSemDialog by remember { mutableStateOf(false) }
    var showSectionDialog by remember { mutableStateOf(false) }
    var showSectionRemindDialog by remember { mutableStateOf(false) }
    var showAddPlanDialog by remember { mutableStateOf(false) }
    var showRules by rememberSaveable { mutableStateOf(false) }
    var showPlanDetail by rememberSaveable { mutableStateOf(false) }
    var showPrivacyInfo by rememberSaveable { mutableStateOf(false) }
    var cohortInput by remember { mutableStateOf(defaultCohort.toString()) }

    // 权限状态：从系统设置页返回 App 时自动刷新（onResume 递增 permTick）
    var permTick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = object : DefaultLifecycleObserver {
            override fun onResume(owner: LifecycleOwner) { permTick++ }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val notifGranted = remember(permTick) { NotificationHelper.canPostNotifications(context) }
    val exactGranted = remember(permTick) { NotificationHelper.canScheduleExactAlarms(context) }

    val notifPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permTick++
        if (!granted) vm.emitMessage("通知权限未开启，可在系统设置 → 应用 → 我的课表 → 通知中手动开启")
    }
    val openSystemNotifSettings: () -> Unit = {
        try {
            context.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            )
        } catch (_: Exception) {
            try {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
            } catch (_: Exception) { }
        }
    }
    val requestNotifOnSave = rememberNotificationPermissionRequester { granted ->
        if (!granted) vm.emitMessage("通知权限未授予，到点提醒可能无法弹出；可稍后在本页「提醒权限设置」中开启")
    }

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
                    Text("3. 小节上下课时刻与提醒", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    val filled = sectionTimes.count { it.startMinute != null || it.endMinute != null }
                    Text(
                        if (filled > 0) "已设置 $filled 个小节的时间，用于课表时间显示、日程冲突比对和上下课提醒" else "尚未填写作息时刻。App 不预填学校作息，避免编造上下课时间；开启上下课提醒前请先填写对应时刻。",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(onClick = { showSectionDialog = true }, enabled = semester != null) { Text("设置第 1～12 小节时间", fontSize = 12.sp) }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Text("小节上下课提醒（默认不提醒）", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    val remindSummary = buildString {
                        if (sectionRemindStarts.isEmpty() && sectionRemindEnds.isEmpty()) {
                            append("当前未勾选任何小节，不会发上下课提醒。")
                        } else {
                            if (sectionRemindStarts.isNotEmpty()) append("上课提醒：第 ${sectionRemindStarts.sorted().joinToString("、")} 节\n")
                            if (sectionRemindEnds.isNotEmpty()) append("下课提醒：第 ${sectionRemindEnds.sorted().joinToString("、")} 节\n")
                            append(ReminderLogic.remindLabel(sectionRemindAdvance))
                        }
                    }
                    Text(remindSummary, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("仅在该小节当天确实有课（按星期与周次/单双周匹配）且已填对应时刻时提醒；提前量对该次提醒在上课/下课时刻前 N 分钟触发（0 为到点提醒）。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(onClick = { showSectionRemindDialog = true }) { Text("自定义提醒时段与提前时间", fontSize = 12.sp) }
                }
            }
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("4. 提醒权限设置（系统通知与准时触发）", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("系统通知权限", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text(
                                if (notifGranted) "已开启，可在通知栏收到提醒" else "未开启，到点提醒不会弹出通知",
                                fontSize = 11.sp, color = if (notifGranted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                        }
                        if (!notifGranted) {
                            if (Build.VERSION.SDK_INT >= 33) {
                                OutlinedButton(onClick = { notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("去授权", fontSize = 12.sp) }
                            } else {
                                OutlinedButton(onClick = openSystemNotifSettings) { Text("去开启", fontSize = 12.sp) }
                            }
                            Spacer(Modifier.width(4.dp))
                            TextButton(onClick = openSystemNotifSettings) { Text("设置", fontSize = 12.sp) }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("精确闹钟权限（到点分秒不差触发）", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text(
                                if (exactGranted) "已开启：到点准时发提醒" else "未开启：已降级为免权限普通闹钟，到点可能延迟几分钟",
                                fontSize = 11.sp, color = if (exactGranted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (!exactGranted && Build.VERSION.SDK_INT >= 31) {
                            OutlinedButton(onClick = {
                                try {
                                    context.startActivity(
                                        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
                                    )
                                } catch (_: Exception) {
                                    try {
                                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                                    } catch (_: Exception) { }
                                }
                            }) { Text("去开启", fontSize = 12.sp) }
                        }
                    }
                    Text(
                        "若手机系统对后台运行有严格省电限制，建议在系统设置中允许本 App「自启动」与后台运行，避免清理后台后漏提醒。覆盖安装或重启手机后，App 会自动重排已设置的提醒闹钟。",
                        fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(onClick = {
                        vm.onAppForeground()
                        vm.emitMessage("已重新同步全部日程、待办与小节提醒闹钟")
                    }) { Text("立即重新同步全部提醒", fontSize = 12.sp) }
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
                // 默认折叠最小化为一行标题，点击标题行展开详细信息
                Column(
                    if (showPrivacyInfo) Modifier.padding(14.dp) else Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { showPrivacyInfo = !showPrivacyInfo },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("隐私、离线与本版本说明", fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        Text(if (showPrivacyInfo) "收起" else "展开", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                        Icon(
                            imageVector = if (showPrivacyInfo) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = if (showPrivacyInfo) "收起说明" else "展开说明",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (showPrivacyInfo) {
                        Text("• 纯离线：App 不声明 INTERNET 网络权限、不联网，课表、培养方案、成绩完成情况与番茄钟/提醒记录都只保存在本机。", fontSize = 11.sp)
                        Text("• 本地系统通知：v0.1.3 起支持番茄钟到点提醒、日程与待办提前提醒、小节上下课提醒，全部由本机在本地定时发出，无任何远程推送或广告。", fontSize = 11.sp)
                        Text("• 权限用途：POST_NOTIFICATIONS 用于弹系统通知；SCHEDULE_EXACT_ALARM 用于到点精准触发（未授予时自动降级普通闹钟）；RECEIVE_BOOT_COMPLETED 用于重启或覆盖安装后恢复已设闹钟。以上权限均可随时在系统设置关闭，不影响看课表。", fontSize = 11.sp)
                        Text("• 数据保存在 App 私有空间：卸载 App 或清除应用数据会删掉课表/待办/日程/GPA 与提醒设置。重要数据请定期用“导出 CSV”备份课表。", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                        Text("• 版本 v0.1.3 · 原生 Kotlin + Jetpack Compose + Room · minSdk 26 / targetSdk 35", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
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

    if (showSectionRemindDialog) {
        SectionRemindDialog(
            initialStarts = sectionRemindStarts,
            initialEnds = sectionRemindEnds,
            initialAdvance = sectionRemindAdvance,
            sectionTimes = sectionTimes,
            onDismiss = { showSectionRemindDialog = false },
            onSave = { starts, ends, adv ->
                if (starts.isNotEmpty() || ends.isNotEmpty()) requestNotifOnSave()
                vm.saveSectionRemindConfig(starts, ends, adv)
                showSectionRemindDialog = false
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

/**
 * 小节上下课时间设置弹窗（修复版）：
 * 1. 开始与结束时间各自都有「选」按钮弹系统时间选择器（旧版结束时间漏了「选」按钮只能手敲）；
 * 2. 使用宽屏 Dialog，取消默认 58dp 最小按钮宽度，结束输入框不再被挤压；
 * 3. 「保存/取消」固定在弹窗底部，不随软键盘弹起被挤出屏幕；
 * 4. 手输支持 08:45 / 8:45 / 845 等格式并即时标红出错的具体行。
 */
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

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.95f).fillMaxHeight(0.88f),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp)) {
                Text("小节上下课时间", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Spacer(Modifier.height(4.dp))
                Text("开始、结束都可点「选」挑时间或直接输入（如 08:45、8:45、845）。上下课可单独设置，全部留空点保存即清空。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (sec in 1..12) {
                        val pair = values[sec] ?: Pair("", "")
                        val aMin = if (pair.first.isBlank()) null else ScheduleLogic.parseFlexibleTimeInput(pair.first)
                        val bMin = if (pair.second.isBlank()) null else ScheduleLogic.parseFlexibleTimeInput(pair.second)
                        val aBad = pair.first.isNotBlank() && aMin == null
                        val bBad = pair.second.isNotBlank() && bMin == null
                        val orderBad = aMin != null && bMin != null && bMin <= aMin

                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("第${sec}节", modifier = Modifier.width(40.dp), fontSize = 12.sp, maxLines = 1)

                            OutlinedTextField(
                                value = pair.first,
                                onValueChange = { t ->
                                    values = values + (sec to Pair(t.take(6), pair.second))
                                },
                                placeholder = { Text("开始", fontSize = 12.sp) },
                                textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp),
                                isError = aBad || orderBad,
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = {
                                    val init = ScheduleLogic.parseFlexibleTimeInput(pair.first) ?: 8 * 60
                                    showTimePicker(context, init) { m ->
                                        values = values + (sec to Pair(ScheduleLogic.formatMinutes(m), pair.second))
                                    }
                                },
                                modifier = Modifier.defaultMinSize(minWidth = 1.dp, minHeight = 1.dp),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                            ) { Text("选", fontSize = 12.sp) }

                            OutlinedTextField(
                                value = pair.second,
                                onValueChange = { t ->
                                    values = values + (sec to Pair(pair.first, t.take(6)))
                                },
                                placeholder = { Text("结束", fontSize = 12.sp) },
                                textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp),
                                isError = bBad || orderBad,
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = {
                                    val base = ScheduleLogic.parseFlexibleTimeInput(pair.second)
                                        ?: (((ScheduleLogic.parseFlexibleTimeInput(pair.first) ?: (8 * 60)) + 45).coerceAtMost(23 * 60 + 59))
                                    showTimePicker(context, base) { m ->
                                        values = values + (sec to Pair(pair.first, ScheduleLogic.formatMinutes(m)))
                                    }
                                },
                                modifier = Modifier.defaultMinSize(minWidth = 1.dp, minHeight = 1.dp),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                            ) { Text("选", fontSize = 12.sp) }
                        }
                    }
                }

                if (error != null) {
                    Text(error!!, color = MaterialTheme.colorScheme.error, fontSize = 12.sp, modifier = Modifier.padding(bottom = 4.dp))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = {
                        values = (1..12).associateWith { Pair("", "") }
                        error = null
                    }) { Text("全部清空", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = {
                        val out = ArrayList<SectionTimeEntity>()
                        var bad: String? = null
                        for (sec in 1..12) {
                            val (aText, bText) = values[sec] ?: Pair("", "")
                            val a = if (aText.isBlank()) null else ScheduleLogic.parseFlexibleTimeInput(aText)
                            val b = if (bText.isBlank()) null else ScheduleLogic.parseFlexibleTimeInput(bText)
                            if ((aText.isNotBlank() && a == null) || (bText.isNotBlank() && b == null)) {
                                bad = "第 $sec 节时间格式不对（如 08:45 或 845，小时 0～23、分钟 0～59）"
                                break
                            }
                            if (a != null && b != null && b <= a) {
                                bad = "第 $sec 节结束时间需晚于开始时间（当前 $aText → $bText）"
                                break
                            }
                            if (a != null || b != null) {
                                out.add(SectionTimeEntity(semesterId = 0L, sectionNo = sec, startMinute = a, endMinute = b))
                            }
                        }
                        if (bad != null) error = bad else onSave(out)
                    }) { Text("保存") }
                }
            }
        }
    }
}

/** 小节上下课提醒配置弹窗：默认全不勾选（不提醒），自定义需要提醒的小节（上课/下课）与提前分钟数。 */
@Composable
private fun SectionRemindDialog(
    initialStarts: Set<Int>,
    initialEnds: Set<Int>,
    initialAdvance: Int,
    sectionTimes: List<SectionTimeEntity>,
    onDismiss: () -> Unit,
    onSave: (Set<Int>, Set<Int>, Int) -> Unit
) {
    var startSet by remember { mutableStateOf(initialStarts) }
    var endSet by remember { mutableStateOf(initialEnds) }
    var advText by remember { mutableStateOf(initialAdvance.toString()) }
    var error by remember { mutableStateOf<String?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.95f).fillMaxHeight(0.88f),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp)) {
                Text("小节上下课提醒设置", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text("默认不提醒。勾选需要提醒的小节（上课 / 下课可分别勾选），并设置提前多少分钟发系统通知。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))

                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("提前时间（分钟，0 表示到点提醒）", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = advText,
                            onValueChange = { advText = it.filter { ch -> ch.isDigit() }.take(3) },
                            label = { Text("分钟", fontSize = 11.sp) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.width(96.dp)
                        )
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf(0, 5, 10, 15, 20).forEach { m ->
                                FilterChip(
                                    selected = advText.toIntOrNull() == m,
                                    onClick = { advText = m.toString() },
                                    label = { Text(if (m == 0) "准时" else "$m 分", fontSize = 11.sp) }
                                )
                            }
                        }
                    }
                    Text(
                        "说明：只有在勾选的小节当天确实排了课（按学期第 1 周周一与课程周次、单双周计算）且填了对应上课/下课时刻时才提醒；没课的小节不会响。",
                        fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    HorizontalDivider()
                    for (sec in 1..12) {
                        val t = sectionTimes.firstOrNull { it.sectionNo == sec }
                        val timeRange = when {
                            t?.startMinute != null && t.endMinute != null -> "${ScheduleLogic.formatMinutes(t.startMinute)}-${ScheduleLogic.formatMinutes(t.endMinute)}"
                            t?.startMinute != null -> "${ScheduleLogic.formatMinutes(t.startMinute)} 起"
                            t?.endMinute != null -> "至 ${ScheduleLogic.formatMinutes(t.endMinute)}"
                            else -> "时刻未填"
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.weight(1f)) {
                                Text("第 $sec 节", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                Text(timeRange, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            FilterChip(
                                selected = sec in startSet,
                                onClick = { startSet = if (sec in startSet) startSet - sec else startSet + sec },
                                label = { Text("上课提醒", fontSize = 12.sp) },
                                modifier = Modifier.width(100.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            FilterChip(
                                selected = sec in endSet,
                                onClick = { endSet = if (sec in endSet) endSet - sec else endSet + sec },
                                label = { Text("下课提醒", fontSize = 12.sp) },
                                modifier = Modifier.width(100.dp)
                            )
                        }
                    }
                }

                if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error, fontSize = 12.sp, modifier = Modifier.padding(bottom = 4.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { startSet = emptySet(); endSet = emptySet() }) { Text("清空勾选", fontSize = 12.sp) }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = {
                        val adv = advText.trim().toIntOrNull()
                        if (adv == null || adv !in 0..ReminderLogic.MAX_SECTION_ADVANCE_MIN) {
                            error = "提前分钟数请输入 0～${ReminderLogic.MAX_SECTION_ADVANCE_MIN} 之间的整数"
                        } else {
                            onSave(startSet, endSet, adv)
                        }
                    }) { Text("保存") }
                }
            }
        }
    }
}
