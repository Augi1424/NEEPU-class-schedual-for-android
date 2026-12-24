package com.augi.schedule

import com.augi.schedule.domain.*
import org.junit.Assert.*
import org.junit.Test

object Fixtures {
    fun planRow(
        row: Int,
        code: String,
        name: String,
        credit: Double?,
        total: Double?,
        term: String,
        status: String = "",
        category: String = "普通教育课程",
        nature: String = "必修课"
    ) = PlanCourseDraft(
        localId = row.toLong(),
        categoryGroup = category,
        courseCode = code,
        name = name,
        credit = credit,
        lectureHours = null,
        practiceHours = null,
        computerHours = null,
        labHours = null,
        otherHours = null,
        totalHours = total,
        openTerms = WeekCodec.parseTermSet(term),
        courseNature = nature,
        courseAttribute = "",
        completionStatus = status,
        sourceRow = row
    )

    fun samplePlan(): List<PlanCourseDraft> = listOf(
        planRow(5, "113110111", "体育", 1.0, 22.0, "1", "已修(88)"),
        planRow(6, "113110112", "体育", 0.5, 20.0, "2"),
        planRow(7, "113110113", "体育", 0.5, 20.0, "3"),
        planRow(8, "113110114", "体育", 0.5, 20.0, "4"),
        planRow(9, "083110001", "大学英语", 2.0, 36.0, "1", "已修(90)"),
        planRow(10, "083110002", "大学英语", 2.5, 36.0, "2", "已修(85)"),
        planRow(11, "083110003", "大学英语", 2.5, 36.0, "3"),
        planRow(12, "083110004", "大学英语", 2.5, 36.0, "4", "已修(91)"),
        planRow(13, "103115001", "思想道德与法治", 3.0, 40.0, "1", "已修(89)"),
        planRow(14, "101100001", "电路原理", 3.0, 48.0, "2", "已修(93)"),
        planRow(15, "101100002", "电路原理", 2.5, 40.0, "3", "已修(93)"),
        planRow(16, "101100010", "数字电子技术基础", 2.5, 36.0, "3", "已修(95)"),
        planRow(17, "102100010", "大学物理C", 2.5, 40.0, "3", "已修(90)"),
        planRow(18, "106100010", "数值分析", 2.0, 32.0, "3", "已修(94)"),
        planRow(19, "103115010", "马克思主义基本原理", 3.0, 40.0, "3"),
        planRow(20, "102100020", "电磁场", 3.0, 48.0, "3"),
        planRow(21, "105100020", "C语言程序设计", 1.5, 24.0, "3"),
        planRow(22, "107100020", "大学生职业发展与就业指导", 0.5, 10.0, "2"),
        planRow(23, "107100021", "大学生职业发展与就业指导", 0.5, 10.0, "5"),
        planRow(24, "104100020", "信号与系统(B)", 2.5, 40.0, "3"),
        planRow(25, "201100020", "金工实习", 2.0, 2.0, "3", category = "实践环节", nature = "集中性实践环节"),
        planRow(26, "202100020", "电路综合实验(A)", 0.5, 1.0, "3", category = "实践环节", nature = "集中性实践环节"),
        planRow(27, "202100021", "电子技术综合实验", 0.5, 1.0, "3", category = "实践环节", nature = "集中性实践环节"),
        planRow(28, "202100022", "电子技术综合实验", 0.5, 1.0, "7", category = "实践环节", nature = "集中性实践环节"),
        planRow(29, "999100001", "毕业教育", 0.0, null, "8")
    )

