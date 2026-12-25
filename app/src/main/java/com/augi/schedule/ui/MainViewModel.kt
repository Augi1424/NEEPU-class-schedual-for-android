package com.augi.schedule.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.augi.schedule.KebiaoApp
import com.augi.schedule.data.db.*
import com.augi.schedule.data.repo.ScheduleRepository
import com.augi.schedule.data.repo.ScheduleImportSummary
import com.augi.schedule.data.repo.GpaEntryDraft
import com.augi.schedule.data.repo.SettingsStore
import com.augi.schedule.domain.*
import com.augi.schedule.notify.PomodoroStore
import com.augi.schedule.notify.ReminderScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate

sealed interface ImportPreviewUi {
    data class Schedule(
        val fileName: String,
        val parsed: ScheduleParseResult,
        val termCodeInput: String,
        val cohortYearText: String,
        val week1MondayText: String,
        val totalWeeksText: String,
        val replaceAll: Boolean,
        val creditText: Map<String, String>,
        val touchedCredits: Set<String>,
        val matches: Map<String, CreditMatchResult>,
        val isSaving: Boolean = false
    ) : ImportPreviewUi

    data class Plan(
        val fileName: String,
        val parsed: PlanParseResult,
        val isSaving: Boolean = false
    ) : ImportPreviewUi
}

class MainViewModel(private val app: KebiaoApp) : ViewModel() {
    val repo: ScheduleRepository = app.repository
    val settings: SettingsStore = app.settingsStore

    val semesters: StateFlow<List<SemesterEntity>> = repo.semesters
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val currentSemesterId: StateFlow<Long> = settings.currentSemesterId

    val activeSemester: StateFlow<SemesterEntity?> = combine(semesters, currentSemesterId) { list, id ->
        list.firstOrNull { it.id == id } ?: list.lastOrNull()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val courses: StateFlow<List<CourseEntity>> = activeSemester
        .flatMapLatest { s -> if (s != null) repo.observeCourses(s.id) else flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val slots: StateFlow<List<CourseSlotEntity>> = activeSemester
        .flatMapLatest { s -> if (s != null) repo.observeSlots(s.id) else flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val sectionTimes: StateFlow<List<SectionTimeEntity>> = activeSemester
        .flatMapLatest { s -> if (s != null) repo.observeSectionTimes(s.id) else flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allCourses: StateFlow<List<CourseEntity>> = repo.allCourses
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val planCourses: StateFlow<List<PlanCourseEntity>> = repo.planCourses
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val planCohortYear: StateFlow<Int?> = repo.planCohortYearText
        .map { it?.toIntOrNull() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val planTitle: StateFlow<String?> = repo.planTitle
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val todos: StateFlow<List<TodoEntity>> = repo.todos
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val events: StateFlow<List<ScheduleEventEntity>> = repo.events
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val gpaEntries: StateFlow<List<GpaEntryEntity>> = repo.gpaEntries
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    private val gpaWriteMutex = kotlinx.coroutines.sync.Mutex()

    val selectedWeek = MutableStateFlow(1)
    private var lastAutoWeekSemesterId: Long = -1L

    val importPreview = MutableStateFlow<ImportPreviewUi?>(null)
    val importLoading = MutableStateFlow<String?>(null)
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 32)

    // ---------- 本地系统提醒同步 ----------
    fun syncAllRemindersInBackground() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { ReminderScheduler.syncAllReminders(app) }
        }
    }

    private fun syncSectionRemindersInBackground() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { ReminderScheduler.syncSectionReminders(app) }
        }
    }

    fun onAppForeground() {
        syncAllRemindersInBackground()
    }

