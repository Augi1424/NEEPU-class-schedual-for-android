package com.augi.schedule

import com.augi.schedule.domain.*
import org.junit.Assert.*
import org.junit.Assume
import org.junit.Test
import java.io.File

/**
 * 真实 .xls 回归测试：
 * 文件含姓名/学号/成绩，绝不放进 src/test/resources 或打进 APK。
 * 本地运行时通过 -PcourseappCurrentSchedule=... -PcourseappOldSchedule=... -PcourseappPlan=... 传入路径；
 * 未传参时自动跳过（Assume），因此其他同学或 CI 编译源码不会报错。
 */
class RealFixtureRegressionTest {

    private fun fileProp(sysKey: String): File? {
        val p = System.getProperty(sysKey)
        Assume.assumeTrue("未提供真实文件参数 $sysKey，跳过真文件回归", !p.isNullOrBlank() && File(p).isFile)
        return File(p)
    }

    @Test
    fun realPlanXlsMatchesKnownFacts() {
        val f = fileProp("courseapp.plan") ?: return
        val grid = TableFileReader.read(f.readBytes(), f.name)
        val plan = PlanParser.parse(grid)
        assertEquals(2025, plan.cohortYear)
        assertEquals(130, plan.courses.size)
        // 2026-12-25 11:45 起本机培养方案原件更新为纯课程设置表：删除了逐门「完成情况」列，仅大类标题保留「应修 x / 已修 y」汇总，
        // 因此当前原件逐门 completionStatus 均为空（isCompleted 全为 false）；
        // 带「完成情况」列时 isCompleted（以「已修」开头）的识别仍由 ParserAndCreditTest.planParserSkipsMergedBannersAndSubtotals 覆盖。
        assertEquals(0, plan.courses.count { it.isCompleted })
        assertEquals(130, plan.courses.count { it.completionStatus.isBlank() })
        assertTrue("大类横幅的应修/已修汇总后缀不得混入分组名", plan.courses.any { it.categoryGroup == "普通教育课程" })
        assertTrue("课程编号前导 0 必须保留", plan.courses.any { it.courseCode.startsWith("0") && it.courseCode.length == 9 })
        assertTrue(plan.courses.all { it.name != "合计" && it.name != "小计" })
        assertTrue(plan.courses.any { it.name == "毕业教育" && it.credit == 0.0 })
    }

    @Test
    fun realCurrentScheduleMatches16Courses27SlotsAndCredits() {
        val planFile = fileProp("courseapp.plan") ?: return
        val curFile = fileProp("courseapp.currentSchedule") ?: return
        val plan = PlanParser.parse(TableFileReader.read(planFile.readBytes(), planFile.name)).courses
        val parsed = ScheduleParser.parse(TableFileReader.read(curFile.readBytes(), curFile.name), curFile.name)
        assertEquals("2026-2027-1", parsed.termCode)
        assertEquals(16, parsed.courses.size)
        assertEquals(27, parsed.courses.sumOf { it.slots.size })

        val results = parsed.courses.associate { it.originKey to CreditMatcher.match(it, plan, CreditMatcher.Options(3)) }
        fun creditOf(name: String) = results[TextNorm.name(name)]?.credit

        assertEquals(2.0, creditOf("金工实习"))
        assertEquals(3.0, creditOf("电磁场"))
        assertEquals(2.5, creditOf("数字电子技术基础"))
        assertEquals(2.5, creditOf("电路原理"))
        assertEquals(3.0, creditOf("马克思主义基本原理"))
        assertEquals(0.5, creditOf("体育"))
        assertEquals(2.5, creditOf("大学英语"))
        assertEquals(2.5, creditOf("大学物理C"))
        assertEquals(0.5, creditOf("形势与政策教育"))
        assertEquals(1.5, creditOf("C语言程序设计"))
        assertEquals(2.0, creditOf("数值分析"))
        assertEquals(0.5, creditOf("大学生职业发展与就业指导"))
        assertEquals(2.5, creditOf("信号与系统(B)"))
        assertEquals(0.5, creditOf("电路综合实验(A)"))
        assertEquals(0.5, creditOf("电子技术综合实验"))
        assertNull(creditOf("党史"))
        assertEquals(15, results.values.count { it.credit != null })

        val cProg = parsed.courses.first { TextNorm.name(it.name) == TextNorm.name("C语言程序设计") }
        assertEquals(setOf(6, 7), cProg.slots.map { it.dayOfWeek }.toSet())
        assertEquals(24, cProg.inferredHours)
    }

    @Test
    fun realOldScheduleMatches3Courses5SlotsAndUserLockProtection() {
        val planFile = fileProp("courseapp.plan") ?: return
        val oldFile = fileProp("courseapp.oldSchedule") ?: return
        val plan = PlanParser.parse(TableFileReader.read(planFile.readBytes(), planFile.name)).courses
        val parsed = ScheduleParser.parse(TableFileReader.read(oldFile.readBytes(), oldFile.name), oldFile.name)
        assertEquals("2025-2026-1", parsed.termCode)
        assertEquals(3, parsed.courses.size)
        assertEquals(5, parsed.courses.sumOf { it.slots.size })

        val results = parsed.courses.associate { it.originKey to CreditMatcher.match(it, plan, CreditMatcher.Options(1)) }
        assertEquals(49, parsed.courses.sumOf { c -> c.slots.sumOf { s -> s.weeks.size } })
        println("OLD_COURSES=" + parsed.courses.joinToString(" | ") { c ->
            "${c.name} slots=${c.slots.size} hrs=${c.inferredHours} credit=${results[c.originKey]?.credit} status=${results[c.originKey]?.status}"
        })
        // 不分已修/未修、按学期打分：第 1 学期对应体育(一) 1.0、大学英语(一) 2.0、思想道德与法治 3.0
        assertEquals(1.0, results[TextNorm.name("体育")]?.credit)
        assertEquals(CreditMatchStatus.AUTO_SCORED, results[TextNorm.name("体育")]?.status)
        val third = parsed.courses.first { it.name != "体育" && !it.name.contains("大学英语") }
        val thirdPlanCredits = plan.filter { TextNorm.name(it.name) == third.originKey }.map { it.credit }.toSet()
        assertTrue("第3门课（${third.name}）学分必须来自培养方案同名记录", thirdPlanCredits.contains(results[third.originKey]?.credit))
        assertEquals(3.0, results[third.originKey]?.credit)
        val eng = parsed.courses.first { it.name.contains("大学英语") }
        assertEquals(2.0, results[eng.originKey]?.credit)
        assertEquals(CreditMatchStatus.AUTO_SCORED, results[eng.originKey]?.status)

        // 模拟重导同一课表时用户手动改过的时段和学分受保护（SlotSyncPlanner + CourseSyncPlanner）
        val pe = parsed.courses.first { it.name == "体育" }
        val peSlot = pe.slots.first()
        val manualState = ExistingSlotState(
            id = 101L,
            dayOfWeek = peSlot.dayOfWeek,
            startSection = peSlot.startSection,
            endSection = peSlot.endSection,
            weeksCsv = WeekCodec.encode(peSlot.weeks),
            source = "IMPORT",
            manuallyEdited = true,
            originSignature = peSlot.signature
        )
        val syncPlan = SlotSyncPlanner.sync(listOf(manualState), pe.slots)
        assertEquals(0, syncPlan.toDeleteIds.size)
        assertTrue(syncPlan.toUpdate.none { it.first == 101L })
        assertTrue(CourseSyncPlanner.shouldDeleteMissingImportedCourse(false, true, listOf(manualState)).not())
    }
}