    /** 模拟东电复杂课表：A1:H1 标题合并、A2:H2 元数据、星期表头在第 3 行（B..H）、B9 备注合并 */
    fun currentLikeGrid(): TableGrid {
        val rows = MutableList(9) { MutableList(8) { "" } }
        rows[0][0] = "学生个人课表"
        rows[1][0] = "学年学期：2026-2027-1    班级：电气2501    专业：电气工程及其自动化"
        val days = listOf("星期一", "星期二", "星期三", "星期四", "星期五", "星期六", "星期日")
        for (i in 0 until 7) rows[2][i + 1] = days[i]
        val big = listOf("第一大节", "第二大节", "第三大节", "第四大节", "第五大节")
        for (i in 0 until 5) rows[3 + i][0] = big[i]

        // 周六 G6: 形势与政策 + C语言（一格多课用空行分隔）
        rows[5][6] = "形势与政策教育\n王老师\n5-8([周])[05-06节]\n东阶6合\n\nC语言程序设计\n李老师\n10-15([周])[05-06节]\n机房8"
        // 周日 H6: C语言（验证星期日映射为 7）
        rows[5][7] = "C语言程序设计\n李老师\n10-15([周])[05-06节]\n机房8"
        // D7: 数值分析 1-5 + 就业指导 7-11（中间第 6 周空档）
        rows[6][3] = "数值分析\n张老师\n1-5([周])[03-04节]\n二东201\n\n大学生职业发展与就业指导\n赵老师\n7-11([周])[03-04节]\n二西305"
        // E8: 信号与系统(B) 带教学班副标题 + 党史
        rows[7][4] = "信号与系统(B)\n(25级A1)\n周老师\n1-10([周])[07-08节]\n二教301\n\n党史\n钱老师\n11-15([周])[07-08节]\n二教302"
        // 体育：groupLabel、全角括号地点、离散逗号周次
        rows[3][7] = "体育\n(足球0208)\n刘傲\n4,6,8,10,12,14周[01-02节]\n操场01（老校区）"
        // 金工实习：两格凑成 52 小节，另有一格在第 1-5 周
        rows[3][1] = "金工实习\n实习组\n7-13([周])[01-02节]"
        rows[4][2] = "金工实习\n实习组\n7-13([周])[01-02节]\n\n电磁场\n吴老师\n1-16([周])[03-04节]\n二东503"
        rows[3][4] = "马克思主义基本原理\n孙老师\n1-20([周])[01-02节]\n三教101"
        // 额外三门本学期早结课课程，用于验证已修回退
        rows[4][1] = "电路原理\n陈老师\n1-20([周])[03-04节]\n二教201"
        rows[5][2] = "数字电子技术基础\n郑老师\n1-9([周])[01-02节]\n二教202\n\n大学物理C\n冯老师\n1-10([周])[05-06节]\n物理楼101"

        // B9 底部备注：金工实习已在网格中（去重），另两门集中实践不在网格里
        rows[8][1] = "：金工实习 实习组 7-13周；电路综合实验(A) 李曙光 5-9周；电子技术综合实验 刘智慧,孟凡丽 第9周"
        val merges = listOf(
            CellSpan(0, 0, 0, 7),
            CellSpan(1, 1, 0, 7),
            CellSpan(8, 8, 1, 7)
        )
        return TableGrid(rows, merges)
    }
}

class ParserAndCreditTest {
    private val plan = Fixtures.samplePlan()

    @Test
    fun currentLikeGridParsesAllSpecialStructures() {
        val res = ScheduleParser.parse(Fixtures.currentLikeGrid(), "test.xls")
        assertEquals("2026-2027-1", res.termCode)
        assertEquals("电气2501", res.className)

        // 网格课程：形势、C语言、数值分析、就业指导、信号、党史、体育、金工、电磁场、马原、电路原理、数电、大物 = 13 门
        // 底部备注独有：电路综合实验(A)、电子技术综合实验 = 2 门，总计 15 门
        assertEquals(15, res.courses.size)

        val cProg = res.courses.first { it.name == "C语言程序设计" }
        assertEquals(2, cProg.slots.size)
        assertEquals(setOf(6, 7), cProg.slots.map { it.dayOfWeek }.toSet())
        assertEquals(24, cProg.inferredHours)

        val pe = res.courses.first { it.name == "体育" }
        assertEquals(listOf("足球0208"), pe.groupLabels)
        assertEquals("操场01（老校区）", pe.slots.first().room)
        assertEquals("刘傲", pe.slots.first().teacher)
        assertEquals(setOf(4, 6, 8, 10, 12, 14), pe.slots.first().weeks)

        // 同一格内不同周次的课互不重叠
        val satW5 = res.courses.flatMap { it.slots }.filter { it.dayOfWeek == 6 && 5 in it.weeks }
        assertEquals(1, satW5.size)
        assertEquals(5, satW5.first().startSection)

        // 备注去重：金工实习不重复建课，unscheduledWeeks 保持空
        val jg = res.courses.single { it.name == "金工实习" }
        assertEquals(CourseOrigin.GRID, jg.origin)
        assertTrue(jg.unscheduledWeeks.isEmpty())
        assertTrue(res.infoMessages.any { it.contains("自动去重") })

        val circuitLab = res.courses.single { it.name == "电路综合实验(A)" }
        assertEquals(CourseOrigin.FOOTER_NOTE, circuitLab.origin)
        assertEquals(emptyList<ParsedSlot>(), circuitLab.slots)
        assertEquals(setOf(5, 6, 7, 8, 9), circuitLab.unscheduledWeeks)
        assertEquals("李曙光", circuitLab.defaultTeacher)

        val elecLab = res.courses.single { it.name == "电子技术综合实验" }
        assertEquals(setOf(9), elecLab.unscheduledWeeks)
    }

