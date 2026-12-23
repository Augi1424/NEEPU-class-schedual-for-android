package com.augi.schedule

import com.augi.schedule.domain.*
import jxl.Workbook
import jxl.write.Label
import jxl.write.Number
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.Charset

class XlsBinaryRoundTripTest {

    private fun writeXls(build: (jxl.write.WritableWorkbook) -> Unit): ByteArray {
        val bos = ByteArrayOutputStream()
        val wb = Workbook.createWorkbook(bos)
        build(wb)
        wb.write()
        wb.close()
        return bos.toByteArray()
    }

    private fun buildRealisticScheduleXls(): ByteArray = writeXls { wb ->
        // 第 0 个工作表故意放隐藏干扰页，验证 isHidden 过滤
        val hidden = wb.createSheet("隐藏草稿", 0)
        for (r in 0..20) hidden.addCell(Label(0, r, "星期一 课程名称 学分 学年学期 垃圾干扰内容"))
        hidden.isHidden = true

        // 第 1 个工作表放一个可见但无关的说明页，验证按内容打分选表
        val intro = wb.createSheet("说明", 1)
        intro.addCell(Label(0, 0, "课表使用说明"))
        intro.addCell(Label(0, 1, "请勿修改格式"))

        // 第 2 个工作表才是真正课表
        val s = wb.createSheet("Sheet1", 2)
        s.mergeCells(0, 0, 7, 0)
        s.addCell(Label(0, 0, "学生个人课表"))
        s.mergeCells(0, 1, 7, 1)
        s.addCell(Label(0, 1, "学年学期：2026-2027-1    班级：电气2501    姓名：测试同学"))
        val days = listOf("星期一", "星期二", "星期三", "星期四", "星期五", "星期六", "星期日")
        for (i in 0 until 7) s.addCell(Label(i + 1, 2, days[i]))
        val big = listOf("第一大节", "第二大节", "第三大节", "第四大节", "第五大节")
        for (i in 0 until 5) s.addCell(Label(0, 3 + i, big[i]))

        // 数字单元格（如节次编号纯数字）与中文混排
        s.addCell(Number(0, 8, 1.0))
        s.addCell(Label(1, 3, "体育\n(足球0208)\n刘傲\n4,6,8,10,12,14周[01-02节]\n操场01（老校区）"))
        s.addCell(Label(2, 4, "电磁场\n吴老师\n1-16([周])[03-04节]\n二东503"))
        s.addCell(Label(6, 5, "形势与政策教育\n王老师\n5-8([周])[05-06节]\n东阶6合\n\nC语言程序设计\n李老师\n10-15([周])[05-06节]\n机房8"))
        s.addCell(Label(7, 5, "C语言程序设计\n李老师\n10-15([周])[05-06节]\n机房8"))
        s.addCell(Label(7, 3, "党史\n钱老师\n11-15([周])[07-08节]\n二教302"))

        // 底部合并备注 B11:H11（0-based row=10, col=1..7）
        s.mergeCells(1, 10, 7, 10)
        s.addCell(Label(1, 10, "：电路综合实验(A) 李曙光 5-9周；电子技术综合实验 刘智慧 第9周"))
    }

