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

    /** 把 v3 的 todos / schedule_events 精确退回 v2 形态（直接取 Room 生成的 CREATE TABLE 语句剔除 remind_before_minutes 列，避免手抄 schema 偏差）。 */
    private fun recreateWithoutRemindColumn(raw: SQLiteDatabase, table: String) {
        val c = raw.rawQuery("SELECT sql FROM sqlite_master WHERE type='table' AND name=?", arrayOf(table))
        val createSql = c.use { cur -> check(cur.moveToFirst()); cur.getString(0) }
        val colRegex = Regex(",\\s*`remind_before_minutes`\\s+INTEGER")
        require(colRegex.containsMatchIn(createSql)) { "未找到 remind_before_minutes 列：$createSql" }
        val v2Sql = colRegex.replaceFirst(createSql, "").replaceFirst("`$table`", "`${table}_v2_tmp`")
        raw.execSQL(v2Sql)
        val cols = ArrayList<String>()
        raw.rawQuery("PRAGMA table_info(`$table`)", null).use { pc ->
            while (pc.moveToNext()) {
                val name = pc.getString(pc.getColumnIndexOrThrow("name"))
                if (name != "remind_before_minutes") cols.add("`$name`")
            }
        }
        val colList = cols.joinToString(",")
        raw.execSQL("INSERT INTO `${table}_v2_tmp` ($colList) SELECT $colList FROM `$table`")
        raw.execSQL("DROP TABLE `$table`")
        raw.execSQL("ALTER TABLE `${table}_v2_tmp` RENAME TO `$table`")
        if (table == "todos") {
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_todos_course_id` ON `todos` (`course_id`)")
        }
    }

    @Test
    fun migrationFromV1ToV3KeepsAllOldTablesDataAndEnablesGpaAndRemindColumns() {
        val context = RuntimeEnvironment.getApplication()
        val dbFile = File(context.cacheDir, "migration_v1_v3_test.db")
        if (dbFile.exists()) dbFile.delete()

        // 第一步：用当前 Room v3 建出结构 100% 规范的库并写入旧数据
        val seedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.absolutePath)
            .allowMainThreadQueries()
            .build()
        runBlocking {
            seedDb.semesterDao().insert(SemesterEntity(termCode = "2026-2027-1", cohortYear = 2025, totalWeeks = 20))
            seedDb.todoDao().upsert(TodoEntity(title = "保留我的期末复习待办", note = "期末复习", dueDateEpochDay = 20400L, dueMinuteOfDay = 1200))
            seedDb.scheduleEventDao().upsert(
                com.augi.schedule.data.db.ScheduleEventEntity(title = "保留的旧日程", startEpochDay = 20400L, startMinute = 840, endEpochDay = 20400L, endMinute = 960)
            )
            seedDb.planCourseDao().insertAll(
                listOf(
                    com.augi.schedule.data.db.PlanCourseEntity(
                        categoryGroup = "必修", courseCode = "000123", name = "已有方案课", credit = 2.5, sourceRow = 5
                    )
                )
            )
            seedDb.gpaDao().insert(GpaEntryEntity(refKey = "k|1", name = "升级前测试课", creditText = "2.0", gradePointText = "4.0", source = "测试"))
        }

        // 第二步：退回 v1 形态（删除 v2 新增的 gpa_entries，todos/schedule_events 去掉 v3 新增提醒列，version=1）
        val raw = SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READWRITE)
        raw.execSQL("PRAGMA foreign_keys=OFF")
        raw.execSQL("DROP TABLE IF EXISTS gpa_entries")
        raw.execSQL("DROP INDEX IF EXISTS index_gpa_entries_ref_key")
        recreateWithoutRemindColumn(raw, "todos")
        recreateWithoutRemindColumn(raw, "schedule_events")
        raw.execSQL("DELETE FROM room_master_table")
        raw.version = 1
        raw.close()
        seedDb.close()

        // 第三步：链式执行 MIGRATION_1_2 + MIGRATION_2_3，Room 严格校验全部表字段、外键、索引
        val upgraded = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.absolutePath)
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3)
            .allowMainThreadQueries()
            .build()
        openedDbs.add(upgraded)

        assertEquals(3, upgraded.openHelper.readableDatabase.version)
        runBlocking {
            assertEquals("2026-2027-1", upgraded.semesterDao().getAll().single().termCode)
            val todos = upgraded.todoDao().observeAll().first()
            assertEquals("保留我的期末复习待办", todos.single().title)
            assertNull(todos.single().remindBeforeMinutes)
            assertEquals(20400L, todos.single().dueDateEpochDay)
            val events = upgraded.scheduleEventDao().getAllList()
            assertEquals("保留的旧日程", events.single().title)
            assertNull(events.single().remindBeforeMinutes)
            assertEquals("已有方案课", upgraded.planCourseDao().getAll().single().name)
            assertEquals(2.5, upgraded.planCourseDao().getAll().single().credit)
            assertTrue(upgraded.gpaDao().getAll().isEmpty())
            val newId = upgraded.gpaDao().insert(GpaEntryEntity(refKey = "new|1", name = "迁移后新课", creditText = "3.0", gradePointText = "4.5"))
            assertTrue(newId > 0)
        }
        runCatching { dbFile.delete() }
    }

    @Test
    fun migrationFromV2ToV3PreservesDataAndRepoReturnsRealIds(): Unit = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val dbFile = File(context.cacheDir, "migration_v2_v3_test.db")
        if (dbFile.exists()) dbFile.delete()

        val seedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.absolutePath)
            .allowMainThreadQueries()
            .build()
        runBlocking {
            seedDb.todoDao().upsert(TodoEntity(title = "v2旧待办", dueDateEpochDay = 20500L, dueMinuteOfDay = 600))
            seedDb.scheduleEventDao().upsert(
                com.augi.schedule.data.db.ScheduleEventEntity(title = "v2旧日程", startEpochDay = 20500L, startMinute = 900, endEpochDay = 20500L, endMinute = 1000)
            )
        }
        seedDb.close()

        val raw = SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READWRITE)
        raw.execSQL("PRAGMA foreign_keys=OFF")
        recreateWithoutRemindColumn(raw, "todos")
        recreateWithoutRemindColumn(raw, "schedule_events")
        raw.execSQL("DELETE FROM room_master_table")
        raw.version = 2
        raw.close()

        val upgraded = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.absolutePath)
            .addMigrations(AppDatabase.MIGRATION_2_3)
            .allowMainThreadQueries()
            .build()
        openedDbs.add(upgraded)
        assertEquals(3, upgraded.openHelper.readableDatabase.version)

        val repo = ScheduleRepository(upgraded)
        val oldTodo = upgraded.todoDao().getAllList().single()
        assertEquals("v2旧待办", oldTodo.title)
        assertNull(oldTodo.remindBeforeMinutes)

        // 更新提醒并新增日程：验证新列正常持久化，且 repository 返回带真实自增主键的实体（用于闹钟 requestCode 不撞车）
        val updatedTodo = repo.upsertTodo(oldTodo.copy(remindBeforeMinutes = 15))
        assertTrue(updatedTodo.id > 0L)
        assertEquals(15, updatedTodo.remindBeforeMinutes)
        assertEquals(15, upgraded.todoDao().getAllList().single().remindBeforeMinutes)

        val savedEvent1 = repo.upsertEvent(
            com.augi.schedule.data.db.ScheduleEventEntity(title = "新日程1", startEpochDay = 20501L, startMinute = 600, endEpochDay = 20501L, endMinute = 700, remindBeforeMinutes = 30)
        )
        val savedEvent2 = repo.upsertEvent(
            com.augi.schedule.data.db.ScheduleEventEntity(title = "新日程2", startEpochDay = 20501L, startMinute = 800, endEpochDay = 20501L, endMinute = 900)
        )
        assertTrue(savedEvent1.id > 0L)
        assertTrue(savedEvent2.id > savedEvent1.id)
        assertEquals(30, savedEvent1.remindBeforeMinutes)
        assertNull(savedEvent2.remindBeforeMinutes)
        assertEquals(3, upgraded.scheduleEventDao().getAllList().size)

        runCatching { upgraded.close() }
        runCatching { dbFile.delete() }
    }
}
