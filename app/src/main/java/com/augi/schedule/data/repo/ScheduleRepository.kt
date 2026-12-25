package com.augi.schedule.data.repo

import androidx.room.withTransaction
import com.augi.schedule.data.db.*
import com.augi.schedule.domain.*
import kotlinx.coroutines.flow.Flow

data class ScheduleImportSummary(
    val insertedCourses: Int,
    val updatedCourses: Int,
    val deletedCourses: Int,
    val keptManualSlots: Int,
    val keptOldCourses: Int
)

data class PlanImportSummary(
    val insertedPlanRows: Int,
    val autoMatchedCourses: Int,
    val unmatchedCourses: Int
)

data class GpaEntryDraft(
    val name: String,
    val courseCode: String = "",
    val credit: Double?,
    val source: String = ""
)

class ScheduleRepository(private val db: AppDatabase) {
    private val semesterDao = db.semesterDao()
    private val planDao = db.planCourseDao()
    private val courseDao = db.courseDao()
    private val todoDao = db.todoDao()
    private val eventDao = db.scheduleEventDao()
    private val gpaDao = db.gpaDao()

    val semesters: Flow<List<SemesterEntity>> = semesterDao.observeAll()
    val planCourses: Flow<List<PlanCourseEntity>> = planDao.observeAll()
    val allCourses: Flow<List<CourseEntity>> = courseDao.observeAllCourses()
    val todos: Flow<List<TodoEntity>> = todoDao.observeAll()
    val events: Flow<List<ScheduleEventEntity>> = eventDao.observeAll()
    val gpaEntries: Flow<List<GpaEntryEntity>> = gpaDao.observeAll()

    val planCohortYearText: Flow<String?> = planDao.observeMeta("plan_cohort_year")
    val planTitle: Flow<String?> = planDao.observeMeta("plan_title")

    fun observeCourses(semesterId: Long): Flow<List<CourseEntity>> = courseDao.observeForSemester(semesterId)
    fun observeSlots(semesterId: Long): Flow<List<CourseSlotEntity>> = courseDao.observeSlotsForSemester(semesterId)
    fun observeSectionTimes(semesterId: Long): Flow<List<SectionTimeEntity>> = semesterDao.observeSectionTimes(semesterId)

    suspend fun getPlanDrafts(): List<PlanCourseDraft> = planDao.getAll().map { it.toDraft() }
    suspend fun getPlanCohortYear(): Int? = planDao.getMeta("plan_cohort_year")?.toIntOrNull()

