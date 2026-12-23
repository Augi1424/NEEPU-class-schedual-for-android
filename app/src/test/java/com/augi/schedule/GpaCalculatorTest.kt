package com.augi.schedule

import com.augi.schedule.domain.GpaCalculator
import org.junit.Assert.*
import org.junit.Test

class GpaCalculatorTest {

    @Test
    fun weightedGpaMatchesExpectedAndIgnoresUnfilledByDefault() {
        val rows = listOf(
            GpaCalculator.RowInput(1L, "电路原理", "3.0", "4.3"),
            GpaCalculator.RowInput(2L, "大学物理C", "2.5", "4.0"),
            GpaCalculator.RowInput(3L, "体育", "0.5", ""),          // 未填绩点
            GpaCalculator.RowInput(4L, "党史", "", "3.5")            // 未填学分
        )
        val s = GpaCalculator.compute(rows, countUnfilledAsZero = false)
        assertEquals(2, s.includedCount)
        assertEquals(1, s.pendingCount) // 只有体育未填绩点；党史已填绩点但缺学分
        assertEquals(5.5, s.totalCredits, 1e-9)
        assertEquals(22.9, s.weightedPoints, 1e-9)
        // 22.9 / 5.5 = 4.1636... -> 4.16
        assertEquals("4.16", GpaCalculator.formatGpa(s.gpa))

        // 开启未填按 0 计：体育 0.5 学分进入分母，党史因学分空白不进入分母
        val sZero = GpaCalculator.compute(rows, countUnfilledAsZero = true)
        assertEquals(3, sZero.includedCount)
        assertEquals(6.0, sZero.totalCredits, 1e-9)
        assertEquals("3.82", GpaCalculator.formatGpa(sZero.gpa))
    }

    @Test
    fun zeroCreditAndEmptyInputsNeverDivideByZeroOrProduceFakeZeroGpa() {
        val empty = GpaCalculator.compute(emptyList())
        assertNull(empty.gpa)
        assertEquals("—", GpaCalculator.formatGpa(empty.gpa))

        // 只填了绩点但学分空着：不该给出一个 0.00 的伪 GPA
        val onlyGp = GpaCalculator.compute(listOf(GpaCalculator.RowInput(1L, "A", "", "4.0")))
        assertNull(onlyGp.gpa)
        assertEquals(0, onlyGp.includedCount)

        // 0 学分课程正确参与判定且不放大分母：0学分×5.0 + 2学分×4.0 -> 总学分 2、加权分 8、GPA 4.00
        val zeroCredit = GpaCalculator.compute(
            listOf(
                GpaCalculator.RowInput(1L, "毕业教育", "0", "5.0"),
                GpaCalculator.RowInput(2L, "电路", "2", "4.0")
            )
        )
        assertEquals(2.0, zeroCredit.totalCredits, 1e-9)
        assertEquals(8.0, zeroCredit.weightedPoints, 1e-9)
        assertEquals("4.00", GpaCalculator.formatGpa(zeroCredit.gpa))
    }

    @Test
    fun outOfRangeInputsAreFlaggedAndExcluded() {
        val rows = listOf(
            GpaCalculator.RowInput(1L, "超范围绩点", "3", "5.5"),
            GpaCalculator.RowInput(2L, "负数绩点", "3", "-1"),
            GpaCalculator.RowInput(3L, "超范围学分", "60", "4.0"),
            GpaCalculator.RowInput(4L, "字母输入", "abc", "xyz")
        )
        val s = GpaCalculator.compute(rows)
        assertEquals(0, s.includedCount)
        assertNull(s.gpa)
        assertTrue(s == GpaCalculator.compute(rows))

        // 正常打字过程中的 "3." 可被解析为 3.0，不报错也不打断光标
        assertEquals(3.0, GpaCalculator.parseGradePoint("3.")!!, 1e-9)
        assertEquals(2.5, GpaCalculator.parseCredit(" 2.5 ")!!, 1e-9)
    }
}