    @Test
    fun roomAliasNormalizesDongdianBuildingInGridAndCsv() {
        val grid = Fixtures.currentLikeGrid()
        // 修改副本网格中的两格教室文本
        val mutableRows = grid.rows.map { it.toMutableList() }
        mutableRows[3][7] = "体育\n刘傲\n4周[01-02节]\n动电大楼"
        mutableRows[3][4] = "马克思主义基本原理\n孙老师\n1-20([周])[01-02节]\n动电大楼A317"
        val res = ScheduleParser.parse(TableGrid(mutableRows, grid.merges))
        assertEquals("电动大楼", res.courses.first { it.name == "体育" }.slots.first().room)
        assertEquals("电动大楼A317", res.courses.first { it.name == "马克思主义基本原理" }.slots.first().room)

        // 明细 CSV 模式同样生效，普通教室保持不变
        val flatRows = listOf(
            listOf("课程名称", "星期", "周次", "开始节次", "结束节次", "教室"),
            listOf("电路实验", "星期二", "3-10", "3", "4", "动电大楼B302"),
            listOf("电路实验", "星期四", "3-10", "3", "4", "二东602")
        )
        val flatRes = ScheduleParser.parse(TableGrid(flatRows.map { it.toMutableList() }, emptyList()))
        val rooms = flatRes.courses.single { it.name == "电路实验" }.slots.map { it.room }
        assertEquals(listOf("电动大楼B302", "二东602"), rooms)
        assertNull(ScheduleParser.normalizeRoom("  "))
    }

    @Test
    fun creditMatchingIgnoresCompletedStatusAndMatchesEndToEnd() {
        val res = ScheduleParser.parse(Fixtures.currentLikeGrid())
        val options = CreditMatcher.Options(relativeTerm = 3)
        val results = res.courses.associate { it.originKey to CreditMatcher.match(it, plan, options) }

        assertEquals(0.5, results[TextNorm.name("体育")]!!.credit)
        assertEquals(CreditMatchStatus.AUTO_SCORED, results[TextNorm.name("体育")]!!.status)
        assertEquals(1.5, results[TextNorm.name("C语言程序设计")]!!.credit)
        assertEquals(0.5, results[TextNorm.name("大学生职业发展与就业指导")]!!.credit)

        // 电路原理第 3 学期 2.5 学分（40 学时）学期+学时双吻合，打分唯一领先
        assertEquals(2.5, results[TextNorm.name("电路原理")]!!.credit)
        assertEquals(CreditMatchStatus.AUTO_SCORED, results[TextNorm.name("电路原理")]!!.status)
        assertEquals(2.5, results[TextNorm.name("数字电子技术基础")]!!.credit)
        assertEquals(2.5, results[TextNorm.name("大学物理C")]!!.credit)

        assertEquals(2.0, results[TextNorm.name("金工实习")]!!.credit) // 实践环节 N=2 不参与学时扣分
        assertEquals(0.5, results[TextNorm.name("电路综合实验(A)")]!!.credit)
        assertEquals(0.5, results[TextNorm.name("电子技术综合实验")]!!.credit)

        // 培养方案未收录：留 null 而非 0
        assertNull(results[TextNorm.name("党史")]!!.credit)
        assertEquals(CreditMatchStatus.NOT_IN_PLAN, results[TextNorm.name("党史")]!!.status)

        // 大学英语第 3 学期 2.5 学期吻合胜出；描述中不再出现“已修/未修”
        val eng = ParsedCourse("大学英语", TextNorm.name("大学英语"))
        val engM = CreditMatcher.match(eng, plan, options)
        assertEquals(2.5, engM.credit)
        assertEquals("083110003", engM.representative?.courseCode)
        assertFalse(engM.reason.contains("未修") || engM.reason.contains("已修"))

        // 即使同名记录全部标了“已修”，也完全参与匹配，不再排除或回退
        val allCompletedCourse = ParsedCourse("思想道德与法治", TextNorm.name("思想道德与法治"))
        val peMatch = CreditMatcher.match(allCompletedCourse, plan, options)
        assertEquals(3.0, peMatch.credit)
        assertEquals(CreditMatchStatus.AUTO_UNIQUE, peMatch.status)
        assertFalse(peMatch.needsUserConfirm)

        // 学期/学时更吻合的“已修”记录应当胜过“未修”记录（不再未修优先）
        val synthetic = listOf(
            PlanCourseDraft(name = "测试理论", credit = 2.0, openTerms = setOf(1), completionStatus = "", totalHours = 32.0, sourceRow = 1),
            PlanCourseDraft(name = "测试理论", credit = 4.0, openTerms = setOf(3), completionStatus = "已修", totalHours = 64.0, sourceRow = 2)
        )
        val picked = CreditMatcher.match(
            ParsedCourse("测试理论", TextNorm.name("测试理论"), listOf(ParsedSlot(1, 1, 2, (1..32).toSet().map { (it % 16) + 1 }.toSet()))),
            synthetic,
            CreditMatcher.Options(relativeTerm = 3)
        )
        assertEquals(CreditMatchStatus.AUTO_SCORED, picked.status)
        assertEquals(4.0, picked.credit)
        assertEquals(2, picked.candidates.size)

        val zero = CreditMatcher.match(ParsedCourse("毕业教育", TextNorm.name("毕业教育")), plan, options)
        assertEquals(0.0, zero.credit)
    }