    private fun buildRealisticPlanXls(): ByteArray = writeXls { wb ->
        val s = wb.createSheet("培养方案及完成情况", 0)
        val header = listOf("课程体系", "选课组", "课程编号", "课程名称", "完成情况", "课程性质", "课程属性", "学分", "讲课学时", "实践学时", "上机学时", "实验学时", "其他学时", "总学时", "开设学期")
        s.mergeCells(0, 0, 14, 0)
        s.addCell(Label(0, 0, "2025级培养方案及完成情况"))
        for (i in header.indices) s.addCell(Label(i, 1, header[i]))

        s.mergeCells(0, 2, 6, 2)
        s.addCell(Label(0, 2, "普通教育课程（应修 76 / 已修 49）"))

        val data = listOf(
            // code, name, done, nature, credit, totalHours, term（credit 用数字单元格写入，code 前导 0 用文本写入）
            listOf("113110112", "体育", "", "必修课", "0.5", "20", "2"),
            listOf("113110113", "体育", "", "必修课", "0.5", "20", "3"),
            listOf("113110114", "体育", "", "必修课", "0.5", "20", "4"),
            listOf("083110001", "大学英语", "已修(90)", "必修课", "2.0", "36", "1"),
            listOf("083110003", "大学英语", "", "必修课", "2.5", "36", "3"),
            listOf("102100020", "电磁场", "", "必修课", "3.0", "48", "3"),
            listOf("105100020", "C语言程序设计", "", "必修课", "1.5", "24", "3"),
            listOf("103115010", "马克思主义基本原理", "", "必修课", "3.0", "40", "3"),
            listOf("201100020", "电路综合实验(A)", "", "集中性实践环节", "0.5", "1", "3"),
            listOf("202100021", "电子技术综合实验", "", "集中性实践环节", "0.5", "1", "9"),
            listOf("999100001", "毕业教育", "", "必修课", "0", "0", "8")
        )
        var r = 3
        for (d in data) {
            val cat = if (d[3].contains("实践")) "实践环节" else "普通教育课程"
            s.addCell(Label(0, r, cat))
            s.addCell(Label(1, r, "组1"))
            s.addCell(Label(2, r, d[0])) // 保留前导 0
            s.addCell(Label(3, r, d[1]))
            s.addCell(Label(4, r, d[2]))
            s.addCell(Label(5, r, d[3]))
            s.addCell(Label(6, r, "必修"))
            s.addCell(Number(7, r, d[4].toDouble())) // 学分写成 NumberCell
            s.addCell(Number(13, r, d[5].toDouble())) // 总学时 N 列写成 NumberCell
            s.addCell(Label(14, r, d[6]))
            r++
        }
        s.mergeCells(0, r, 6, r)
        s.addCell(Label(0, r++, "小计"))
        s.mergeCells(0, r, 6, r)
        s.addCell(Label(0, r, "合计"))
        s.addCell(Number(7, r, 210.0))
    }

    @Test
    fun binaryXlsFullPipelineWorksWithMergesNumbersHiddenAndBestSheetSelection() {
        val xlsBytes = buildRealisticScheduleXls()
        assertEquals(0xD0.toByte(), xlsBytes[0])
        assertEquals(0xCF.toByte(), xlsBytes[1])

        val grid = TableFileReader.read(xlsBytes, "student.xls")
        assertTrue("隐藏草稿页不应被选中", grid.rows.flatten().none { it.contains("垃圾干扰内容") })
        assertTrue("说明页不应被选中", grid.rows.flatten().none { it.contains("课表使用说明") })
        assertTrue(grid.merges.contains(CellSpan(startRow = 0, endRow = 0, startCol = 0, endCol = 7)))
        assertTrue(grid.merges.contains(CellSpan(startRow = 10, endRow = 10, startCol = 1, endCol = 7)))
        assertEquals("学生个人课表", grid.rawAt(0, 0))
        assertEquals("", grid.rawAt(10, 0)) // 合并备注非左上角（A11）应为空

        val parsed = ScheduleParser.parse(grid, "student.xls")
        assertEquals("2026-2027-1", parsed.termCode)
        assertEquals("电气2501", parsed.className)
        // 体育、电磁场、形势、C语言、党史 + 备注 2 门 = 7 门
        assertEquals(7, parsed.courses.size)
        assertTrue(parsed.courses.any { it.name == "党史" })

        val planGrid = TableFileReader.read(buildRealisticPlanXls(), "plan.xls")
        val plan = PlanParser.parse(planGrid)
        assertEquals(2025, plan.cohortYear)
        assertEquals(11, plan.courses.size)
        assertEquals("083110003", plan.courses.first { it.name == "大学英语" && !it.isCompleted }.courseCode)
        assertTrue(plan.courses.any { it.credit == 0.0 && it.name == "毕业教育" })
        assertEquals(0, plan.courses.count { it.name == "合计" || it.name == "小计" })
        assertTrue(plan.courses.none { it.name == "普通教育课程（应修 76 / 已修 49）" })

        val relTerm = ScheduleLogic.relativeTermOf(parsed.termCode, plan.cohortYear)
        assertEquals(3, relTerm)
        val results = parsed.courses.associate { it.originKey to CreditMatcher.match(it, plan.courses, CreditMatcher.Options(relTerm, false)) }
        assertEquals(0.5, results[TextNorm.name("体育")]!!.credit)
        assertEquals(3.0, results[TextNorm.name("电磁场")]!!.credit)
        assertEquals(1.5, results[TextNorm.name("C语言程序设计")]!!.credit)
        assertNull(results[TextNorm.name("党史")]!!.credit)

        // 导出 CSV → 重新按文件字节读取（无 BOM 与带 BOM 各一次）→ 再解析
        val expCourses = parsed.courses.mapIndexed { i, c ->
            ExportCourseRow((i + 1).toLong(), c.name, null, results[c.originKey]!!.credit, c.defaultTeacher)
        }
        val expSlots = parsed.courses.flatMapIndexed { i, c ->
            c.slots.map { ExportSlotRow((i + 1).toLong(), it.dayOfWeek, it.startSection, it.endSection, WeekCodec.encode(it.weeks), it.room, it.teacher, it.groupLabel) }
        }
        val csvText = CourseCsvExporter.buildCsv(parsed.termCode ?: "", expCourses, expSlots, parsed.courses.indices.associate { (it + 1).toLong() to parsed.courses[it].unscheduledWeeks })
        val noBom = csvText.removePrefix("\uFEFF").toByteArray(Charsets.UTF_8)
        val reParsed = ScheduleParser.parse(TableFileReader.read(noBom, "export.csv"))
        assertEquals(parsed.courses.map { it.originKey }.toSet(), reParsed.courses.map { it.originKey }.toSet())
        assertEquals(parsed.courses.sumOf { it.slots.size }, reParsed.courses.sumOf { it.slots.size })
        val cProg = reParsed.courses.first { it.name == "C语言程序设计" }
        assertEquals(1.5, cProg.csvCredit)
        assertEquals(setOf(6, 7), cProg.slots.map { it.dayOfWeek }.toSet())
    }

