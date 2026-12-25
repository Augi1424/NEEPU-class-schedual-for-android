package com.augi.schedule.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.augi.schedule.data.db.CourseEntity
import com.augi.schedule.data.db.CourseSlotEntity
import com.augi.schedule.data.db.SectionTimeEntity
import com.augi.schedule.domain.CreditFormat
import com.augi.schedule.domain.ScheduleLogic
import com.augi.schedule.domain.WeekCodec
import com.augi.schedule.domain.assignLanes
import java.time.LocalDate
import kotlin.math.roundToInt

private data class ActiveBlock(val course: CourseEntity, val slot: CourseSlotEntity)

@Composable
fun TimetableScreen(
    vm: MainViewModel,
    onImportSchedule: () -> Unit,
    onImportPlan: () -> Unit,
    onExportCsv: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semesters by vm.semesters.collectAsStateWithLifecycle()
    val semester by vm.activeSemester.collectAsStateWithLifecycle()
    val courses by vm.courses.collectAsStateWithLifecycle()
    val slots by vm.slots.collectAsStateWithLifecycle()
    val sectionTimes by vm.sectionTimes.collectAsStateWithLifecycle()
    val planCourses by vm.planCourses.collectAsStateWithLifecycle()
    val selectedWeek by vm.selectedWeek.collectAsStateWithLifecycle()
    val showCredits by vm.settings.showCreditsOnCard.collectAsStateWithLifecycle()
    val showWeekend by vm.settings.showWeekend.collectAsStateWithLifecycle()

    var detailCourseId by remember { mutableStateOf<Long?>(null) }
    var editingCourse by remember { mutableStateOf<CourseEntity?>(null) }
    var showCreateCourse by remember { mutableStateOf(false) }
    var slotDialogState by remember { mutableStateOf<SlotDialogArgs?>(null) }
    var practiceExpanded by rememberSaveable(semester?.id) { mutableStateOf(false) }

    val totalWeeks = semester?.totalWeeks ?: 20
    val visibleDays = if (showWeekend) (1..7).toList() else (1..5).toList()

    val weekendCount = remember(slots, selectedWeek, showWeekend) {
        if (showWeekend) 0 else slots.count { it.dayOfWeek >= 6 && selectedWeek in WeekCodec.decode(it.weeksCsv) }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // 顶部学期与操作栏
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SimpleDropdown(
                selectedLabel = semester?.termCode ?: "未选择学期",
                options = semesters.map { it.id to it.termCode },
                onSelect = { vm.selectSemester(it) },
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(4.dp))
            TextButton(onClick = onImportSchedule) { Text("导入", fontSize = 13.sp) }
            IconButton(onClick = { showCreateCourse = true }) {
                Icon(Icons.Default.Add, contentDescription = "手动添加课程")
            }
        }

        // 周次横向条
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { vm.jumpToCurrentWeek() }) {
                Text("回到本周", fontSize = 12.sp)
            }
            val listState = rememberLazyListState()
            LaunchedEffect(selectedWeek, totalWeeks) {
                val target = (selectedWeek - 2).coerceAtLeast(0)
                listState.scrollToItem(target.coerceAtMost((totalWeeks - 1).coerceAtLeast(0)))
            }
            LazyRow(state = listState, modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items((1..totalWeeks).toList()) { w ->
                    val isSelected = w == selectedWeek
                    val isRealToday = semester?.week1MondayEpochDay?.let { ep ->
                        ScheduleLogic.weekNumberOfDate(LocalDate.ofEpochDay(ep), LocalDate.now()) == w
                    } ?: false
                    FilterChip(
                        selected = isSelected,
                        onClick = { vm.selectedWeek.value = w },
                        label = {
                            Text(
                                if (isRealToday) "${w}周·今" else "${w}周",
                                fontSize = 12.sp
                            )
                        }
                    )
                }
            }
        }

        if (semester?.week1MondayEpochDay == null && courses.isNotEmpty()) {
            Text(
                "提示：尚未设置第 1 周周一，当前按所选第 $selectedWeek 周查看；设置后可自动定位今天第几周",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp)
            )
        }

        if (weekendCount > 0) {
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp).clickable { vm.settings.setShowWeekend(true) },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
            ) {
                Text(
                    "本周末有课（周六/周日共 $weekendCount 个时段），当前只显示 5 天 · 点此切回 7 天",
                    fontSize = 12.sp,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        if (planCourses.isEmpty() && courses.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("未导入培养方案，部分学分可能未填", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                TextButton(onClick = onImportPlan) { Text("导入培养方案", fontSize = 11.sp) }
            }
        }

        // 本周集中实践（时间未固定）：默认折叠为一行简要摘要，点按展开/收起
        val weekUnscheduled = courses.filter { selectedWeek in WeekCodec.decode(it.unscheduledWeeksCsv) }
        if (weekUnscheduled.isNotEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f))
            ) {
                Column(if (practiceExpanded) Modifier.padding(10.dp) else Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { practiceExpanded = !practiceExpanded },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "本周集中实践 · ${weekUnscheduled.size}项（时间未固定）",
                                fontWeight = FontWeight.Bold,
                                fontSize = if (practiceExpanded) 13.sp else 12.sp
                            )
                            if (!practiceExpanded) {
                                val brief = weekUnscheduled.joinToString("、") { c ->
                                    val creditTxt = c.credit?.let { "${CreditFormat.format(it)}分" } ?: "学分?"
                                    "${c.name}($creditTxt)"
                                }
                                Text(
                                    brief,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(if (practiceExpanded) "收起" else "展开", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                        Icon(
                            imageVector = if (practiceExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = if (practiceExpanded) "收起集中实践" else "展开集中实践",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (practiceExpanded) {
                        weekUnscheduled.forEach { c ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    val creditTxt = if (c.credit != null) "${CreditFormat.format(c.credit)}学分" else "学分未填"
                                    Text(c.name, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                                    val teacher = c.defaultTeacher ?: "教师未标"
                                    val weeksText = WeekCodec.formatRanges(WeekCodec.decode(c.unscheduledWeeksCsv))
                                    Text("$creditTxt · $teacher · ${weeksText}周", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                TextButton(onClick = {
                                    slotDialogState = SlotDialogArgs(
                                        courseId = c.id,
                                        initial = null,
                                        prefillWeeks = WeekCodec.formatRanges(WeekCodec.decode(c.unscheduledWeeksCsv), ","),
                                        clearUnscheduledOnSave = true
                                    )
                                }) { Text("补固定时段", fontSize = 12.sp) }
                            }
                        }
                    }
                }
            }
        }

        if (courses.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth().weight(1f).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("还没有课程", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text("支持学校企业微信导出的 .xls 或 .csv 课表；导入时可在预览页核对周次、学分和第 1 周日期。", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = onImportSchedule) { Text("导入课表 .xls/.csv") }
                    OutlinedButton(onClick = { showCreateCourse = true }) { Text("手动加课") }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextButton(onClick = onImportPlan) { Text("导入培养方案（算学分）") }
                    TextButton(onClick = onExportCsv) { Text("导出 CSV") }
                }
            }
        } else {
            val maxSection = maxOf(10, slots.maxOfOrNull { it.endSection } ?: 10).coerceAtMost(20)
            val rowHeight = 58.dp
            val bigAxisWidth = 28.dp
            val axisWidth = 32.dp // 小节号列宽；其左边新增一列跨两行合并的大节表头
            val totalAxisWidth = bigAxisWidth + axisWidth
            val scrollState = rememberScrollState()
            val gridBoxHeight = rowHeight * maxSection

            val activeBlocks = remember(courses, slots, selectedWeek, visibleDays) {
                val map = courses.associateBy { it.id }
                slots.filter { selectedWeek in WeekCodec.decode(it.weeksCsv) && it.dayOfWeek in visibleDays }
                    .mapNotNull { s -> map[s.courseId]?.let { ActiveBlock(it, s) } }
            }

            val today = LocalDate.now()
            val todayDayOfWeek = today.dayOfWeek.value
            val latestSelectedWeek by rememberUpdatedState(selectedWeek)
            val haptics = LocalHapticFeedback.current
            val swipeDensity = LocalDensity.current

            // 左右滑动切换周次：左滑下一周、右滑上一周；只认水平方向位移，不干扰上下滚动与点击卡片
            val gridSwipeModifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .pointerInput(semester?.id, totalWeeks) {
                    val thresholdPx = minOf(size.width * 0.2f, with(swipeDensity) { 56.dp.toPx() })
                    var dragX = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { dragX = 0f },
                        onDragCancel = { dragX = 0f },
                        onDragEnd = {
                            val cur = latestSelectedWeek
                            val target = ScheduleLogic.weekAfterHorizontalSwipe(
                                currentWeek = cur,
                                totalWeeks = totalWeeks,
                                totalDragX = dragX,
                                thresholdPx = thresholdPx
                            )
                            if (target != cur) {
                                vm.selectedWeek.value = target
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            dragX = 0f
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            dragX += dragAmount
                        }
                    )
                }

            BoxWithConstraints(modifier = gridSwipeModifier) {
                val density = LocalDensity.current
                val totalPx = constraints.maxWidth
                val bigAxisPx = with(density) { bigAxisWidth.toPx() }.roundToInt()
                val totalAxisPx = with(density) { totalAxisWidth.toPx() }.roundToInt()
                val dayWidthPx = ((totalPx - totalAxisPx).coerceAtLeast(visibleDays.size)) / visibleDays.size
                val bigAxisDp = with(density) { bigAxisPx.toDp() }
                val secAxisDp = with(density) { (totalAxisPx - bigAxisPx).toDp() }
                val totalAxisDp = with(density) { totalAxisPx.toDp() }
                val colDp = with(density) { dayWidthPx.toDp() }
                val dividerColor = MaterialTheme.colorScheme.outlineVariant

                Column(Modifier.fillMaxSize()) {
                    // 固定星期表头
                    Row(modifier = Modifier.fillMaxWidth().height(40.dp).background(MaterialTheme.colorScheme.surface)) {
                        Row(modifier = Modifier.width(totalAxisDp).fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.width(bigAxisDp).fillMaxHeight(), contentAlignment = Alignment.Center) {
                                Text("大", fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Box(Modifier.width(secAxisDp).fillMaxHeight(), contentAlignment = Alignment.Center) {
                                Text("节", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        visibleDays.forEach { day ->
                            val isToday = day == todayDayOfWeek
                            val dateText = semester?.week1MondayEpochDay?.let { ep ->
                                formatShortDate(ScheduleLogic.dateForSlot(LocalDate.ofEpochDay(ep), selectedWeek, day))
                            } ?: ""
                            Column(
                                modifier = Modifier.width(colDp).fillMaxHeight()
                                    .background(if (isToday) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surface),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Text("周${dayCnShort(day)}", fontSize = 12.sp, fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
                                if (dateText.isNotEmpty()) {
                                    Text(dateText, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                }
                            }
                        }
                    }
                    HorizontalDivider()

                    Box(modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(scrollState)) {
                        Box(modifier = Modifier.fillMaxWidth().height(gridBoxHeight)) {
                            // 背景网格与小节号列（左侧预留大节列宽度）
                            Column(modifier = Modifier.fillMaxWidth().height(gridBoxHeight)) {
                                for (sec in 1..maxSection) {
                                    Row(modifier = Modifier.fillMaxWidth().height(rowHeight)) {
                                        Spacer(Modifier.width(bigAxisDp).fillMaxHeight())
                                        Box(
                                            modifier = Modifier.width(secAxisDp).fillMaxHeight()
                                                .border(width = 0.5.dp, color = dividerColor),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            val t = sectionTimes.firstOrNull { it.sectionNo == sec }?.startMinute
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text("$sec", fontSize = 10.sp, fontWeight = if (sec % 2 == 1) FontWeight.Bold else FontWeight.Normal)
                                                if (t != null) {
                                                    Text(ScheduleLogic.formatMinutes(t), fontSize = 7.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                            }
                                        }
                                        repeat(visibleDays.size) {
                                            val isBigEnd = sec % 2 == 0
                                            Box(
                                                modifier = Modifier.width(colDp).fillMaxHeight()
                                                    .border(width = if (isBigEnd) 1.dp else 0.4.dp, color = dividerColor)
                                            )
                                        }
                                    }
                                }
                            }

                            // 左侧大节合并表头：1、2 节合并为第一大节，3、4 节合并为第二大节，依此类推（第五大节为 9、10 节）
                            Column(
                                modifier = Modifier.width(bigAxisDp).height(gridBoxHeight)
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f))
                            ) {
                                for (span in ScheduleLogic.bigSectionSpans(maxSection)) {
                                    val spanHeight = rowHeight * span.sectionCount
                                    val startTime = sectionTimes.firstOrNull { it.sectionNo == span.startSection }?.startMinute
                                    val endTime = sectionTimes.firstOrNull { it.sectionNo == span.endSection }?.endMinute
                                    Column(
                                        modifier = Modifier.width(bigAxisDp).height(spanHeight)
                                            .border(width = 0.5.dp, color = dividerColor),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        Text(
                                            text = ScheduleLogic.bigSectionName(span.bigIndex).map { it.toString() }.joinToString("\n"),
                                            fontSize = 10.sp,
                                            lineHeight = 13.sp,
                                            fontWeight = FontWeight.Medium,
                                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (startTime != null && endTime != null && spanHeight >= 100.dp) {
                                            Spacer(Modifier.height(2.dp))
                                            val stText = ScheduleLogic.formatMinutes(startTime).removePrefix("0")
                                            val enText = ScheduleLogic.formatMinutes(endTime).removePrefix("0")
                                            Text(stText, fontSize = 7.sp, lineHeight = 9.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text(enText, fontSize = 7.sp, lineHeight = 9.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                }
                            }
                        }

                        // 按当天重叠泳道绘制课程卡片
                        visibleDays.forEachIndexed { dayIndex, day ->
                            val dayBlocks = activeBlocks.filter { it.slot.dayOfWeek == day }
                            val placed = assignLanes(dayBlocks, { it.slot.startSection }, { it.slot.endSection + 1 })
                            placed.forEach { p ->
                                val course = p.value.course
                                val slot = p.value.slot
                                val startIdx = (slot.startSection - 1).coerceIn(0, (maxSection - 1).coerceAtLeast(0))
                                val spanSec = (slot.endSection - slot.startSection + 1).coerceAtLeast(1)
                                val topPx = with(density) { (rowHeight * startIdx).toPx() }.roundToInt()
                                val hPx = (with(density) { (rowHeight * spanSec).toPx() }.roundToInt() - 3).coerceAtLeast(24)
                                val laneLeft = (p.lane * dayWidthPx) / p.laneCount
                                val laneRight = ((p.lane + 1) * dayWidthPx) / p.laneCount
                                val xPx = totalAxisPx + dayIndex * dayWidthPx + laneLeft + 2
                                val wPx = (laneRight - laneLeft - 4).coerceAtLeast(20)
                                val cardWidthDp = with(density) { wPx.toDp() }
                                val cardHeightDp = with(density) { hPx.toDp() }
                                val (bg, fg) = courseColors(course.colorIndex)

                                Card(
                                    modifier = Modifier
                                        .offset { IntOffset(xPx, topPx) }
                                        .size(cardWidthDp, cardHeightDp)
                                        .clickable { detailCourseId = course.id },
                                    shape = RoundedCornerShape(6.dp),
                                    colors = CardDefaults.cardColors(containerColor = bg, contentColor = fg),
                                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                                ) {
                                    Column(Modifier.fillMaxSize().padding(horizontal = 3.dp, vertical = 2.dp)) {
                                        Text(
                                            course.name,
                                            fontSize = if (spanSec == 1) 10.sp else 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = fg,
                                            maxLines = if (spanSec >= 2) 3 else 1,
                                            lineHeight = 12.sp,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (spanSec >= 2) {
                                            val roomText = if (slot.room.isNullOrBlank()) "地点待定" else slot.room!!
                                            Text(
                                                roomText,
                                                fontSize = 9.sp,
                                                lineHeight = 11.sp,
                                                color = fg.copy(alpha = 0.88f),
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (showCredits) {
                                                Spacer(Modifier.weight(1f))
                                                Text(
                                                    if (course.credit != null) "${CreditFormat.format(course.credit)}分" else "学分?",
                                                    fontSize = 9.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = fg,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 课程详情弹窗
    val detailCourse = courses.firstOrNull { it.id == detailCourseId }
    if (detailCourse != null) {
        CourseDetailDialog(
            course = detailCourse,
            slots = slots.filter { it.courseId == detailCourse.id },
            sectionTimes = sectionTimes,
            selectedWeek = selectedWeek,
            onDismiss = { detailCourseId = null },
            onEditCourse = {
                editingCourse = detailCourse
                detailCourseId = null
            },
            onAddSlot = {
                slotDialogState = SlotDialogArgs(detailCourse.id, null, null, false)
                detailCourseId = null
            },
            onEditSlot = { slot ->
                slotDialogState = SlotDialogArgs(detailCourse.id, slot, null, false)
                detailCourseId = null
            },
            onDeleteSlot = { vm.deleteSlot(it.id) },
            onDeleteCourse = {
                vm.deleteCourse(detailCourse)
                detailCourseId = null
            },
            onRematchCredit = { vm.rematchCourseCredit(detailCourse.id) },
            onClearUnscheduled = {
                vm.runIo { vm.repo.clearUnscheduledWeeks(detailCourse.id) }
            }
        )
    }

    if (editingCourse != null) {
        val c = editingCourse!!
        EditCourseDialog(
            initial = c,
            onDismiss = { editingCourse = null; detailCourseId = c.id },
            onSave = { name, code, credit, teacher, note ->
                val changedCredit = creditTextDiffers(c.credit, credit)
                vm.saveCourseManual(
                    c.copy(
                        name = name,
                        courseCode = code.trim().ifBlank { null },
                        credit = credit,
                        defaultTeacher = teacher.trim().ifBlank { null },
                        note = note.trim()
                    ),
                    lockCredit = c.creditManuallyEdited || changedCredit || (credit == null),
                    lockInfo = true
                )
                editingCourse = null
                detailCourseId = c.id
                vm.emitMessage("已保存课程信息")
            }
        )
    }

    if (showCreateCourse) {
        EditCourseDialog(
            initial = null,
            onDismiss = { showCreateCourse = false },
            onSave = { name, _, credit, teacher, note ->
                vm.createManualCourse(name, credit) { newId ->
                    // 填教师与备注：通过详情编辑即可，这里先给出提示
                    showCreateCourse = false
                    detailCourseId = newId
                    if (teacher.isNotBlank() || note.isNotBlank()) {
                        vm.runIo {
                            vm.repo.getCourseById(newId)?.let { nc ->
                                vm.repo.saveCourseManual(nc.copy(defaultTeacher = teacher.ifBlank { null }, note = note), false, true)
                            }
                        }
                    }
                    vm.emitMessage("已添加「$name」，点“添加时段”安排上课周次与教室")
                }
            }
        )
    }

    slotDialogState?.let { args ->
        val c = courses.firstOrNull { it.id == args.courseId }
        if (c != null) {
            EditSlotDialog(
                courseId = c.id,
                initial = args.initial,
                defaultTeacher = c.defaultTeacher,
                prefillWeeks = args.prefillWeeks,
                totalWeeks = totalWeeks,
                onDismiss = {
                    slotDialogState = null
                    detailCourseId = c.id
                },
                onSave = { slot ->
                    vm.saveSlotManual(slot, clearUnscheduledOverlap = args.clearUnscheduledOnSave || args.initial == null)
                    slotDialogState = null
                    detailCourseId = c.id
                }
            )
        } else {
            slotDialogState = null
        }
    }
}

private fun creditTextDiffers(old: Double?, new: Double?): Boolean {
    if (old == null && new == null) return false
    if (old == null || new == null) return true
    return kotlin.math.abs(old - new) > 1e-6
}

private fun dayCnShort(day: Int): String = when (day) {
    1 -> "一"; 2 -> "二"; 3 -> "三"; 4 -> "四"; 5 -> "五"; 6 -> "六"; 7 -> "日"; else -> "$day"
}

@Composable
private fun CourseDetailDialog(
    course: CourseEntity,
    slots: List<CourseSlotEntity>,
    sectionTimes: List<SectionTimeEntity>,
    selectedWeek: Int,
    onDismiss: () -> Unit,
    onEditCourse: () -> Unit,
    onAddSlot: () -> Unit,
    onEditSlot: (CourseSlotEntity) -> Unit,
    onDeleteSlot: (CourseSlotEntity) -> Unit,
    onDeleteCourse: () -> Unit,
    onRematchCredit: () -> Unit,
    onClearUnscheduled: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(course.name, fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()).imePadding()) {
                Text(
                    "学分：${if (course.credit != null) "${CreditFormat.format(course.credit)}（${if (course.creditManuallyEdited) "手动锁定" else "自动/导入"}）" else "未填写"}",
                    fontSize = 14.sp, fontWeight = FontWeight.Medium
                )
                if (course.creditSourceLabel.isNotBlank()) {
                    Text("学分依据：${course.creditSourceLabel}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!course.courseCode.isNullOrBlank()) {
                    Text("课程编号：${course.courseCode}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onEditCourse, modifier = Modifier.weight(1f)) { Text("改信息/学分", fontSize = 12.sp) }
                    OutlinedButton(onClick = onRematchCredit, modifier = Modifier.weight(1f)) { Text("按方案重算学分", fontSize = 12.sp) }
                }

                Spacer(Modifier.height(10.dp))
                Text("上课时间段（${slots.size} 个）", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                if (slots.isEmpty()) {
                    Text("暂无固定时段。集中实践课或手动课程可点下方“添加时段”。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                slots.sortedWith(compareBy({ it.dayOfWeek }, { it.startSection })).forEach { s ->
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (selectedWeek in WeekCodec.decode(s.weeksCsv)) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                        )
                    ) {
                        Column(Modifier.padding(8.dp)) {
                            Text(
                                "${ScheduleLogic.dayLabel(s.dayOfWeek)} ${ScheduleLogic.sectionLabel(s.startSection, s.endSection)}${slotTimeText(s, sectionTimes)}",
                                fontWeight = FontWeight.Medium, fontSize = 13.sp
                            )
                            Text(
                                "周次：${WeekCodec.formatRanges(WeekCodec.decode(s.weeksCsv))}周",
                                fontSize = 12.sp
                            )
                            Text(
                                "地点：${if (s.room.isNullOrBlank()) "地点待定" else s.room}" +
                                    (if (!s.teacher.isNullOrBlank()) " · 教师：${s.teacher}" else "") +
                                    (if (!s.groupLabel.isNullOrBlank()) " · ${s.groupLabel}" else "") +
                                    (if (s.manuallyEdited || s.source == "MANUAL") " · [已手动调整]" else ""),
                                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                TextButton(onClick = { onEditSlot(s) }) { Text("修改", fontSize = 12.sp) }
                                TextButton(onClick = { onDeleteSlot(s) }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("删除时段", fontSize = 12.sp) }
                            }
                        }
                    }
                }

                val unsWeeks = WeekCodec.decode(course.unscheduledWeeksCsv)
                if (unsWeeks.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("未固定时段周次：${WeekCodec.formatRanges(unsWeeks)}周", fontSize = 12.sp)
                    TextButton(onClick = onClearUnscheduled) { Text("清除未固定周次标记", fontSize = 12.sp) }
                }

                if (course.note.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text("备注：${course.note}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                Spacer(Modifier.height(12.dp))
                Button(onClick = onAddSlot, modifier = Modifier.fillMaxWidth()) { Text("添加时段") }
                Spacer(Modifier.height(4.dp))
                TextButton(
                    onClick = onDeleteCourse,
                    modifier = Modifier.align(Alignment.End),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text("删除整门课程") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}

private data class SlotDialogArgs(
    val courseId: Long,
    val initial: CourseSlotEntity?,
    val prefillWeeks: String?,
    val clearUnscheduledOnSave: Boolean
)

@Composable
fun EditCourseDialog(
    initial: CourseEntity?,
    onDismiss: () -> Unit,
    onSave: (name: String, code: String, credit: Double?, teacher: String, note: String) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var code by remember { mutableStateOf(initial?.courseCode ?: "") }
    var creditText by remember { mutableStateOf(CreditFormat.format(initial?.credit)) }
    var teacher by remember { mutableStateOf(initial?.defaultTeacher ?: "") }
    var note by remember { mutableStateOf(initial?.note ?: "") }
    val creditError = creditText.isNotBlank() && (creditText.toDoubleOrNull()?.let { it < 0.0 } != false)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "手动添加课程" else "编辑课程信息") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()).imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("课程名称 *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("课程编号（选填）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    value = creditText,
                    onValueChange = { creditText = it },
                    label = { Text("学分（留空表示未填）") },
                    isError = creditError,
                    supportingText = if (creditError) { { Text("请输入非负数字") } } else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("手动填写或改过的学分会被锁定，之后重导课表或培养方案都不会覆盖。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(value = teacher, onValueChange = { teacher = it }, label = { Text("默认教师（选填）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("备注（选填）") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.trim().isNotEmpty() && !creditError,
                onClick = { onSave(name.trim(), code.trim(), creditText.trim().toDoubleOrNull(), teacher.trim(), note.trim()) }
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
fun EditSlotDialog(
    courseId: Long,
    initial: CourseSlotEntity?,
    defaultTeacher: String?,
    prefillWeeks: String?,
    totalWeeks: Int,
    onDismiss: () -> Unit,
    onSave: (CourseSlotEntity) -> Unit
) {
    var day by remember { mutableStateOf(initial?.dayOfWeek ?: 1) }
    var startSec by remember { mutableStateOf((initial?.startSection ?: 1).toString()) }
    var endSec by remember { mutableStateOf((initial?.endSection ?: 2).toString()) }
    var weeksText by remember {
        mutableStateOf(
            prefillWeeks ?: if (initial != null) WeekCodec.formatRanges(WeekCodec.decode(initial.weeksCsv), ",") else "1-$totalWeeks"
        )
    }
    var room by remember { mutableStateOf(initial?.room ?: "") }
    var teacher by remember { mutableStateOf(initial?.teacher ?: defaultTeacher ?: "") }
    var group by remember { mutableStateOf(initial?.groupLabel ?: "") }

    val sInt = startSec.toIntOrNull()
    val eInt = endSec.toIntOrNull()
    val weeksSet: Set<Int>? = try { WeekCodec.parse(weeksText) } catch (_: Exception) { null }
    val error: String? = when {
        sInt == null || sInt !in 1..30 -> "开始节次需为 1～30"
        eInt == null || eInt !in sInt..30 -> "结束节次需不小于开始节次且不超过 30"
        weeksSet == null || weeksSet.isEmpty() -> "周次格式不对（示例：4-14、1,3,5、1-15单周）"
        else -> null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "添加时段" else "修改时段") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()).imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("星期", fontWeight = FontWeight.Medium, fontSize = 13.sp)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (d in 1..7) {
                        FilterChip(selected = day == d, onClick = { day = d }, label = { Text("周${dayCnShort(d)}", fontSize = 12.sp) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = startSec, onValueChange = { startSec = it.filter { ch -> ch.isDigit() } },
                        label = { Text("开始小节") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = endSec, onValueChange = { endSec = it.filter { ch -> ch.isDigit() } },
                        label = { Text("结束小节") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = weeksText,
                    onValueChange = { weeksText = it },
                    label = { Text("周次（支持区间/逗号/单双周）") },
                    isError = error != null && (weeksSet == null || weeksSet.isEmpty()),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { weeksText = "1-$totalWeeks" }) { Text("全学期", fontSize = 12.sp) }
                    TextButton(onClick = { weeksText = "1-16" }) { Text("1-16周", fontSize = 12.sp) }
                    TextButton(onClick = { weeksText = "1-$totalWeeks(单)" }) { Text("单周", fontSize = 12.sp) }
                    TextButton(onClick = { weeksText = "1-$totalWeeks(双)" }) { Text("双周", fontSize = 12.sp) }
                }
                if (error != null) {
                    Text(error, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
                OutlinedTextField(value = room, onValueChange = { room = it }, label = { Text("教室/地点（空则显示“地点待定”）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = teacher, onValueChange = { teacher = it }, label = { Text("教师（选填）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = group, onValueChange = { group = it }, label = { Text("教学班标签（如 足球0208，选填）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("提示：同一门课有多个上课时间段时，分别添加即可。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(
                enabled = error == null,
                onClick = {
                    onSave(
                        CourseSlotEntity(
                            id = initial?.id ?: 0L,
                            courseId = courseId,
                            dayOfWeek = day,
                            startSection = sInt ?: 1,
                            endSection = eInt ?: (sInt ?: 1),
                            weeksCsv = WeekCodec.encode(weeksSet ?: emptySet()),
                            room = room.trim().ifBlank { null },
                            teacher = teacher.trim().ifBlank { null },
                            groupLabel = group.trim().ifBlank { null },
                            source = initial?.source ?: "MANUAL",
                            manuallyEdited = true,
                            originSignature = initial?.originSignature ?: ""
                        )
                    )
                }
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
