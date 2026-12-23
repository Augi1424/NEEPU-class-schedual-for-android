package com.augi.schedule.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.augi.schedule.domain.CreditFormat
import com.augi.schedule.domain.CreditMatchStatus
import com.augi.schedule.domain.ParsedCourse
import com.augi.schedule.domain.ScheduleLogic
import com.augi.schedule.domain.WeekCodec
import java.time.LocalDate

@Composable
fun ImportPreviewHost(vm: MainViewModel, modifier: Modifier = Modifier) {
    val state by vm.importPreview.collectAsStateWithLifecycle()
    when (val s = state) {
        is ImportPreviewUi.Schedule -> SchedulePreviewPage(s, vm, modifier)
        is ImportPreviewUi.Plan -> PlanPreviewPage(s, vm, modifier)
        null -> Unit
    }
}

@Composable
private fun PreviewScaffold(
    title: String,
    onDismiss: () -> Unit,
    confirmLabel: String,
    confirmEnabled: Boolean,
    onConfirm: () -> Unit,
    headerExtra: @Composable (RowScope.() -> Unit)? = null,
    content: LazyListScope.() -> Unit
) {
    Surface(modifier = Modifier.fillMaxSize().safeDrawingPadding(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().height(56.dp).background(MaterialTheme.colorScheme.surface).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) { Icon(Icons.Default.ArrowBack, contentDescription = "返回") }
                Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                headerExtra?.invoke(this)
                TextButton(onClick = onDismiss) { Text("取消") }
            }
            HorizontalDivider()
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content
            )
            HorizontalDivider()
            Surface(shadowElevation = 4.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth().imePadding().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(onClick = onConfirm, enabled = confirmEnabled, modifier = Modifier.fillMaxWidth()) {
                        Text(confirmLabel)
                    }
                }
            }
        }
    }
}