    @Test
    fun rejectsFakeXlsHtmlXlsxAndCorruptOle2WithFriendlyMessages() {
        // 1. HTML 改后缀 .xls
        val htmlBytes = "<html><head><meta charset='gb2312'></head><body><table><tr><td>课程</td></tr></table></body></html>".toByteArray(Charsets.UTF_8)
        val e1 = assertThrows(TableFormatException::class.java) { TableFileReader.read(htmlBytes, "fake.xls") }
        assertTrue(e1.message!!.contains("HTML"))

        // 2. xlsx 改后缀 .xls
        val zipBytes = byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 3, 4, 0, 0)
        val e2 = assertThrows(TableFormatException::class.java) { TableFileReader.read(zipBytes, "fake.xls") }
        assertTrue(e2.message!!.contains(".xlsx"))

        // 3. 损坏的 OLE2 文件（有魔数但内容残缺）
        val corrupt = byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11.toByte(), 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A.toByte(), 0xE1.toByte()) + ByteArray(512)
        val e3 = assertThrows(TableFormatException::class.java) { TableFileReader.read(corrupt, "broken.xls") }
        assertTrue(e3.message!!.contains("标准 .xls"))

        // 4. GB18030 编码 CSV 回退解码（Windows 中文版 Excel 直接另存 CSV 常见 ANSI/GBK）
        val gbkText = "课程名称,星期,开始节次,结束节次,周次\n电磁场,周一,3,4,1-16\n"
        val gbkBytes = gbkText.toByteArray(Charset.forName("GB18030"))
        val gbkGrid = TableFileReader.read(gbkBytes, "gbk.csv")
        val gbkParsed = ScheduleParser.parse(gbkGrid)
        assertEquals(1, gbkParsed.courses.size)
        assertEquals("电磁场", gbkParsed.courses[0].name)
        assertEquals(1, gbkParsed.courses[0].slots.first().dayOfWeek)
        assertEquals((1..16).toSet(), gbkParsed.courses[0].slots.first().weeks)
    }
}