    // ---------- 循环番茄钟 ----------
    fun startPomodoro(focusMinutesText: String, restMinutesText: String, roundsText: String) {
        val f = PomodoroLogic.parseMinutesInput(focusMinutesText)
        if (f == null) {
            emitMessage("每次专注时长请输入 ${PomodoroLogic.MIN_MINUTES}～${PomodoroLogic.MAX_MINUTES} 之间的整数分钟（默认 ${PomodoroLogic.DEFAULT_FOCUS_MINUTES} 分钟）")
            return
        }
        val r = PomodoroLogic.parseRestMinutesInput(restMinutesText)
        if (r == null) {
            emitMessage("每次休息时长请输入 ${PomodoroLogic.MIN_REST_MINUTES}～${PomodoroLogic.MAX_REST_MINUTES} 之间的整数分钟（默认 ${PomodoroLogic.DEFAULT_REST_MINUTES} 分钟）")
            return
        }
        val n = PomodoroLogic.parseRoundsInput(roundsText)
        if (n == null) {
            emitMessage("进行轮数请输入 ${PomodoroLogic.MIN_ROUNDS}～${PomodoroLogic.MAX_ROUNDS} 之间的整数（默认 ${PomodoroLogic.DEFAULT_ROUNDS} 轮）")
            return
        }
        PomodoroStore.start(app, f, r, n)
        emitMessage("番茄钟已开始：共 $n 轮，专注 $f 分钟 / 休息 $r 分钟，自动连续进行并通知")
    }

    fun pausePomodoro() {
        PomodoroStore.pause(app)
    }

    fun resumePomodoro() {
        PomodoroStore.resume(app)
        emitMessage("番茄钟已继续计时，到点自动切换阶段并提醒")
    }

    fun skipPomodoroSegment() {
        PomodoroStore.skipCurrentSegment(app)
    }

    fun resetPomodoro(restoreFactoryDefault: Boolean = false) {
        PomodoroStore.reset(app, restoreFactoryDefault)
        if (restoreFactoryDefault) {
            emitMessage("已恢复默认：专注 ${PomodoroLogic.DEFAULT_FOCUS_MINUTES} 分钟 / 休息 ${PomodoroLogic.DEFAULT_REST_MINUTES} 分钟 / 共 ${PomodoroLogic.DEFAULT_ROUNDS} 轮")
        }
    }

    /** 保存小节上下课提醒配置并立即重排系统闹钟。 */
    fun saveSectionRemindConfig(startSections: Set<Int>, endSections: Set<Int>, advanceMinutes: Int) {
        settings.setSectionRemindStartSections(startSections)
        settings.setSectionRemindEndSections(endSections)
        settings.setSectionRemindAdvanceMinutes(advanceMinutes)
        syncSectionRemindersInBackground()
        val count = (startSections + endSections).size
        if (startSections.isEmpty() && endSections.isEmpty()) {
            emitMessage("已保存：当前未开启任何小节提醒（默认不提醒）")
        } else {
            emitMessage("小节提醒已开启（涉及 $count 个小节，${ReminderLogic.remindLabel(advanceMinutes)}），到点按当天是否有课提醒")
        }
    }

    init {
        viewModelScope.launch {
            combine(semesters, currentSemesterId) { list, id -> list to id }.collect { (list, id) ->
                if (list.isNotEmpty() && list.none { it.id == id }) {
                    val pick = list.lastOrNull()
                    if (pick != null) settings.setCurrentSemesterId(pick.id)
                }
            }
        }
        viewModelScope.launch {
            activeSemester.collect { sem ->
                if (sem != null && sem.id != lastAutoWeekSemesterId) {
                    lastAutoWeekSemesterId = sem.id
                    selectedWeek.value = computeDefaultWeek(sem)
                }
            }
        }
    }

    private fun computeDefaultWeek(sem: SemesterEntity): Int {
        val epochDay = sem.week1MondayEpochDay
        return if (epochDay != null) {
            val w = ScheduleLogic.weekNumberOfDate(LocalDate.ofEpochDay(epochDay), LocalDate.now())
            w.coerceIn(1, sem.totalWeeks)
        } else selectedWeek.value.coerceIn(1, sem.totalWeeks)
    }

    fun jumpToCurrentWeek() {
        val sem = activeSemester.value
        if (sem?.week1MondayEpochDay != null) {
            val w = ScheduleLogic.weekNumberOfDate(LocalDate.ofEpochDay(sem.week1MondayEpochDay), LocalDate.now())
            selectedWeek.value = w.coerceIn(1, sem.totalWeeks)
            if (w !in 1..sem.totalWeeks) {
                emitMessage("按第 1 周周一计算今天是第 $w 周（超出 1～${sem.totalWeeks} 范围），已定位到边缘周，可确认日期是否填对")
            }
        } else {
            emitMessage("尚未设置“第 1 周周一”，暂时无法自动判断今天第几周；可在“我的 → 本学期设置”里选择日期")
        }
    }

