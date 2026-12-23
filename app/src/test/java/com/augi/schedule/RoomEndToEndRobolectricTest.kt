package com.augi.schedule

import androidx.room.Room
import com.augi.schedule.data.db.AppDatabase
import com.augi.schedule.data.db.CourseSlotEntity
import com.augi.schedule.data.db.ScheduleEventEntity
import com.augi.schedule.data.db.SectionTimeEntity
import com.augi.schedule.data.db.TodoEntity
import com.augi.schedule.data.repo.ScheduleRepository
import com.augi.schedule.domain.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class RoomEndToEndRobolectricTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: ScheduleRepository

    @Before
    fun setUp() {
        val ctx = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = ScheduleRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun planResultFromFixtures(): PlanParseResult = PlanParseResult(
        title = "2025级培养方案及完成情况",
        cohortYear = 2025,
        courses = Fixtures.samplePlan(),
        skippedSummaryRows = 1,
        warnings = emptyList()
    )

    private suspend fun importFixturePlan(): com.augi.schedule.data.repo.PlanImportSummary =
        repo.commitPlanImport(planResultFromFixtures(), strictExcludeCompleted = false)

    private suspend fun importFixtureSchedule(
        semId: Long,
        touchedKeys: Set<String> = emptySet(),
        creditOverrides: Map<String, Double?> = emptyMap(),
        replaceAll: Boolean = false
    ) = run {
        val parsed = ScheduleParser.parse(Fixtures.currentLikeGrid())
        val plan = repo.getPlanDrafts()
        val sem = db.semesterDao().getById(semId)!!
        val relTerm = ScheduleLogic.relativeTermOf(sem.termCode, sem.cohortYear ?: 2025)
        val previewCredits = HashMap<String, Double?>()
        for (pc in parsed.courses) {
            previewCredits[pc.originKey] = creditOverrides[pc.originKey]
                ?: CreditMatcher.match(pc, plan, CreditMatcher.Options(relTerm, false)).credit
        }
        repo.commitScheduleImport(
            semesterId = semId,
            parsed = parsed,
            cohortYear = sem.cohortYear ?: 2025,
            week1MondayEpochDay = null,
            totalWeeks = 20,
            previewCredits = previewCredits,
            manualCreditKeys = touchedKeys,
            strictExcludeCompleted = false,
            replaceAll = replaceAll
        )
    }

    @Test
    fun commitPlanAndScheduleWriteRoomAndPersistCreditsAndSlots() = runBlocking {
        val expectedPlanCount = Fixtures.samplePlan().size
        val planSummary = importFixturePlan()
        assertEquals(expectedPlanCount, planSummary.insertedPlanRows)
        assertEquals(2025, repo.getPlanCohortYear())
        val planDrafts = repo.getPlanDrafts()
        assertEquals(expectedPlanCount, planDrafts.size)
        assertTrue(planDrafts.first { it.courseCode == "083110003" }.courseCode == "083110003")

        val semId = repo.ensureSemester("2026-2027-1", 2025)
        val summary = importFixtureSchedule(semId)
        assertEquals(15, summary.insertedCourses)
        assertEquals(0, summary.updatedCourses)

        val courses = db.courseDao().getForSemester(semId)
        val slots = db.courseDao().getSlotsForSemester(semId)
        assertEquals(15, courses.size)
        val byKey = courses.associateBy { it.originKey }
        assertEquals(3.0, byKey[TextNorm.name("电磁场")]!!.credit)
        assertEquals("102100020", byKey[TextNorm.name("电磁场")]!!.courseCode)
        assertEquals(2.5, byKey[TextNorm.name("电路原理")]!!.credit) // 已修回退
        assertEquals(1.5, byKey[TextNorm.name("C语言程序设计")]!!.credit)
        assertNull(byKey[TextNorm.name("党史")]!!.credit)
        assertEquals("105100020", byKey[TextNorm.name("C语言程序设计")]!!.courseCode)

        // 集中实践未固定周次入库可回读
        val lab = byKey[TextNorm.name("电路综合实验(A)")]!!
        assertEquals("5,6,7,8,9", lab.unscheduledWeeksCsv)
        assertEquals(0, slots.count { it.courseId == lab.id })

        // C 语言两个固定时段都关联到正确的课程主键
        val cProg = byKey[TextNorm.name("C语言程序设计")]!!
        assertEquals(2, slots.count { it.courseId == cProg.id })
    }

    @Test
    fun manualLocksAndManualSlotsSurviveReimportAndPlanReimport() = runBlocking {
        importFixturePlan()
        val semId = repo.ensureSemester("2026-2027-1", 2025)
        importFixtureSchedule(semId)

        // 1. 用户手动改体育学分为 1.5 并锁定；手动改 C 语言某条时段教室；再加一条纯手动时段
        val pe = db.courseDao().getForSemester(semId).first { it.originKey == TextNorm.name("体育") }
        repo.saveCourseManual(pe.copy(credit = 1.5), lockCredit = true, lockInfo = false)

        val cProg = db.courseDao().getForSemester(semId).first { it.name == "C语言程序设计" }
        val cSlot = db.courseDao().getSlotsForCourse(cProg.id).first()
        repo.saveSlotManual(cSlot.copy(room = "自定义机房9", teacher = "用户改的老师"))
        val newManualSlot = CourseSlotEntity(
            courseId = cProg.id, dayOfWeek = 1, startSection = 9, endSection = 10,
            weeksCsv = "2,3,4", room = "手动自习室", source = "MANUAL", manuallyEdited = true
        )
        repo.saveSlotManual(newManualSlot)
        val manualCourseId = repo.createManualCourse(semId, "自习小组", 0.0)

        val beforeManualSlots = db.courseDao().getSlotsForCourse(cProg.id).size
        assertEquals(3, beforeManualSlots)

        // 2. 重导课表（replaceAll=false），新文件把电磁场周次变动
        val reSummary = importFixtureSchedule(semId, replaceAll = false)
        assertTrue(reSummary.keptManualSlots >= 2)

        val peAfter = db.courseDao().getById(pe.id)!!
        assertEquals(1.5, peAfter.credit)
        assertTrue(peAfter.creditManuallyEdited)

        val cSlotsAfter = db.courseDao().getSlotsForCourse(cProg.id)
        assertTrue("用户改过的时段教室必须保留", cSlotsAfter.any { it.room == "自定义机房9" && it.teacher == "用户改的老师" })
        assertTrue("纯手动时段必须保留", cSlotsAfter.any { it.source == "MANUAL" && it.room == "手动自习室" })
        assertNotNull("手动添加的课程不能因重导丢失", db.courseDao().getById(manualCourseId))

        // 3. 重导培养方案：电磁场学分改成 4.0，体育未修改成 9.9
        val modifiedPlan = planResultFromFixtures().let { r ->
            r.copy(
                courses = r.courses.map { d ->
                    when {
                        d.name == "电磁场" -> d.copy(credit = 4.0)
                        d.name == "体育" && !d.isCompleted -> d.copy(credit = 9.9)
                        else -> d
                    }
                }
            )
        }
        repo.commitPlanImport(modifiedPlan, strictExcludeCompleted = false)
        assertEquals("未锁定的电磁场应随培养方案自动更新为 4.0", 4.0, db.courseDao().getById(db.courseDao().getForSemester(semId).first { it.name == "电磁场" }.id)!!.credit)
        assertEquals("手动锁定过的体育学分必须保持 1.5", 1.5, db.courseDao().getById(pe.id)!!.credit)

        // 4. 按方案重算解锁：新培养方案里体育未修已改成 9.9，解锁后应重算为 9.9（证明用的是新库数据且解除锁定）
        repo.rematchSingleCourseCredit(pe.id, strictExcludeCompleted = false)
        assertEquals(9.9, db.courseDao().getById(pe.id)!!.credit)
        assertFalse(db.courseDao().getById(pe.id)!!.creditManuallyEdited)

        // 5. replaceAll=true 会清空本学期重建，但绝不影响另一个学期
        val otherSem = repo.ensureSemester("2025-2026-1", 2025)
        val otherCourseId = repo.createManualCourse(otherSem, "上学期课程", 2.0)
        repo.commitScheduleImport(
            semesterId = semId,
            parsed = ScheduleParser.parse(Fixtures.currentLikeGrid()),
            cohortYear = 2025,
            week1MondayEpochDay = null,
            totalWeeks = 20,
            previewCredits = emptyMap(),
            manualCreditKeys = emptySet(),
            strictExcludeCompleted = false,
            replaceAll = true
        )
        assertNotNull(db.courseDao().getById(otherCourseId))
        assertTrue(db.courseDao().getForSemester(semId).none { it.creditManuallyEdited })
    }

    @Test
    fun foreignKeysCascadeSlotsAndSetNullTodoAndDeleteSemesterCleansAll() = runBlocking {
        importFixturePlan()
        val semId = repo.ensureSemester("2026-2027-1", 2025)
        val cid = repo.createManualCourse(semId, "电磁场", 3.0)
        repo.saveSlotManual(
            CourseSlotEntity(
                courseId = cid, dayOfWeek = 3, startSection = 3, endSection = 4,
                weeksCsv = "1,2,3", room = "二东503"
            )
        )
        val secEntity = SectionTimeEntity(semesterId = semId, sectionNo = 3, startMinute = 600, endMinute = 645)
        repo.replaceSectionTimes(semId, listOf(secEntity))
        assertEquals(1, db.courseDao().getSlotsForSemester(semId).size)

        repo.upsertTodo(
            TodoEntity(title = "复习电磁场公式", courseId = cid, priority = 2, dueDateEpochDay = 20400L)
        )
        val todoBefore = repo.todos.first().first()
        assertEquals(cid, todoBefore.courseId)

        val courseEntity = db.courseDao().getById(cid)!!
        repo.deleteCourse(courseEntity)

        assertTrue("删课程应级联删除它的时段", db.courseDao().getSlotsForSemester(semId).isEmpty())
        val todoAfter = repo.todos.first().first()
        assertEquals("待办本身不应被删", todoBefore.id, todoAfter.id)
        assertNull("关联课程删除后待办的 course_id 应被外键 SET_NULL", todoAfter.courseId)

        // 再建一组数据测 deleteSemester
        val cid2 = repo.createManualCourse(semId, "测试课", 1.0)
        repo.saveSlotManual(CourseSlotEntity(courseId = cid2, dayOfWeek = 2, startSection = 1, endSection = 2, weeksCsv = "1-4"))
        repo.replaceSectionTimes(semId, listOf(secEntity))
        repo.upsertEvent(
            ScheduleEventEntity(
                title = "组会", startEpochDay = 20400, startMinute = 540, endEpochDay = 20400, endMinute = 600
            )
        )
        val semEntity = db.semesterDao().getById(semId)!!
        repo.deleteSemester(semEntity)
        assertNull(db.semesterDao().getById(semId))
        assertTrue(db.courseDao().getForSemester(semId).isEmpty())
        assertTrue(db.courseDao().getSlotsForSemester(semId).isEmpty())
        assertEquals(0, db.semesterDao().observeSectionTimes(semId).first().size)
        assertEquals("日程不绑学期，删学期不影响日程", 1, repo.events.first().size)
    }

    @Test
    fun exportCsvFromDatabaseAndReimportIntoNewSemesterMatchesExactly() = runBlocking {
        importFixturePlan()
        val sem1 = repo.ensureSemester("2026-2027-1", 2025)
        importFixtureSchedule(sem1)

        // 给党史手动填 1.0 学分、手动改体育课程编号，并建一门没有固定时段的手动课
        val dangshi = db.courseDao().getForSemester(sem1).first { it.name == "党史" }
        repo.saveCourseManual(dangshi.copy(credit = 1.0), lockCredit = true, lockInfo = false)
        val pe = db.courseDao().getForSemester(sem1).first { it.name == "体育" }
        repo.saveCourseManual(pe.copy(courseCode = "CUSTOM001"), lockCredit = false, lockInfo = true)
        repo.createManualCourse(sem1, "无固定时间阅读课", 0.5)

        val csv = repo.buildExportCsv(sem1)
        assertTrue(csv.startsWith("\uFEFF"))

        val grid = TableFileReader.read(csv.toByteArray(Charsets.UTF_8), "backup.csv")
        val parsedCsv = ScheduleParser.parse(grid)
        val sem2 = repo.ensureSemester(parsedCsv.termCode ?: "2026-2027-1", 2025)
        // sem2 是全新学期；把 sem1 的 termCode 改掉以便验证跨学期导入代码路径，或直接导入同 termCode 新 semId
        val previewCredits = parsedCsv.courses.associate { it.originKey to it.csvCredit }
        repo.commitScheduleImport(
            semesterId = sem2,
            parsed = parsedCsv,
            cohortYear = 2025,
            week1MondayEpochDay = null,
            totalWeeks = 20,
            previewCredits = previewCredits,
            manualCreditKeys = emptySet(),
            strictExcludeCompleted = false,
            replaceAll = true
        )

        val c1 = db.courseDao().getForSemester(sem1)
        val c2 = db.courseDao().getForSemester(sem2)
        assertEquals(c1.map { it.name }.toSet(), c2.map { it.name }.toSet())
        assertEquals(c1.map { it.credit }.sumOf { it ?: 0.0 }, c2.map { it.credit }.sumOf { it ?: 0.0 }, 1e-6)
        assertEquals(1.0, c2.first { it.name == "党史" }.credit)
        assertEquals(0.5, c2.first { it.name == "无固定时间阅读课" }.credit)
        assertTrue(c2.first { it.name == "无固定时间阅读课" }.let { db.courseDao().getSlotsForCourse(it.id).isEmpty() })
        // 课程编号因 CSV 也包含，应原样恢复
        assertEquals("CUSTOM001", c2.first { it.name == "体育" }.courseCode)
        assertEquals(
            db.courseDao().getSlotsForSemester(sem1).size,
            db.courseDao().getSlotsForSemester(sem2).size
        )
    }
}