    @Test
    fun csvExportImportRoundTripPreservesEverything() {
        val parsed = ScheduleParser.parse(Fixtures.currentLikeGrid())
        val exportCourses = parsed.courses.mapIndexed { idx, c ->
            ExportCourseRow((idx + 1).toLong(), c.name, if (c.name == "体育") "113110112" else null, if (c.name == "党史") null else 2.5, c.defaultTeacher)
        }
        val exportSlots = parsed.courses.flatMapIndexed { idx, c ->
            c.slots.map { s ->
                ExportSlotRow((idx + 1).toLong(), s.dayOfWeek, s.startSection, s.endSection, WeekCodec.encode(s.weeks), s.room, s.teacher, s.groupLabel)
            }
        }
        val unsched = parsed.courses.associate { (parsed.courses.indexOf(it) + 1).toLong() to it.unscheduledWeeks }
        val csvText = CourseCsvExporter.buildCsv("2026-2027-1", exportCourses, exportSlots, unsched)
        val grid = TableFileReader.read(csvText.toByteArray(Charsets.UTF_8), "roundtrip.csv")
        val reParsed = ScheduleParser.parse(grid)

        assertEquals("2026-2027-1", reParsed.termCode)
        assertEquals(parsed.courses.map { it.originKey }.toSet(), reParsed.courses.map { it.originKey }.toSet())
        assertEquals(parsed.courses.sumOf { it.slots.size }, reParsed.courses.sumOf { it.slots.size })
        assertEquals(parsed.courses.sumOf { it.inferredHours }, reParsed.courses.sumOf { it.inferredHours })
        val pe = reParsed.courses.first { it.name == "体育" }
        assertEquals("113110112", pe.courseCode)
        assertEquals(listOf("足球0208"), pe.groupLabels)
        val circuitLab = reParsed.courses.single { it.name == "电路综合实验(A)" }
        assertEquals(setOf(5, 6, 7, 8, 9), circuitLab.unscheduledWeeks)
        assertNull(reParsed.courses.first { it.name == "党史" }.csvCredit)

        // 空时段的手动课程往返不编造周次
        val manualCsv = CourseCsvExporter.buildCsv(
            "2026-2027-1",
            listOf(ExportCourseRow(99, "自习小组", null, null, null)),
            emptyList(),
            mapOf(99L to emptySet())
        )
        val reManual = ScheduleParser.parse(TableFileReader.read(manualCsv.toByteArray(), "m.csv"))
        assertEquals(1, reManual.courses.size)
        assertTrue(reManual.courses[0].slots.isEmpty())
        assertTrue(reManual.courses[0].unscheduledWeeks.isEmpty())
    }

    @Test
    fun planParserSkipsMergedBannersAndSubtotals() {
        val header = listOf("课程体系", "选课组", "课程编号", "课程名称", "完成情况", "课程性质", "课程属性", "学分", "讲课学时", "实践学时", "上机学时", "实验学时", "其他学时", "总学时", "开设学期")
        val rows = mutableListOf(
            mutableListOf("2025级培养方案及完成情况") + MutableList(14) { "" },
            header.toMutableList(),
            mutableListOf("普通教育课程（应修 76 / 已修 49）") + MutableList(14) { "" },
            listOf("", "组1", "083110003", "大学英语", "已修(90)", "必修", "理论", "2.5", "32", "0", "4", "0", "0", "36", "3").toMutableList(),
            listOf("", "组2", "099100000", "毕业教育", "", "必修", "实践", "0", "0", "0", "0", "0", "0", "0", "8").toMutableList(),
            mutableListOf("小计") + MutableList(14) { "" }
        )
        // 第二行里 C 列合并进横幅，rawAt 必须读到空而不是横幅文字
        val grid = TableGrid(rows, listOf(CellSpan(0, 0, 0, 14), CellSpan(2, 2, 0, 6), CellSpan(5, 5, 0, 6)))
        val parsed = PlanParser.parse(grid)
        assertEquals(2025, parsed.cohortYear)
        assertEquals(2, parsed.courses.size)
        assertEquals(1, parsed.skippedSummaryRows)
        assertEquals("083110003", parsed.courses[0].courseCode)
        assertEquals(0.0, parsed.courses[1].credit)
        assertTrue(parsed.courses[0].isCompleted)
    }
}