    fun selectSemester(id: Long) {
        settings.setCurrentSemesterId(id)
    }

    fun emitMessage(text: String) {
        viewModelScope.launch { messages.emit(text) }
    }

    fun runIo(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { block() }
            } catch (e: Exception) {
                messages.emit("操作失败：${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
            } ?: uri.lastPathSegment ?: "导入文件"
        } catch (_: Exception) {
            uri.lastPathSegment ?: "导入文件"
        }
    }

    private suspend fun readBytesFromUri(context: Context, uri: Uri): ByteArray = withContext(Dispatchers.IO) {
        val stream = context.contentResolver.openInputStream(uri)
            ?: throw IllegalArgumentException("无法打开所选文件（可能被移动或删除了）")
        stream.use { input ->
            val bytes = input.readBytes()
            if (bytes.isEmpty()) throw IllegalArgumentException("所选文件是空的")
            if (bytes.size > 25 * 1024 * 1024) throw IllegalArgumentException("文件超过 25MB，请确认选的是课表/培养方案文件")
            bytes
        }
    }

    fun startScheduleImport(context: Context, uri: Uri) {
        val appCtx = context.applicationContext
        viewModelScope.launch {
            importLoading.value = "正在解析课表文件…"
            try {
                val fileName = queryDisplayName(appCtx, uri)
                val bytes = readBytesFromUri(appCtx, uri)
                val parsed = withContext(Dispatchers.IO) {
                    val grid = TableFileReader.read(bytes, fileName)
                    ScheduleParser.parse(grid, fileName)
                }
                val existingSems = semesters.value
                val matchedSem = parsed.termCode?.let { tc -> existingSems.firstOrNull { it.termCode.equals(tc, ignoreCase = true) } }
                val defaultTerm = matchedSem?.termCode ?: parsed.termCode ?: activeSemester.value?.termCode ?: "我的学期"
                val cohort = (activeSemester.value?.cohortYear ?: planCohortYear.value ?: settings.defaultCohortYear.value)
                val semForDates = matchedSem ?: activeSemester.value
                val week1Text = semForDates?.week1MondayEpochDay?.let { formatEpochDay(it) } ?: ""
                val totalWeeks = semForDates?.totalWeeks ?: 20

                importPreview.value = buildSchedulePreview(
                    fileName = fileName,
                    parsed = parsed,
                    termCodeInput = defaultTerm,
                    cohortYearText = cohort.toString(),
                    week1MondayText = week1Text,
                    totalWeeksText = totalWeeks.toString(),
                    replaceAll = false,
                    touched = emptySet(),
                    existingCredits = emptyMap()
                )
            } catch (e: Exception) {
                messages.emit("课表解析失败：${e.message ?: e.javaClass.simpleName}")
            } finally {
                importLoading.value = null
            }
        }
    }

    private suspend fun buildSchedulePreview(
        fileName: String,
        parsed: ScheduleParseResult,
        termCodeInput: String,
        cohortYearText: String,
        week1MondayText: String,
        totalWeeksText: String,        replaceAll: Boolean,
        touched: Set<String>,
        existingCredits: Map<String, String>
    ): ImportPreviewUi.Schedule {
        val plan = repo.getPlanDrafts()
        val cohort = cohortYearText.toIntOrNull() ?: planCohortYear.value ?: settings.defaultCohortYear.value
        val relTerm = ScheduleLogic.relativeTermOf(termCodeInput, cohort)
        val matches = mutableMapOf<String, CreditMatchResult>()
        val creditText = HashMap<String, String>()

        for (pc in parsed.courses) {
            val m = if (plan.isNotEmpty()) {
                CreditMatcher.match(pc, plan, CreditMatcher.Options(relTerm))
            } else {
                CreditMatchResult(
                    status = if (pc.csvCredit != null) CreditMatchStatus.AUTO_UNIQUE else CreditMatchStatus.NOT_IN_PLAN,
                    credit = pc.csvCredit,
                    representative = null,
                    candidateCredits = emptyList(),
                    candidates = emptyList(),
                    reason = if (pc.csvCredit != null) "尚未导入培养方案；已读取 CSV 文件中自带的学分"
                    else "尚未导入培养方案，学分可留空；也可稍后在“我的”导入培养方案后自动补齐未锁定学分"
                )
            }
            matches[pc.originKey] = m
            creditText[pc.originKey] = if (touched.contains(pc.originKey) && existingCredits.containsKey(pc.originKey)) {
                existingCredits[pc.originKey] ?: ""
            } else {
                val suggested = m.credit ?: pc.csvCredit
                CreditFormat.format(suggested).let { if (it.isEmpty() && suggested != null) suggested.toString() else it }
            }
        }
        return ImportPreviewUi.Schedule(
            fileName, parsed, termCodeInput, cohortYearText, week1MondayText, totalWeeksText,
            replaceAll, creditText, touched, matches, false
        )
    }

    fun updatePreviewTermCode(value: String) {
        val cur = importPreview.value as? ImportPreviewUi.Schedule ?: return
        importPreview.value = cur.copy(termCodeInput = value)
    }

    fun applyPreviewTermCodeAndRematch(value: String) {
        val cur = importPreview.value as? ImportPreviewUi.Schedule ?: return
        viewModelScope.launch {
            val touched = cur.touchedCredits
            importPreview.value = buildSchedulePreview(
                cur.fileName, cur.parsed, value, cur.cohortYearText, cur.week1MondayText, cur.totalWeeksText,
                cur.replaceAll, touched, cur.creditText
            )
        }
    }

    fun setPreviewCohortYear(value: String) {
        val cur = importPreview.value as? ImportPreviewUi.Schedule ?: return
        viewModelScope.launch {
            importPreview.value = buildSchedulePreview(
                cur.fileName, cur.parsed, cur.termCodeInput, value, cur.week1MondayText, cur.totalWeeksText,
                cur.replaceAll, cur.touchedCredits, cur.creditText
            )
        }
    }

    fun setPreviewWeek1Monday(value: String) {
        val cur = importPreview.value as? ImportPreviewUi.Schedule ?: return
        importPreview.value = cur.copy(week1MondayText = value)
    }

    fun setPreviewTotalWeeks(value: String) {
        val cur = importPreview.value as? ImportPreviewUi.Schedule ?: return
        importPreview.value = cur.copy(totalWeeksText = value)
    }

    fun setPreviewReplaceAll(value: Boolean) {
        val cur = importPreview.value as? ImportPreviewUi.Schedule ?: return
        importPreview.value = cur.copy(replaceAll = value)
    }

    fun setPreviewCourseCredit(originKey: String, text: String) {
        val cur = importPreview.value as? ImportPreviewUi.Schedule ?: return
        val newCredits = HashMap(cur.creditText)
        newCredits[originKey] = text
        importPreview.value = cur.copy(
            creditText = newCredits,
            touchedCredits = cur.touchedCredits + originKey
        )
    }

    fun applyPreviewCandidateCredit(originKey: String, credit: Double) {
        setPreviewCourseCredit(originKey, CreditFormat.format(credit))
    }

    fun resetPreviewAutoCredits() {
        val cur = importPreview.value as? ImportPreviewUi.Schedule ?: return
        viewModelScope.launch {
            importPreview.value = buildSchedulePreview(
                cur.fileName, cur.parsed, cur.termCodeInput, cur.cohortYearText, cur.week1MondayText, cur.totalWeeksText,
                cur.replaceAll, emptySet(), emptyMap()
            )
            emitMessage("已按培养方案重新计算全部预览学分（手动修改已重置）")
        }
    }

    fun confirmScheduleImport() {
        val cur = importPreview.value as? ImportPreviewUi.Schedule ?: return
        if (cur.isSaving) return
        if (cur.termCodeInput.trim().isEmpty()) {
            emitMessage("目标学期代码不能为空")
            return
        }
        val totalWeeks = cur.totalWeeksText.trim().toIntOrNull()
        if (totalWeeks == null || totalWeeks !in 1..60) {
            emitMessage("学期总周数需为 1～60 的整数")
            return
        }
        val cohort = if (cur.cohortYearText.isBlank()) null else cur.cohortYearText.trim().toIntOrNull()
        if (cohort != null && cohort !in 1900..2200) {
            emitMessage("入学年份格式不正确（如 2025）")
            return
        }
        var week1Monday: LocalDate? = null
        if (cur.week1MondayText.isNotBlank()) {
            val parsedDate = parseFlexibleDate(cur.week1MondayText)
            if (parsedDate == null) {
                emitMessage("第 1 周周一日期格式不正确，请用日期选择按钮选择")
                return
            }
            week1Monday = alignMonday(parsedDate)
        }
        val credits = HashMap<String, Double?>()
        for (pc in cur.parsed.courses) {
            val t = (cur.creditText[pc.originKey] ?: "").trim()
            if (t.isEmpty()) {
                credits[pc.originKey] = null
            } else {
                val v = t.toDoubleOrNull()
                if (v == null || v < 0.0 || v > 50.0) {
                    emitMessage("「${pc.name}」的学分“$t”不是有效数字（0～50），请修改后再导入")
                    return
                }
                credits[pc.originKey] = v
            }
        }

        viewModelScope.launch {
            importPreview.value = cur.copy(isSaving = true)
            try {
                val (semId, summary) = withContext(Dispatchers.IO) {
                    val id = repo.ensureSemester(cur.termCodeInput.trim(), cohort)
                    val s = repo.commitScheduleImport(
                        semesterId = id,
                        parsed = cur.parsed,
                        cohortYear = cohort,
                        week1MondayEpochDay = week1Monday?.toEpochDay(),
                        totalWeeks = totalWeeks,
                        previewCredits = credits,
                        manualCreditKeys = cur.touchedCredits,
                        replaceAll = cur.replaceAll
                    )
                    id to s
                }
                settings.setCurrentSemesterId(semId)
                selectedWeek.value = when {
                    week1Monday != null -> ScheduleLogic.weekNumberOfDate(week1Monday, LocalDate.now()).coerceIn(1, totalWeeks)
                    else -> selectedWeek.value.coerceIn(1, totalWeeks)
                }
                val nullCount = credits.values.count { it == null }
                importPreview.value = null
                val extra = buildString {
                    if (summary.keptManualSlots > 0) append("；保留了 ${summary.keptManualSlots} 条手动改过的时段")
                    if (summary.keptOldCourses > 0) append("；保留了 ${summary.keptOldCourses} 门有手动修改的旧课程")
                    if (nullCount > 0) append("；$nullCount 门课学分暂未填入，可点课程卡片补填")
                    if (week1Monday != null) append("；已按所在周周一 ${formatEpochDay(week1Monday.toEpochDay())} 记录")
                }
                emitMessage("课表导入完成：新增 ${summary.insertedCourses} 门、更新 ${summary.updatedCourses} 门、移除 ${summary.deletedCourses} 门$extra")
                syncSectionRemindersInBackground()
            } catch (e: Exception) {
                importPreview.value = cur.copy(isSaving = false)
                emitMessage("课表导入失败：${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    fun startPlanImport(context: Context, uri: Uri) {
        val appCtx = context.applicationContext
        viewModelScope.launch {
            importLoading.value = "正在解析培养方案…"
            try {
                val fileName = queryDisplayName(appCtx, uri)
                val bytes = readBytesFromUri(appCtx, uri)
                val parsed = withContext(Dispatchers.IO) {
                    PlanParser.parse(TableFileReader.read(bytes, fileName))
                }
                importPreview.value = ImportPreviewUi.Plan(
                    fileName = fileName,
                    parsed = parsed
                )
            } catch (e: Exception) {
                messages.emit("培养方案解析失败：${e.message ?: e.javaClass.simpleName}")
            } finally {
                importLoading.value = null
            }
        }
    }

    fun confirmPlanImport() {
        val cur = importPreview.value as? ImportPreviewUi.Plan ?: return
        if (cur.isSaving) return
        viewModelScope.launch {
            importPreview.value = cur.copy(isSaving = true)
            try {
                val summary = withContext(Dispatchers.IO) { repo.commitPlanImport(cur.parsed) }
                if (cur.parsed.cohortYear != null) {
                    settings.setDefaultCohortYear(cur.parsed.cohortYear)
                }
                importPreview.value = null
                emitMessage("培养方案已导入（${summary.insertedPlanRows} 条）：已自动补齐/更新 ${summary.autoMatchedCourses} 门未锁定课程学分，${summary.unmatchedCourses} 门暂无自动学分")
            } catch (e: Exception) {
                importPreview.value = cur.copy(isSaving = false)
                emitMessage("培养方案导入失败：${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    fun dismissImportPreview() {
        importPreview.value = null
    }

    suspend fun buildExportCsvText(): String = withContext(Dispatchers.IO) {
        val sem = activeSemester.value ?: throw IllegalStateException("当前没有可导出的学期")
        repo.buildExportCsv(sem.id)
    }

    // 课程与时段操作
    fun saveCourseManual(course: CourseEntity, lockCredit: Boolean, lockInfo: Boolean) =
        runIo { repo.saveCourseManual(course, lockCredit, lockInfo) }

    fun createManualCourse(name: String, credit: Double?, onCreated: (Long) -> Unit) {
        val sem = activeSemester.value ?: return
        viewModelScope.launch {
            try {
                val id = withContext(Dispatchers.IO) { repo.createManualCourse(sem.id, name, credit) }
                onCreated(id)
            } catch (e: Exception) {
                messages.emit("新增课程失败：${e.message}")
            }
        }
    }

    fun deleteCourse(course: CourseEntity) = runIo {
        repo.deleteCourse(course)
        ReminderScheduler.syncSectionReminders(app)
    }
    fun saveSlotManual(slot: CourseSlotEntity, clearUnscheduledOverlap: Boolean = false) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    repo.saveSlotManual(slot)
                    if (clearUnscheduledOverlap) {
                        val course = repo.getCourseById(slot.courseId)
                        if (course != null) {
                            val remaining = WeekCodec.decode(course.unscheduledWeeksCsv) - WeekCodec.decode(slot.weeksCsv)
                            repo.updateCourseUnscheduled(course, remaining)
                        }
                    }
                    ReminderScheduler.syncSectionReminders(app)
                }
            } catch (e: Exception) {
                messages.emit("保存时段失败：${e.message}")
            }
        }
    }

    fun deleteSlot(id: Long) = runIo {
        repo.deleteSlot(id)
        ReminderScheduler.syncSectionReminders(app)
    }
    fun rematchCourseCredit(courseId: Long) = runIo { repo.rematchSingleCourseCredit(courseId) }

    fun saveSemester(entity: SemesterEntity) = runIo {
        repo.saveSemester(entity)
        ReminderScheduler.syncSectionReminders(app)
    }
    fun deleteSemester(entity: SemesterEntity) = runIo {
        repo.deleteSemester(entity)
        ReminderScheduler.syncSectionReminders(app)
    }
    fun saveSectionTime(entity: SectionTimeEntity) = runIo {
        repo.saveSectionTime(entity)
        ReminderScheduler.syncSectionReminders(app)
    }

    fun replaceSectionTimes(entries: List<SectionTimeEntity>) {
        val sem = activeSemester.value ?: return
        runIo {
            repo.replaceSectionTimes(sem.id, entries.map { it.copy(semesterId = sem.id) })
            ReminderScheduler.syncSectionReminders(app)
            emitMessage("小节上下课时间已保存")
        }
    }

    fun rematchCurrentSemesterCredits() {
        val sem = activeSemester.value ?: return
        runIo {
            val (matched, unmatched) = repo.rematchSemesterCredits(sem.id)
            emitMessage("已重算未锁定学分：$matched 门已填入，$unmatched 门暂未匹配（手动改过的学分保持不变）")
        }
    }

    // 待办与日程（本地系统通知提醒由用户自行选择提前时间，默认不提醒）
    fun upsertTodo(entity: TodoEntity) = runIo {
        val saved = repo.upsertTodo(entity)
        ReminderScheduler.syncTodoReminder(app, saved)
    }

    fun toggleTodo(entity: TodoEntity) = runIo {
        val updated = repo.upsertTodo(entity.copy(isDone = !entity.isDone, completedAt = if (!entity.isDone) System.currentTimeMillis() else null))
        ReminderScheduler.syncTodoReminder(app, updated)
    }

    fun deleteTodo(entity: TodoEntity) = runIo {
        repo.deleteTodo(entity)
        ReminderScheduler.cancelTodoReminder(app, entity.id)
    }
    fun upsertEvent(entity: ScheduleEventEntity) = runIo {
        val saved = repo.upsertEvent(entity)
        ReminderScheduler.syncEventReminder(app, saved)
    }
    fun deleteEvent(entity: ScheduleEventEntity) = runIo {
        repo.deleteEvent(entity)
        ReminderScheduler.cancelEventReminder(app, entity.id)
    }

    // 培养方案学分库手动添加（仅名称必填）
    fun addManualPlanCourse(
        name: String,
        creditText: String,
        code: String,
        hoursText: String,
        termsText: String,
        category: String,
        onSaved: () -> Unit
    ) {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) { emitMessage("课程名称为必填项"); return }
        val credit = if (creditText.isBlank()) null else GpaCalculator.parseCredit(creditText)
        if (creditText.isNotBlank() && credit == null) { emitMessage("学分需为 0～50 的有效数字"); return }
        val hours = if (hoursText.isBlank()) null else hoursText.trim().toDoubleOrNull()
        if (hoursText.isNotBlank() && (hours == null || hours < 0.0 || hours > 1000.0)) { emitMessage("总学时需为 0～1000 的数字"); return }
        viewModelScope.launch {
            try {
                val (m, u) = withContext(Dispatchers.IO) {
                    repo.addManualPlanCourse(cleanName, credit, code, hours, termsText, category)
                }
                emitMessage("已手动添加「$cleanName」到培养方案；已刷新未锁定课程学分（$m 门有学分、$u 门暂未匹配）")
                onSaved()
            } catch (e: Exception) {
                messages.emit("添加失败：${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    // ---------- GPA 计算 ----------
    fun addGpaDrafts(drafts: List<GpaEntryDraft>) {
        if (drafts.isEmpty()) return
        runIo {
            val (added, skipped) = repo.addGpaEntries(drafts)
            if (added > 0 && skipped > 0) emitMessage("已加入 $added 门课程，另有 $skipped 门同名已在列表中")
            else if (added > 0) emitMessage("已加入 $added 门课程到 GPA 列表，输入绩点即可实时计算")
            else emitMessage("所选课程已在 GPA 列表中，直接输入绩点即可")
        }
    }

    fun addCurrentSemesterToGpa() {
        val sem = activeSemester.value
        if (sem == null) { emitMessage("当前还没有学期课表，可搜索培养方案或手动添加课程"); return }
        runIo {
            val list = repo.getCoursesForSemester(sem.id)
            val drafts = list.map { GpaEntryDraft(it.name, it.courseCode.orEmpty(), it.credit, "本学期课表") }
            val (added, skipped) = repo.addGpaEntries(drafts)
            emitMessage("已从 ${sem.termCode} 加入 $added 门课程（已带匹配学分）" + if (skipped > 0) "，$skipped 门已在列表中" else "")
        }
    }

    fun addManualGpaCourse(name: String, creditText: String, onDone: (Boolean) -> Unit) {
        if (name.trim().isEmpty()) { emitMessage("课程名称不能为空"); return }
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { repo.addGpaManualEntry(name, creditText) }
            emitMessage(if (ok) "已手动加入「${name.trim()}」" else "同名课程已在 GPA 列表中")
            onDone(ok)
        }
    }

    fun updateGpaCredit(id: Long, text: String) {
        viewModelScope.launch {
            gpaWriteMutex.withLock { repo.updateGpaCreditText(id, text) }
        }
    }

    fun updateGpaGradePoint(id: Long, text: String) {
        viewModelScope.launch {
            gpaWriteMutex.withLock { repo.updateGpaGradePointText(id, text) }
        }
    }

    fun removeGpaEntry(e: GpaEntryEntity) = runIo { repo.deleteGpaEntry(e) }

    fun clearGpaEntries() = runIo {
        repo.clearGpaEntries()
        emitMessage("已清空 GPA 计算列表")
    }

    fun autoFillGpaCredits() {
        runIo {
            val (filled, missing) = repo.autoFillMissingGpaCredits(activeSemester.value?.id, planCohortYear.value)
            emitMessage("已自动补齐 $filled 门学分" + if (missing > 0) "，$missing 门培养方案未收录请手填" else "")
        }
    }

    companion object {
        fun factory(app: KebiaoApp): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = MainViewModel(app) as T
        }
    }
}