    suspend fun ensureSemester(termCode: String, cohortYear: Int? = null): Long {
        val clean = termCode.trim().ifBlank { "我的学期" }
        val existing = semesterDao.findByTermCode(clean)
        if (existing != null) {
            if (cohortYear != null && existing.cohortYear != cohortYear) {
                semesterDao.update(existing.copy(cohortYear = cohortYear))
            }
            return existing.id
        }
        return semesterDao.insert(
            SemesterEntity(
                termCode = clean,
                cohortYear = cohortYear,
                totalWeeks = 20,
                createdAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun saveSemester(entity: SemesterEntity) = semesterDao.update(entity)

    suspend fun deleteSemester(semester: SemesterEntity) = db.withTransaction {
        courseDao.deleteAllForSemester(semester.id)
        semesterDao.deleteSectionTimesForSemester(semester.id)
        semesterDao.delete(semester)
    }

    suspend fun saveSectionTime(entity: SectionTimeEntity) = semesterDao.insertSectionTime(entity)

    suspend fun replaceSectionTimes(semesterId: Long, entries: List<SectionTimeEntity>) = db.withTransaction {
        semesterDao.deleteSectionTimesForSemester(semesterId)
        for (e in entries) semesterDao.insertSectionTime(e)
    }

    suspend fun rematchSemesterCredits(semesterId: Long): Pair<Int, Int> = db.withTransaction {
        val sem = semesterDao.getById(semesterId)
        val plan = getPlanDrafts()
        val relTerm = ScheduleLogic.relativeTermOf(sem?.termCode, sem?.cohortYear ?: getPlanCohortYear())
        var matched = 0
        var unmatched = 0
        for (c in courseDao.getForSemester(semesterId)) {
            if (c.creditManuallyEdited) continue
            val slots = courseDao.getSlotsForCourse(c.id).map { it.toParsed() }
            val draft = ParsedCourse(c.name, c.originKey ?: TextNorm.name(c.name), slots, WeekCodec.decode(c.unscheduledWeeksCsv))
            val m = CreditMatcher.match(draft, plan, CreditMatcher.Options(relTerm))
            if (m.credit != null) matched++ else unmatched++
            courseDao.update(
                c.copy(
                    credit = m.credit,
                    courseCode = if (c.infoManuallyEdited) c.courseCode else (m.representative?.courseCode ?: c.courseCode),
                    creditSourceLabel = m.reason
                )
            )
        }
        Pair(matched, unmatched)
    }

    private suspend fun rematchAllSemestersCreditsInternal(defaultCohort: Int?): Pair<Int, Int> {
        val allSemesters = semesterDao.getAll().associateBy { it.id }
        val planDrafts = planDao.getAll().map { it.toDraft() }
        var matched = 0
        var unmatched = 0
        val updates = ArrayList<CourseEntity>()
        for (c in courseDao.getAllCourses()) {
            if (c.creditManuallyEdited) continue
            val sem = allSemesters[c.semesterId]
            val relTerm = ScheduleLogic.relativeTermOf(sem?.termCode, sem?.cohortYear ?: defaultCohort)
            val slots = courseDao.getSlotsForCourse(c.id).map { it.toParsed() }
            val draft = ParsedCourse(
                name = c.name,
                originKey = c.originKey ?: TextNorm.name(c.name),
                slots = slots,
                unscheduledWeeks = WeekCodec.decode(c.unscheduledWeeksCsv)
            )
            val m = CreditMatcher.match(draft, planDrafts, CreditMatcher.Options(relTerm))
            if (m.credit != null) matched++ else unmatched++
            updates.add(
                c.copy(
                    credit = m.credit,
                    courseCode = if (c.infoManuallyEdited) c.courseCode else (m.representative?.courseCode ?: c.courseCode),
                    creditSourceLabel = m.reason
                )
            )
        }
        if (updates.isNotEmpty()) courseDao.updateAll(updates)
        return Pair(matched, unmatched)
    }

    /**
     * 手动往培养方案学分库添加课程（仅名称必填，其余可为空）。
     * 保存后立即触发未锁定课程学分重算，让课表里同名缺学分的课马上能匹配到（如“党史”）。
     */
    suspend fun addManualPlanCourse(
        name: String,
        credit: Double?,
        courseCode: String = "",
        totalHours: Double? = null,
        openTermsText: String = "",
        categoryGroup: String = "手动添加"
    ): Pair<Int, Int> = db.withTransaction {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty()) { "课程名称不能为空" }
        require(credit == null || (credit >= 0.0 && credit <= 50.0)) { "学分需在 0～50 之间" }
        require(totalHours == null || (totalHours >= 0.0 && totalHours <= 1000.0)) { "总学时不合法" }

        val minRow = planDao.getAll().minOfOrNull { it.sourceRow } ?: 0
        val manualRow = if (minRow < 0) minRow - 1 else -1
        planDao.insertAll(
            listOf(
                PlanCourseEntity(
                    categoryGroup = categoryGroup.trim().ifBlank { "手动添加" },
                    courseCode = courseCode.trim(),
                    name = cleanName,
                    credit = credit,
                    totalHours = totalHours,
                    openTermsCsv = WeekCodec.encode(WeekCodec.parseTermSet(openTermsText)),
                    completionStatus = "",
                    sourceRow = manualRow
                )
            )
        )
        rematchAllSemestersCreditsInternal(getPlanCohortYear())
    }

    suspend fun saveSlotManual(entity: CourseSlotEntity) {
        val preserveOrigin = if (entity.id != 0L) {
            courseDao.getSlotsForCourse(entity.courseId).firstOrNull { it.id == entity.id }
        } else null
        val toSave = entity.copy(
            source = preserveOrigin?.source ?: if (entity.source == "IMPORT" && entity.id != 0L) "IMPORT" else "MANUAL",
            manuallyEdited = true,
            originSignature = preserveOrigin?.originSignature ?: ""
        )
        courseDao.insertSlot(toSave)
    }

    suspend fun deleteSlot(id: Long) = courseDao.deleteSlotById(id)

    suspend fun saveCourseManual(course: CourseEntity, lockCredit: Boolean, lockInfo: Boolean) {
        val toSave = course.copy(
            creditManuallyEdited = course.creditManuallyEdited || lockCredit,
            infoManuallyEdited = course.infoManuallyEdited || lockInfo
        )
        courseDao.update(toSave)
    }

    suspend fun createManualCourse(semesterId: Long, name: String, credit: Double?): Long {
        return courseDao.insert(
            CourseEntity(
                semesterId = semesterId,
                originKey = null,
                name = name.trim(),
                credit = credit,
                creditManuallyEdited = credit != null,
                infoManuallyEdited = true,
                creditSourceLabel = if (credit != null) "用户手动添加" else "",
                colorIndex = ScheduleLogic.defaultColorIndex(name),
                originType = "MANUAL"
            )
        )
    }

    suspend fun deleteCourse(course: CourseEntity) = courseDao.delete(course)

    suspend fun clearUnscheduledWeeks(courseId: Long) {
        val c = courseDao.getById(courseId) ?: return
        courseDao.update(c.copy(unscheduledWeeksCsv = ""))
    }

    suspend fun getCourseById(id: Long): CourseEntity? = courseDao.getById(id)

    suspend fun getCoursesForSemester(semesterId: Long): List<CourseEntity> = courseDao.getForSemester(semesterId)

    suspend fun updateCourseUnscheduled(course: CourseEntity, remainingWeeks: Set<Int>) {
        courseDao.update(course.copy(unscheduledWeeksCsv = WeekCodec.encode(remainingWeeks)))
    }

    suspend fun rematchSingleCourseCredit(courseId: Long) {
        val c = courseDao.getById(courseId) ?: return
        val semester = semesterDao.getById(c.semesterId)
        val plan = getPlanDrafts()
        val relTerm = ScheduleLogic.relativeTermOf(semester?.termCode, semester?.cohortYear ?: getPlanCohortYear())
        val slots = courseDao.getSlotsForCourse(courseId)
        val parsed = ParsedCourse(
            name = c.name,
            originKey = c.originKey ?: TextNorm.name(c.name),
            slots = slots.map { it.toParsed() },
            unscheduledWeeks = WeekCodec.decode(c.unscheduledWeeksCsv)
        )
        val match = CreditMatcher.match(parsed, plan, CreditMatcher.Options(relTerm))
        courseDao.update(
            c.copy(
                credit = match.credit,
                courseCode = if (c.infoManuallyEdited) c.courseCode else (match.representative?.courseCode ?: c.courseCode),
                creditManuallyEdited = false,
                creditSourceLabel = match.reason
            )
        )
    }

    suspend fun commitPlanImport(parsed: PlanParseResult): PlanImportSummary = db.withTransaction {
        // 保留用户手动添加的培养方案行（source_row < 0 为手动项标记），重导方案文件不会冲掉手动补的课
        val manualRows = planDao.getAll().filter { it.sourceRow < 0 }
        planDao.deleteAll()
        planDao.insertAll(parsed.courses.map { it.toEntity() })
        if (manualRows.isNotEmpty()) planDao.insertAll(manualRows)
        if (parsed.cohortYear != null) {
            planDao.setMeta(MetaEntity("plan_cohort_year", parsed.cohortYear.toString()))
        }
        planDao.setMeta(MetaEntity("plan_title", parsed.title))
        planDao.setMeta(MetaEntity("plan_imported_at", System.currentTimeMillis().toString()))

        val (matched, unmatched) = rematchAllSemestersCreditsInternal(parsed.cohortYear)
        PlanImportSummary(parsed.courses.size, matched, unmatched)
    }

    suspend fun commitScheduleImport(
        semesterId: Long,
        parsed: ScheduleParseResult,
        cohortYear: Int?,
        week1MondayEpochDay: Long?,
        totalWeeks: Int,
        previewCredits: Map<String, Double?>,
        manualCreditKeys: Set<String>,
        replaceAll: Boolean
    ): ScheduleImportSummary = db.withTransaction {
        val semester = semesterDao.getById(semesterId) ?: throw IllegalStateException("目标学期不存在")
        val planDrafts = getPlanDrafts()
        val effectiveCohort = cohortYear ?: semester.cohortYear ?: getPlanCohortYear()
        val relTerm = ScheduleLogic.relativeTermOf(semester.termCode, effectiveCohort)

        semesterDao.update(
            semester.copy(
                cohortYear = effectiveCohort,
                week1MondayEpochDay = week1MondayEpochDay ?: semester.week1MondayEpochDay,
                totalWeeks = totalWeeks.coerceIn(1, 60),
                className = parsed.className ?: semester.className
            )
        )

        if (replaceAll) {
            courseDao.deleteAllForSemester(semesterId)
        }
        val existingCourses = if (replaceAll) emptyList() else courseDao.getForSemester(semesterId)
        val existingSlotsByCourse = HashMap<Long, List<CourseSlotEntity>>()
        for (ec in existingCourses) {
            existingSlotsByCourse[ec.id] = courseDao.getSlotsForCourse(ec.id)
        }

        val matchedExistingIds = HashSet<Long>()
        var inserted = 0
        var updated = 0
        var keptManualSlots = 0

        for (pc in parsed.courses) {
            val autoMatch = if (planDrafts.isNotEmpty()) {
                CreditMatcher.match(pc, planDrafts, CreditMatcher.Options(relTerm))
            } else null
            val creditValue = if (previewCredits.containsKey(pc.originKey)) previewCredits[pc.originKey] else autoMatch?.credit ?: pc.csvCredit
            val creditEdited = pc.originKey in manualCreditKeys
            val creditLabel = when {
                creditEdited -> "用户在预览/编辑中手动指定"
                pc.csvCredit != null && autoMatch?.credit == null -> "课表 CSV 文件中标注"
                autoMatch != null -> autoMatch.reason
                else -> "尚未导入培养方案"
            }

            val existing = existingCourses.firstOrNull { it.id !in matchedExistingIds && it.originKey != null && it.originKey == pc.originKey }
            if (existing == null) {
                val newCourseId = courseDao.insert(
                    CourseEntity(
                        semesterId = semesterId,
                        originKey = pc.originKey,
                        name = pc.name,
                        courseCode = pc.courseCode?.takeIf { it.isNotBlank() } ?: autoMatch?.representative?.courseCode,
                        credit = creditValue,
                        creditManuallyEdited = creditEdited,
                        infoManuallyEdited = false,
                        creditSourceLabel = creditLabel,
                        defaultTeacher = pc.defaultTeacher,
                        unscheduledWeeksCsv = WeekCodec.encode(pc.unscheduledWeeks),
                        note = pc.note,
                        colorIndex = ScheduleLogic.defaultColorIndex(pc.originKey),
                        originType = pc.origin.name
                    )
                )
                val entities = pc.slots.map { slot ->
                    CourseSlotEntity(
                        courseId = newCourseId,
                        dayOfWeek = slot.dayOfWeek,
                        startSection = slot.startSection,
                        endSection = slot.endSection,
                        weeksCsv = WeekCodec.encode(slot.weeks),
                        room = slot.room,
                        teacher = slot.teacher,
                        groupLabel = slot.groupLabel,
                        source = "IMPORT",
                        manuallyEdited = false,
                        originSignature = slot.signature
                    )
                }
                if (entities.isNotEmpty()) courseDao.insertSlots(entities)
                inserted++
            } else {
                matchedExistingIds.add(existing.id)
                val exStates = existingSlotsByCourse[existing.id].orEmpty().map { it.toState() }
                val plan = SlotSyncPlanner.sync(exStates, pc.slots)
                if (plan.toDeleteIds.isNotEmpty()) courseDao.deleteSlotsByIds(plan.toDeleteIds)
                for ((id, slot) in plan.toUpdate) {
                    val old = existingSlotsByCourse[existing.id]!!.first { it.id == id }
                    courseDao.updateSlot(
                        old.copy(
                            dayOfWeek = slot.dayOfWeek,
                            startSection = slot.startSection,
                            endSection = slot.endSection,
                            weeksCsv = WeekCodec.encode(slot.weeks),
                            room = slot.room,
                            teacher = slot.teacher,
                            groupLabel = slot.groupLabel,
                            source = "IMPORT",
                            manuallyEdited = false,
                            originSignature = slot.signature
                        )
                    )
                }
                if (plan.toInsert.isNotEmpty()) {
                    courseDao.insertSlots(
                        plan.toInsert.map { slot ->
                            CourseSlotEntity(
                                courseId = existing.id,
                                dayOfWeek = slot.dayOfWeek,
                                startSection = slot.startSection,
                                endSection = slot.endSection,
                                weeksCsv = WeekCodec.encode(slot.weeks),
                                room = slot.room,
                                teacher = slot.teacher,
                                groupLabel = slot.groupLabel,
                                source = "IMPORT",
                                manuallyEdited = false,
                                originSignature = slot.signature
                            )
                        }
                    )
                }
                keptManualSlots += plan.keptManualCount

                courseDao.update(
                    existing.copy(
                        name = if (existing.infoManuallyEdited) existing.name else pc.name,
                        courseCode = if (existing.infoManuallyEdited) existing.courseCode else (pc.courseCode?.takeIf { it.isNotBlank() } ?: (autoMatch?.representative?.courseCode ?: existing.courseCode)),
                        credit = if (existing.creditManuallyEdited) existing.credit else creditValue,
                        creditManuallyEdited = existing.creditManuallyEdited || creditEdited,
                        creditSourceLabel = if (existing.creditManuallyEdited) existing.creditSourceLabel else creditLabel,
                        defaultTeacher = if (existing.infoManuallyEdited) existing.defaultTeacher else (pc.defaultTeacher ?: existing.defaultTeacher),
                        unscheduledWeeksCsv = if (existing.infoManuallyEdited && pc.unscheduledWeeks.isEmpty()) existing.unscheduledWeeksCsv else WeekCodec.encode(pc.unscheduledWeeks),
                        note = existing.note.ifBlank { pc.note }
                    )
                )
                updated++
            }
        }

        var deletedCourses = 0
        var keptOldCourses = 0
        if (!replaceAll) {
            for (ec in existingCourses) {
                if (ec.originKey != null && ec.id !in matchedExistingIds) {
                    val states = existingSlotsByCourse[ec.id].orEmpty().map { it.toState() }
                    if (CourseSyncPlanner.shouldDeleteMissingImportedCourse(ec.infoManuallyEdited, ec.creditManuallyEdited, states)) {
                        courseDao.delete(ec)
                        deletedCourses++
                    } else {
                        keptOldCourses++
                    }
                }
            }
        }

        ScheduleImportSummary(inserted, updated, deletedCourses, keptManualSlots, keptOldCourses)
    }

    suspend fun buildExportCsv(semesterId: Long): String {
        val sem = semesterDao.getById(semesterId)
        val courses = courseDao.getForSemester(semesterId)
        val slots = courseDao.getSlotsForSemester(semesterId)
        return CourseCsvExporter.buildCsv(
            termCode = sem?.termCode ?: "",
            courses = courses.map { ExportCourseRow(it.id, it.name, it.courseCode, it.credit, it.defaultTeacher) },
            slots = slots.map { ExportSlotRow(it.courseId, it.dayOfWeek, it.startSection, it.endSection, it.weeksCsv, it.room, it.teacher, it.groupLabel) },
            unscheduledWeeksByCourse = courses.associate { it.id to WeekCodec.decode(it.unscheduledWeeksCsv) }
        )
    }

    /** 保存待办并返回带真实自增 id 的实体（供精确闹钟 PendingIntent 区分不同条目）。 */
    suspend fun upsertTodo(entity: TodoEntity): TodoEntity {
        val toSave = entity.copy(createdAt = if (entity.createdAt == 0L) System.currentTimeMillis() else entity.createdAt)
        val newId = todoDao.upsert(toSave)
        return if (toSave.id == 0L) toSave.copy(id = newId) else toSave
    }

    suspend fun deleteTodo(entity: TodoEntity) = todoDao.delete(entity)

    /** 保存日程并返回带真实自增 id 的实体。 */
    suspend fun upsertEvent(entity: ScheduleEventEntity): ScheduleEventEntity {
        val newId = eventDao.upsert(entity)
        return if (entity.id == 0L) entity.copy(id = newId) else entity
    }

    suspend fun deleteEvent(entity: ScheduleEventEntity) = eventDao.delete(entity)

    // ---------- GPA 计算条目 ----------
    /** 批量加入 GPA 列表，按“课程名+编号”去重；返回 (新加入条数, 已存在跳过条数)。 */
    suspend fun addGpaEntries(drafts: List<GpaEntryDraft>): Pair<Int, Int> = db.withTransaction {
        var added = 0
        var skipped = 0
        var order = gpaDao.maxSortOrder()
        for (d in drafts) {
            val cleanName = d.name.trim()
            if (cleanName.isEmpty()) continue
            val ref = gpaRefKey(cleanName, d.courseCode)
            if (gpaDao.findByRefKey(ref) != null) {
                skipped++
                continue
            }
            order++
            gpaDao.insert(
                GpaEntryEntity(
                    refKey = ref,
                    name = cleanName,
                    courseCode = d.courseCode.trim(),
                    creditText = if (d.credit != null) CreditFormat.format(d.credit) else "",
                    gradePointText = "",
                    source = d.source,
                    sortOrder = order
                )
            )
            added++
        }
        Pair(added, skipped)
    }

    suspend fun addGpaManualEntry(name: String, creditText: String): Boolean {
        val clean = name.trim()
        if (clean.isEmpty()) return false
        val ref = gpaRefKey(clean, "")
        if (gpaDao.findByRefKey(ref) != null) return false
        gpaDao.insert(
            GpaEntryEntity(
                refKey = ref,
                name = clean,
                courseCode = "",
                creditText = creditText.trim(),
                gradePointText = "",
                source = "手动",
                sortOrder = gpaDao.maxSortOrder() + 1
            )
        )
        return true
    }

    suspend fun updateGpaCreditText(id: Long, text: String) = gpaDao.updateCreditText(id, text)
    suspend fun updateGpaGradePointText(id: Long, text: String) = gpaDao.updateGradePointText(id, text)
    suspend fun deleteGpaEntry(entity: GpaEntryEntity) = gpaDao.delete(entity)
    suspend fun clearGpaEntries() = gpaDao.deleteAll()

    /** 给 GPA 列表里学分留空的条目按培养方案自动匹配学分（忽略已修/未修），不覆盖已填学分。 */
    suspend fun autoFillMissingGpaCredits(semesterId: Long?, cohortYearHint: Int?): Pair<Int, Int> = db.withTransaction {
        val sem = if (semesterId != null) semesterDao.getById(semesterId) else null
        val relTerm = ScheduleLogic.relativeTermOf(sem?.termCode, sem?.cohortYear ?: getPlanCohortYear() ?: cohortYearHint)
        val plan = getPlanDrafts()
        var filled = 0
        var missing = 0
        for (e in gpaDao.getAll()) {
            if (e.creditText.isNotBlank()) continue
            val m = CreditMatcher.match(
                ParsedCourse(e.name, TextNorm.name(e.name)),
                plan,
                CreditMatcher.Options(relTerm)
            )
            if (m.credit != null) {
                gpaDao.updateCreditText(e.id, CreditFormat.format(m.credit))
                filled++
            } else missing++
        }
        Pair(filled, missing)
    }

    private fun gpaRefKey(name: String, code: String): String = "${TextNorm.name(name)}|${code.trim()}"

    private fun PlanCourseEntity.toDraft() = PlanCourseDraft(
        localId = id,
        categoryGroup = categoryGroup,
        courseCode = courseCode,
        name = name,
        credit = credit,
        lectureHours = lectureHours,
        practiceHours = practiceHours,
        computerHours = computerHours,
        labHours = labHours,
        otherHours = otherHours,
        totalHours = totalHours,
        openTerms = WeekCodec.parseTermSet(openTermsCsv),
        courseNature = courseNature,
        courseAttribute = courseAttribute,
        completionStatus = completionStatus,
        sourceRow = sourceRow
    )

    private fun PlanCourseDraft.toEntity() = PlanCourseEntity(
        categoryGroup = categoryGroup,
        courseCode = courseCode,
        name = name,
        credit = credit,
        lectureHours = lectureHours,
        practiceHours = practiceHours,
        computerHours = computerHours,
        labHours = labHours,
        otherHours = otherHours,
        totalHours = totalHours,
        openTermsCsv = WeekCodec.encode(openTerms),
        courseNature = courseNature,
        courseAttribute = courseAttribute,
        completionStatus = completionStatus,
        sourceRow = sourceRow
    )

    private fun CourseSlotEntity.toParsed() = ParsedSlot(
        dayOfWeek = dayOfWeek,
        startSection = startSection,
        endSection = endSection,
        weeks = WeekCodec.decode(weeksCsv),
        room = room,
        teacher = teacher,
        groupLabel = groupLabel
    )

    private fun CourseSlotEntity.toState() = ExistingSlotState(
        id = id,
        dayOfWeek = dayOfWeek,
        startSection = startSection,
        endSection = endSection,
        weeksCsv = weeksCsv,
        source = source,
        manuallyEdited = manuallyEdited,
        originSignature = originSignature
    )
}
