package com.augi.schedule

import com.augi.schedule.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class SyncAndLogicTest {
    @Test
    fun slotSyncProtectsManualEditsAndManualSlots() {
        val existing = listOf(
            ExistingSlotState(1, 2, 3, 4, "4,5,6", "IMPORT", false, "2|3|4|4,5,6"),
            ExistingSlotState(2, 3, 1, 2, "1-8", "IMPORT", true, "3|1|2|1-8"),
            ExistingSlotState(3, 5, 9, 10, "2-12", "MANUAL", true, ""),
            ExistingSlotState(4, 6, 5, 6, "3-10", "IMPORT", false, "6|5|6|3-10")
        )
        // slot 2 在文件中周次扩展为 1-10，应匹配到 originSignature 但保留手动修改；
        // slot 1 教室改由仓库更新；slot 4 在新文件中消失应删除；slot 3 手动保留
        val incoming = listOf(
            ParsedSlot(2, 3, 4, setOf(4, 5, 6), "新教室", "王老师", null),
            ParsedSlot(3, 1, 2, setOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10), "二教", "李老师", null)
        )
        val plan = SlotSyncPlanner.sync(existing, incoming)
        assertEquals(listOf(4L), plan.toDeleteIds)
        assertEquals(listOf(1L), plan.toUpdate.map { it.first })
        assertTrue(plan.toInsert.isEmpty())
        assertEquals(2, plan.keptManualCount)
    }

    @Test
    fun courseDeletionGuardKeepsManualCustomizations() {
        assertTrue(CourseSyncPlanner.shouldDeleteMissingImportedCourse(false, false, emptyList()))
        assertFalse(CourseSyncPlanner.shouldDeleteMissingImportedCourse(true, false, emptyList()))
        assertFalse(CourseSyncPlanner.shouldDeleteMissingImportedCourse(false, true, emptyList()))
        val manualSlot = ExistingSlotState(9, 1, 1, 2, "1-4", "MANUAL", true, "")
        assertFalse(CourseSyncPlanner.shouldDeleteMissingImportedCourse(false, false, listOf(manualSlot)))
    }

    @Test
    fun weekNumberAndLanesAreExact() {
        val monday = LocalDate.of(2026, 8, 24) // 周一
        assertEquals(1, ScheduleLogic.weekNumberOfDate(monday, monday))
        assertEquals(0, ScheduleLogic.weekNumberOfDate(monday, monday.minusDays(1)))
        assertEquals(0, ScheduleLogic.weekNumberOfDate(monday, monday.minusDays(7)))
        assertEquals(-1, ScheduleLogic.weekNumberOfDate(monday, monday.minusDays(8)))
        assertEquals(3, ScheduleLogic.relativeTermOf("2026-2027-1", 2025))
        assertEquals(4, ScheduleLogic.relativeTermOf("2026-2027-2", 2025))
        assertEquals(1, ScheduleLogic.relativeTermOf("2025-2026-1", 2025))

        data class Box(val s: Int, val e: Int)
        val placed = assignLanes(listOf(Box(0, 60), Box(60, 120), Box(30, 90)), { it.s }, { it.e })
        assertEquals(2, placed.maxOf { it.laneCount })
        assertEquals(0, placed.first { it.value.s == 0 }.lane)
        assertEquals(0, placed.first { it.value.s == 60 }.lane) // 首尾相接不重叠，回到泳道 0
        assertEquals(1, placed.first { it.value.s == 30 }.lane)

        val w1 = ConflictWindow("A", 100, 600, 100, 700)
        val w2 = ConflictWindow("B", 100, 700, 100, 760)
        val w3 = ConflictWindow("C", 100, 650, 100, 710)
        assertTrue(conflictsWith(w1, listOf(w2)).isEmpty())
        assertEquals(listOf("C"), conflictsWith(w1, listOf(w2, w3)).map { it.label })
    }
}
