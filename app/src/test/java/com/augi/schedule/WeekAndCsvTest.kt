package com.augi.schedule

import com.augi.schedule.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.nio.charset.Charset

class WeekAndCsvTest {
    @Test
    fun weekParsingCoversRangesDiscreteAndParity() {
        assertEquals(setOf(1, 2, 3, 4), WeekCodec.parse("1-4"))
        assertEquals(setOf(1, 3, 5, 7, 9, 11, 13), WeekCodec.parse("1,3,5,7,9,11,13"))
        assertEquals(setOf(1, 3, 5), WeekCodec.parse("1-5单周"))
        assertEquals(setOf(2, 4, 6), WeekCodec.parse("2-6(双)"))
        assertEquals(setOf(4, 5, 6), WeekCodec.parse("4-6([周])"))
        assertEquals(setOf(9), WeekCodec.parse("第9周"))

        val set = setOf(1, 3, 5, 7, 9, 11, 13)
        val formatted = WeekCodec.formatRanges(set)
        assertEquals(set, WeekCodec.parse(formatted))

        val mixed = setOf(1, 2, 3, 7, 9)
        assertEquals(mixed, WeekCodec.decode(WeekCodec.encode(mixed)))
    }

    @Test
    fun csvHandlesQuotesNewlinesBomAndGb18030() {
        val raw = "课程名称,周次,备注\r\n\"大学英语\",\"4-14\",\"第一行\n第二行，含\"\"引号\"\"\"\r\n"
        val rows = CsvCodec.parse(raw)
        assertEquals(2, rows.size)
        assertEquals("第一行\n第二行，含\"引号\"", rows[1][2])

        val gb = "课程名称,星期,节次\n电磁场,星期一,1-2".toByteArray(Charset.forName("GB18030"))
        val decoded = CsvCodec.decodeBytes(gb)
        assertTrue(decoded.contains("电磁场"))
        assertEquals(3, CsvCodec.parse(decoded)[0].size)

        val bomCsv = "\uFEFF课程名称\t星期\n金工实习\t星期五"
        assertEquals('\t', CsvCodec.detectDelimiter(bomCsv))
        assertEquals(listOf("金工实习", "星期五"), CsvCodec.parse(bomCsv)[1])
    }

    @Test
    fun tableFileReaderRejectsFakeXlsCleanly() {
        val html = "<html><body><table><tr><td>星期一</td></tr></table></body></html>".toByteArray()
        try {
            TableFileReader.read(html, "fake.xls")
            fail("应当识别出 HTML 伪装 xls")
        } catch (e: TableFormatException) {
            assertTrue(e.message!!.contains("HTML"))
        }

        val pk = byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 3, 4, 1, 2)
        try {
            TableFileReader.read(pk, "renamed.xls")
            fail("应当识别出 zip/xlsx")
        } catch (e: TableFormatException) {
            assertTrue(e.message!!.contains(".xlsx"))
        }
    }

    @Test
    fun gridMergedNonAnchorIsHandled() {
        val grid = TableGrid(
            listOf(
                listOf("2025级培养方案", "", "", "", ""),
                listOf("普通教育课程（应修76）", "", "", "", ""),
                listOf("", "113110111", "体育", "1.0", "22")
            ),
            listOf(CellSpan(0, 0, 0, 4), CellSpan(1, 1, 0, 3))
        )
        assertTrue(grid.isMergedNonAnchor(1, 2))
        assertFalse(grid.isMergedNonAnchor(1, 0))
        assertEquals("", grid.rawAt(1, 2))
        assertEquals("普通教育课程（应修76）", grid.valueAt(1, 2))
    }
}