@Composable
private fun SchedulePreviewPage(cur: ImportPreviewUi.Schedule, vm: MainViewModel, modifier: Modifier) {
    val semesters by vm.semesters.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val totalFixedSlots = cur.parsed.courses.sumOf { it.slots.size }
    val totalVisits = cur.parsed.courses.sumOf { it.occurrenceCount }
    val unscheduledCount = cur.parsed.courses.count { it.unscheduledWeeks.isNotEmpty() && it.slots.isEmpty() }

    PreviewScaffold(
        title = "课表导入预览",
        onDismiss = { vm.dismissImportPreview() },
        confirmLabel = if (cur.isSaving) "正在导入…" else "确认导入（${cur.parsed.courses.size} 门课）",
        confirmEnabled = !cur.isSaving,
        onConfirm = { vm.confirmScheduleImport() }
    ) {
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("文件：${cur.fileName}", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Text(
                        "识别类型：${if (cur.parsed.isFlatCsv) "明细行 CSV" else "星期网格课表（含合并单元格与备注）"}",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!cur.parsed.className.isNullOrBlank()) {
                        Text("班级：${cur.parsed.className}　学期：${cur.parsed.termCode ?: "未标注"}", fontSize = 12.sp)
                    }
                    Text("共 $totalFixedSlots 个固定时段、展开后约 $totalVisits 次课；时间待定课程 $unscheduledCount 门", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("导入目标与校历设置", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    OutlinedTextField(
                        value = cur.termCodeInput,
                        onValueChange = { vm.updatePreviewTermCode(it) },
                        label = { Text("目标学期代码（相同代码会合并重导）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        trailingIcon = {
                            TextButton(onClick = { vm.applyPreviewTermCodeAndRematch(cur.termCodeInput) }) {
                                Text("重算", fontSize = 11.sp)
                            }
                        }
                    )
                    if (semesters.isNotEmpty()) {
                        Text("已有学期（点一下直接合并到该学期）：", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            semesters.forEach { s ->
                                FilterChip(
                                    selected = cur.termCodeInput == s.termCode,
                                    onClick = { vm.applyPreviewTermCodeAndRematch(s.termCode) },
                                    label = { Text(s.termCode, fontSize = 11.sp) }
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = cur.cohortYearText,
                        onValueChange = { vm.setPreviewCohortYear(it.filter { ch -> ch.isDigit() }.take(4)) },
                        label = { Text("入学年份（用于换算第几学期）") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    val cohort = cur.cohortYearText.toIntOrNull() ?: vm.planCohortYear.collectAsStateWithLifecycle().value
                    val relTerm = ScheduleLogic.relativeTermOf(cur.termCodeInput, cohort)
                    Text("当前按入学年份换算为第 ${relTerm?.toString() ?: "?"} 学期，用于匹配培养方案开设学期", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

                    Text("第 1 周周一：${cur.week1MondayText.ifBlank { "未设置" }}", fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            val initial = parseFlexibleDate(cur.week1MondayText) ?: LocalDate.now()
                            showDatePicker(context, initial) { picked ->
                                val mon = alignMonday(picked)
                                vm.setPreviewWeek1Monday(formatEpochDay(mon.toEpochDay()))
                            }
                        }) { Text("选择日期") }
                        if (cur.week1MondayText.isNotBlank()) {
                            TextButton(onClick = { vm.setPreviewWeek1Monday("") }) { Text("清除") }
                        }
                    }
                    Text("文件本身不含第 1 周日期；选了之后可自动定位“本周”、显示每日日期并计算日程与课程冲突。非周一日期会自动对齐所在周周一。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

                    OutlinedTextField(
                        value = cur.totalWeeksText,
                        onValueChange = { vm.setPreviewTotalWeeks(it.filter { ch -> ch.isDigit() }.take(2)) },
                        label = { Text("学期总周数（默认 20）") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    HorizontalDivider()
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text("完全排除培养方案中的“已修”记录", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text("关闭（默认）：未修优先，同名全部已修才回退参考；开启：绝不采用已修记录", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = cur.strictExcludeCompleted, onCheckedChange = { vm.setPreviewStrictExclude(it) })
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text("覆盖重建该学期课表", fontSize = 13.sp)
                            Text("默认关闭（保护手动修改）；开启会删除该学期原有课程及手动调整", fontSize = 11.sp, color = if (cur.replaceAll) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = cur.replaceAll, onCheckedChange = { vm.setPreviewReplaceAll(it) })
                    }
                }
            }
        }

        item {
            OutlinedButton(onClick = { vm.resetPreviewAutoCredits() }, modifier = Modifier.fillMaxWidth()) {
                Text("清除预览手动改动，全部重新自动匹配学分")
            }
        }

        if (cur.parsed.warnings.isNotEmpty()) {
            item {
                Card(
                    Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("解析提醒（${cur.parsed.warnings.size} 条）", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        cur.parsed.warnings.forEach { w -> Text("• $w", fontSize = 12.sp) }
                    }
                }
            }
        }

        if (cur.parsed.infoMessages.isNotEmpty()) {
            item {
                Card(
                    Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f))
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("去重与备注合并说明（${cur.parsed.infoMessages.size} 条）", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        cur.parsed.infoMessages.forEach { w -> Text("• $w", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
        }

        item {
            Text("逐门核对学分（可直接改数字或点候选芯片）", fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
        }

        items(cur.parsed.courses, key = { it.originKey }) { pc ->
            CoursePreviewCreditCard(pc, cur, vm)
        }
    }
}

@Composable
private fun CoursePreviewCreditCard(pc: ParsedCourse, cur: ImportPreviewUi.Schedule, vm: MainViewModel) {
    val m = cur.matches[pc.originKey]
    val creditStr = cur.creditText[pc.originKey] ?: ""
    val creditInvalid = creditStr.isNotBlank() && creditStr.toDoubleOrNull() == null
    val status = m?.status

    val badgeText = when (status) {
        CreditMatchStatus.AUTO_UNIQUE -> "唯一自动"
        CreditMatchStatus.AUTO_SAME_CREDIT -> "同未修学分"
        CreditMatchStatus.AUTO_SCORED -> "打分匹配"
        CreditMatchStatus.COMPLETED_FALLBACK -> "已修回退"
        CreditMatchStatus.AMBIGUOUS -> "需确认候选"
        CreditMatchStatus.NOT_IN_PLAN -> "方案未收录"
        CreditMatchStatus.ALL_COMPLETED_EXCLUDED -> "已修已排除"
        null -> "手动/未导入方案"
    }
    val isWarn = status == CreditMatchStatus.AMBIGUOUS || status == CreditMatchStatus.ALL_COMPLETED_EXCLUDED || status == CreditMatchStatus.NOT_IN_PLAN || (creditStr.isBlank())

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(pc.name, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                Text(
                    if (pc.origin == com.augi.schedule.domain.CourseOrigin.FOOTER_NOTE) "集中实践" else "${pc.slots.size} 时段 · ${pc.inferredHours}学时",
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            val slotSummary = pc.slots.take(6).joinToString("；") { s ->
                "${ScheduleLogic.dayLabel(s.dayOfWeek)} ${ScheduleLogic.sectionLabel(s.startSection, s.endSection)}(${WeekCodec.formatRanges(s.weeks, ",")})" +
                    (if (!s.room.isNullOrBlank()) " @${s.room}" else "")
            }
            if (slotSummary.isNotEmpty()) {
                Text(slotSummary + (if (pc.slots.size > 6) " 等" else ""), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (pc.unscheduledWeeks.isNotEmpty()) {
                Text("未固定时段周次：${WeekCodec.formatRanges(pc.unscheduledWeeks)}周${if (!pc.defaultTeacher.isNullOrBlank()) " · ${pc.defaultTeacher}" else ""}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = creditStr,
                    onValueChange = { vm.setPreviewCourseCredit(pc.originKey, it) },
                    label = { Text("学分") },
                    isError = creditInvalid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.width(112.dp)
                )
                Text(
                    badgeText + (if (pc.originKey in cur.touchedCredits) " · 已改" else ""),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (isWarn) Color(0xFFB34700) else MaterialTheme.colorScheme.primary
                )
            }
            if (m != null && m.reason.isNotBlank()) {
                Text(m.reason, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            val options = ((m?.candidateCredits ?: emptyList()) + (m?.candidates?.map { it.creditValue } ?: emptyList()))
                .distinct().sorted()
            if (options.size > 1) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("候选：", fontSize = 11.sp)
                    options.forEach { v ->
                        val selected = creditStr.toDoubleOrNull()?.let { kotlin.math.abs(it - v) < 1e-6 } ?: false
                        FilterChip(
                            selected = selected,
                            onClick = { vm.applyPreviewCandidateCredit(pc.originKey, v) },
                            label = { Text(CreditFormat.format(v), fontSize = 11.sp) }
                        )
                    }
                }
            }

            if (status == CreditMatchStatus.AMBIGUOUS || status == CreditMatchStatus.ALL_COMPLETED_EXCLUDED) {
                m?.candidates?.take(5)?.forEach { c ->
                    val p = c.planCourse
                    Text(
                        "• 编号 ${p.courseCode} · ${CreditFormat.format(c.creditValue)}学分 · 学期 ${p.openTerms.joinToString(",")} · 学时 ${p.totalHours?.let { CreditFormat.format(it) } ?: "?"} · ${if (p.isCompleted) p.completionStatus else "未修"}",
                        fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun PlanPreviewPage(cur: ImportPreviewUi.Plan, vm: MainViewModel, modifier: Modifier) {
    PreviewScaffold(
        title = "培养方案导入预览",
        onDismiss = { vm.dismissImportPreview() },
        confirmLabel = if (cur.isSaving) "正在导入…" else "确认替换学分库（${cur.parsed.courses.size} 条）",
        confirmEnabled = !cur.isSaving,
        onConfirm = { vm.confirmPlanImport() }
    ) {
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("文件：${cur.fileName}", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Text("标题：${cur.parsed.title}", fontSize = 12.sp)
                    Text("适用年级：${cur.parsed.cohortYear?.let { "${it}级" } ?: "未识别"} · 有效课程明细 ${cur.parsed.courses.size} 条（已跳过小计/合计/横幅 ${cur.parsed.skippedSummaryRows} 行）", fontSize = 12.sp)
                    val completed = cur.parsed.courses.count { it.isCompleted }
                    Text("其中已标“已修” $completed 条，其余 ${cur.parsed.courses.size - completed} 条未标已修", fontSize = 12.sp)
                    Text("确认后会整体替换培养方案库，并自动重算所有未手动锁定学分的课程；你手动改过学分的课程不会被覆盖。", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("完全排除培养方案中的“已修”记录", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text("开启后严格只取未修记录；默认关闭（未修优先，全已修才回退）", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = cur.strictExcludeCompleted, onCheckedChange = { vm.setPlanPreviewStrict(it) })
                }
            }
        }

        if (cur.parsed.warnings.isNotEmpty()) {
            item {
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                    Column(Modifier.padding(12.dp)) {
                        Text("提醒（${cur.parsed.warnings.size}）", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        cur.parsed.warnings.take(20).forEach { Text("• $it", fontSize = 11.sp) }
                    }
                }
            }
        }

        item { Text("课程明细预览（可核对学分与已修状态）", fontWeight = FontWeight.Bold, fontSize = 14.sp) }

        items(cur.parsed.courses, key = { it.sourceRow }) { c ->
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(c.name, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text(
                            "编号 ${c.courseCode} · 开设学期 ${c.openTerms.joinToString(",")} · 总学时 ${c.totalHours?.let { CreditFormat.format(it) } ?: "?"}",
                            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(if (c.credit != null) "${CreditFormat.format(c.credit)} 学分" else "学分空", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text(if (c.isCompleted) c.completionStatus else "未修", fontSize = 10.sp, color = if (c.isCompleted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
