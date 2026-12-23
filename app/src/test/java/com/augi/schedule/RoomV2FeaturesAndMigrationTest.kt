package com.augi.schedule

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import org.robolectric.RuntimeEnvironment
import com.augi.schedule.data.db.AppDatabase
import com.augi.schedule.data.db.GpaEntryEntity
import com.augi.schedule.data.db.SemesterEntity
import com.augi.schedule.data.db.TodoEntity
import com.augi.schedule.data.repo.GpaEntryDraft
import com.augi.schedule.data.repo.ScheduleRepository
import com.augi.schedule.domain.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class RoomV2FeaturesAndMigrationTest {

    private val openedDbs = ArrayList<AppDatabase>()

    @After
    fun tearDown() {
        openedDbs.forEach { runCatching { it.close() } }
        openedDbs.clear()
    }

    private fun newInMemoryRepo(context: Context): Pair<AppDatabase, ScheduleRepository> {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        openedDbs.add(db)
        return Pair(db, ScheduleRepository(db))
    }

    private fun planDraft(name: String, credit: Double?, term: Int, hours: Double? = null, code: String = "", row: Int = 1, completed: String = "") =
        PlanCourseDraft(
            categoryGroup = "测试类别",
            courseCode = code,
            name = name,
            credit = credit,
            totalHours = hours,
            openTerms = setOf(term),
            completionStatus = completed,
            sourceRow = row
        )

    @Test
    fun manualPlanCourseOnlyNeedsNameRefillsScheduleCreditsAndSurvivesReimport() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val (db, repo) = newInMemoryRepo(context)

        // 1. 导一份培养方案 + 本学期课表，其中包含培养方案未收录的“党史”
        val plan0 = PlanParseResult(
            courses = listOf(planDraft("电路", 2.5, 3, 40.0, "0831", 1)),
            title = "测试方案", skippedSummaryRows = 0, warnings = emptyList(),
            cohortYear = 2025
        )
        repo.commitPlanImport(plan0)
        val semId = repo.ensureSemester("2026-2027-1", 2025)
        val dangshiId = repo.createManualCourse(semId, "党史", null)
        val dangshiRaw = db.courseDao().getById(dangshiId)!!
        // 模拟从课表导入且未手动改过课程信息的党史（infoManuallyEdited = false）
        db.courseDao().update(dangshiRaw.copy(courseCode = null, infoManuallyEdited = false))

        // 2. 只传课程名称也能加进培养方案（学分可空）
        repo.addManualPlanCourse(name = "某公选课", credit = null)
        val onlyNameRow = db.planCourseDao().getAll().first { it.name == "某公选课" }
        assertEquals("某公选课", onlyNameRow.name)
        assertNull(onlyNameRow.credit)
        assertEquals("", onlyNameRow.courseCode)
        assertTrue("手动添加的行应排在末尾", onlyNameRow.sourceRow < 0)

        // 3. 手动添加“党史 0.5 学分，第3学期”后，课表里未锁定学分的“党史”应自动补上学分
        repo.addManualPlanCourse(name = "党史", credit = 0.5, courseCode = "1099001", openTermsText = "3")
        val dangshiCourse = db.courseDao().getById(dangshiId)!!
        assertEquals(0.5, dangshiCourse.credit)
        assertEquals("1099001", dangshiCourse.courseCode)
        assertFalse(dangshiCourse.creditManuallyEdited)

        // 4. 之后重新导入培养方案 .xls，手动添加的行不被清掉，重算后依然生效
        repo.commitPlanImport(plan0)
        val names = db.planCourseDao().getAll().map { it.name }
        assertTrue("重导培养方案后手动添加的党史必须保留", names.contains("党史"))
        assertTrue("重导培养方案后手动添加的某公选课必须保留", names.contains("某公选课"))
        assertEquals(0.5, db.courseDao().getById(dangshiId)!!.credit)
    }

    @Test
    fun gpaEntriesSupportAutoCreditDedupeAndIndividualFieldUpdates() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val (db, repo) = newInMemoryRepo(context)

        repo.commitPlanImport(
            PlanParseResult(
                courses = listOf(
                    planDraft("电磁场", 3.0, 3, 48.0, "102100020", 1, "已修"),
                    planDraft("体育", 0.5, 3, 20.0, "SP03", 2, "")
                ),
                title = "方案", skippedSummaryRows = 0, warnings = emptyList(),
                cohortYear = 2025
            )
        )

        val (added1, skipped1) = repo.addGpaEntries(
            listOf(
                GpaEntryDraft("电磁场", "102100020", 3.0, "培养方案"),
                GpaEntryDraft("电磁场", "102100020", 3.0, "培养方案")
            )
        )
        assertEquals(1, added1)
        assertEquals(1, skipped1)

        // 同学分库搜索补入未填学分的条目时自动匹配；已填的学分不被覆盖
        repo.addGpaManualEntry("体育", "")
        val fill = repo.autoFillMissingGpaCredits(semesterId = null, cohortYearHint = 2025)
        assertEquals(1, fill.first)

        val all = db.gpaDao().getAll()
        val em = all.first { it.name == "电磁场" }
        val pe = all.first { it.name == "体育" }
        assertEquals("3.0", em.creditText)
        assertEquals("0.5", pe.creditText)

        repo.updateGpaGradePointText(em.id, "4.3")
        repo.updateGpaGradePointText(pe.id, "4.0")
        repo.updateGpaCreditText(pe.id, "1.0")
        val updated = db.gpaDao().getAll()
        val emU = updated.first { it.id == em.id }
        val peU = updated.first { it.id == pe.id }
        assertEquals("3.0", emU.creditText) // 改绩点不动学分
        assertEquals("4.3", emU.gradePointText)
        assertEquals("1.0", peU.creditText) // 改学分不动绩点
        assertEquals("4.0", peU.gradePointText)

        repo.deleteGpaEntry(emU)
        assertEquals(1, db.gpaDao().getAll().size)
        repo.clearGpaEntries()
        assertTrue(db.gpaDao().getAll().isEmpty())
    }

    @Test
    fun migrationFromV1ToV2KeepsAllOldTablesDataAndEnablesGpaTable() {
        val context = RuntimeEnvironment.getApplication()
        val dbFile = File(context.cacheDir, "migration_v1_v2_test.db")
        if (dbFile.exists()) dbFile.delete()

        // 第一步：用 Room v2 建出一个“结构 100% 与 Room 生成规范一致”的数据库并写入测试数据
        val seedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.absolutePath)
            .allowMainThreadQueries()
            .build()
        runBlocking {
            seedDb.semesterDao().insert(SemesterEntity(termCode = "2026-2027-1", cohortYear = 2025, totalWeeks = 20))
            seedDb.todoDao().upsert(TodoEntity(title = "保留我的期末复习待办", note = "期末复习"))
            seedDb.planCourseDao().insertAll(
                listOf(
                    com.augi.schedule.data.db.PlanCourseEntity(
                        categoryGroup = "必修", courseCode = "000123", name = "已有方案课", credit = 2.5, sourceRow = 5
                    )
                )
            )
            seedDb.gpaDao().insert(GpaEntryEntity(refKey = "k|1", name = "升级前测试课", creditText = "2.0", gradePointText = "4.0", source = "测试"))
        }

        // 第二步：把数据库退回 v1 形态（删除 v2 新增的 gpa_entries 表和索引、user_version 设为 1、清掉 identity hash），模拟真实 v0.1.1 数据库
        val raw = SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READWRITE)
        raw.execSQL("DROP TABLE IF EXISTS gpa_entries")
        raw.execSQL("DROP INDEX IF EXISTS index_gpa_entries_ref_key")
        raw.execSQL("DELETE FROM room_master_table")
        raw.version = 1
        raw.close()
        seedDb.close()

        // 第三步：用带 MIGRATION_1_2 的 AppDatabase 打开——Room 会执行迁移并严格校验 9 张表的字段、类型、默认值、索引
        val upgraded = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.absolutePath)
            .addMigrations(AppDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()
        openedDbs.add(upgraded)

        assertEquals(2, upgraded.openHelper.readableDatabase.version)
        runBlocking {
            assertEquals("2026-2027-1", upgraded.semesterDao().getAll().single().termCode)
            assertEquals("保留我的期末复习待办", upgraded.todoDao().observeAll().first().single().title)
            assertEquals("已有方案课", upgraded.planCourseDao().getAll().single().name)
            assertEquals(2.5, upgraded.planCourseDao().getAll().single().credit)
            // 升级前的 gpa_entries 是 v1 里不存在的，因此新表为空，且可正常读写
            assertTrue(upgraded.gpaDao().getAll().isEmpty())
            val newId = upgraded.gpaDao().insert(GpaEntryEntity(refKey = "new|1", name = "迁移后新课", creditText = "3.0", gradePointText = "4.5"))
            assertTrue(newId > 0)
            assertEquals("迁移后新课", upgraded.gpaDao().getAll().single().name)
        }

        dbFile.delete()
    }
}
