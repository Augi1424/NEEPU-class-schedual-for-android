package com.augi.schedule

import com.augi.schedule.domain.PomodoroLogic
import com.augi.schedule.domain.ReminderLogic
import com.augi.schedule.domain.ScheduleLogic
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** 纯 JVM 测试：番茄钟规则、提前时间标签与触发时间计算、上下课提醒时段过滤、大节合并映射与时间解析。 */
class ReminderAndPomodoroLogicTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    @Test
    fun pomodoroDefaultCustomRangeParsingAndFormatting() {
        assertEquals(25, PomodoroLogic.DEFAULT_MINUTES)
        assertTrue(PomodoroLogic.isValidMinutes(1))
        assertTrue(PomodoroLogic.isValidMinutes(25))
        assertTrue(PomodoroLogic.isValidMinutes(240))
        assertFalse(PomodoroLogic.isValidMinutes(0))
        assertFalse(PomodoroLogic.isValidMinutes(241))

        // 0 回退默认 25，负值夹紧到最小 1，超上限夹紧到 240
        assertEquals(25, PomodoroLogic.normalizeMinutes(0))
        assertEquals(1, PomodoroLogic.normalizeMinutes(-5))
        assertEquals(240, PomodoroLogic.normalizeMinutes(999))
        assertEquals(40, PomodoroLogic.normalizeMinutes(40))

        assertEquals(45, PomodoroLogic.parseMinutesInput(" 45 "))
        assertNull(PomodoroLogic.parseMinutesInput("0"))
        assertNull(PomodoroLogic.parseMinutesInput("241"))
        assertNull(PomodoroLogic.parseMinutesInput("25.5"))
        assertNull(PomodoroLogic.parseMinutesInput("abc"))
        assertNull(PomodoroLogic.parseMinutesInput(""))

        val t0 = 1_700_000_000_000L
        val dur = 25 * 60_000L
        assertEquals(dur, PomodoroLogic.remainingMs(t0 + dur, t0))
        assertEquals(0L, PomodoroLogic.remainingMs(t0 + dur, t0 + dur + 100))
        assertEquals("25:00", PomodoroLogic.formatRemaining(25 * 60_000L))
        assertEquals("00:01", PomodoroLogic.formatRemaining(1L))
        assertEquals("00:02", PomodoroLogic.formatRemaining(1500L))
        assertEquals("00:01", PomodoroLogic.formatRemaining(1000L))
        assertEquals("00:00", PomodoroLogic.formatRemaining(0L))
        assertEquals("05:00", PomodoroLogic.formatRemaining(5 * 60_000L))
        assertEquals(0f, PomodoroLogic.progress(1000L, 1000L), 0.001f)
        assertEquals(0.5f, PomodoroLogic.progress(1000L, 500L), 0.001f)
        assertEquals(1f, PomodoroLogic.progress(1000L, 0L), 0.001f)
        assertEquals(0f, PomodoroLogic.progress(0L, 0L), 0.001f)
    }

    @Test
    fun pomodoroRestRoundsDefaultsRangesAndEstimatedDuration() {
        assertEquals(25, PomodoroLogic.DEFAULT_FOCUS_MINUTES)
        assertEquals(5, PomodoroLogic.DEFAULT_REST_MINUTES)
        assertEquals(4, PomodoroLogic.DEFAULT_ROUNDS)

        // 休息分钟：1～120，0 回退默认 5，越界夹紧
        assertTrue(PomodoroLogic.isValidRestMinutes(1))
        assertTrue(PomodoroLogic.isValidRestMinutes(120))
        assertFalse(PomodoroLogic.isValidRestMinutes(0))
        assertFalse(PomodoroLogic.isValidRestMinutes(121))
        assertEquals(5, PomodoroLogic.normalizeRestMinutes(0))
        assertEquals(1, PomodoroLogic.normalizeRestMinutes(-3))
        assertEquals(120, PomodoroLogic.normalizeRestMinutes(500))
        assertEquals(5, PomodoroLogic.parseRestMinutesInput(" 5 "))
        assertNull(PomodoroLogic.parseRestMinutesInput("0"))
        assertNull(PomodoroLogic.parseRestMinutesInput("121"))
        assertNull(PomodoroLogic.parseRestMinutesInput("abc"))

        // 轮数：1～20，0 回退默认 4，越界夹紧
        assertTrue(PomodoroLogic.isValidRounds(1))
        assertTrue(PomodoroLogic.isValidRounds(20))
        assertFalse(PomodoroLogic.isValidRounds(0))
        assertFalse(PomodoroLogic.isValidRounds(21))
        assertEquals(4, PomodoroLogic.normalizeRounds(0))
        assertEquals(1, PomodoroLogic.normalizeRounds(-1))
        assertEquals(20, PomodoroLogic.normalizeRounds(99))
        assertEquals(4, PomodoroLogic.parseRoundsInput("4"))
        assertNull(PomodoroLogic.parseRoundsInput("0"))
        assertNull(PomodoroLogic.parseRoundsInput("21"))

        // 预计总时长 = N 次专注 + (N-1) 次休息（最后一轮专注后不再休息）
        assertEquals(115, PomodoroLogic.estimatedTotalMinutes(25, 5, 4))
        assertEquals(25, PomodoroLogic.estimatedTotalMinutes(25, 5, 1))
        assertEquals(50, PomodoroLogic.estimatedTotalMinutes(20, 10, 2))
        assertEquals(0, PomodoroLogic.estimatedTotalMinutes(0, 5, 4))
        assertEquals(0, PomodoroLogic.estimatedTotalMinutes(25, 5, 0))
    }

    @Test
    fun pomodoroCycleNextSegmentAndTimelineCatchUpWithoutDrift() {
        val spec = PomodoroLogic.CycleSpec(focusMinutes = 10, restMinutes = 2, totalRounds = 3)
        val t0 = 1_700_000_000_000L

        // 单步：第1轮专注(0..10m) -> 休息1(10..12m) -> 第2轮专注(12..22m) -> 休息2(22..24m) -> 第3轮专注(24..34m) -> 完成
        val s1 = PomodoroLogic.nextSegment(PomodoroLogic.PHASE_FOCUS, 0, t0 + 10 * 60_000L, spec)
        assertFalse(s1.isFinished)
        assertEquals(PomodoroLogic.PHASE_REST, s1.phase)
        assertEquals(1, s1.completedFocusRounds)
        assertEquals(t0 + 12 * 60_000L, s1.endAtMs)

        val s2 = PomodoroLogic.nextSegment(s1.phase, s1.completedFocusRounds, s1.endAtMs, spec)
        assertEquals(PomodoroLogic.PHASE_FOCUS, s2.phase)
        assertEquals(1, s2.completedFocusRounds)
        assertEquals(t0 + 22 * 60_000L, s2.endAtMs)

        val s3 = PomodoroLogic.nextSegment(s2.phase, s2.completedFocusRounds, s2.endAtMs, spec)
        assertEquals(PomodoroLogic.PHASE_REST, s3.phase)
        assertEquals(2, s3.completedFocusRounds)

        val s4 = PomodoroLogic.nextSegment(s3.phase, s3.completedFocusRounds, s3.endAtMs, spec)
        assertEquals(PomodoroLogic.PHASE_FOCUS, s4.phase)
        assertEquals(2, s4.completedFocusRounds)
        assertEquals(t0 + 34 * 60_000L, s4.endAtMs)

        val s5 = PomodoroLogic.nextSegment(s4.phase, s4.completedFocusRounds, s4.endAtMs, spec)
        assertTrue(s5.isFinished)
        assertEquals(3, s5.completedFocusRounds)

        // 只有 1 轮时：专注结束直接整组完成，不进入休息
        val oneSpec = PomodoroLogic.CycleSpec(25, 5, 1)
        assertTrue(PomodoroLogic.nextSegment(PomodoroLogic.PHASE_FOCUS, 0, t0 + 25 * 60_000L, oneSpec).isFinished)

        // 未跨段：transitions=0，不改变原结束时刻
        val noAdvance = PomodoroLogic.advanceToNow(PomodoroLogic.PHASE_FOCUS, 0, t0 + 10 * 60_000L, t0 + 5 * 60_000L, spec)
        assertFalse(noAdvance.transitioned)
        assertEquals(t0 + 10 * 60_000L, noAdvance.endAtMs)

        // 跨多段追赶：now 在 15 分钟（处于第2轮专注 12..22 内），理论结束时间必须精确落在 22 分钟不漂移，共跨过 2 次切换
        val midCatchUp = PomodoroLogic.advanceToNow(PomodoroLogic.PHASE_FOCUS, 0, t0 + 10 * 60_000L, t0 + 15 * 60_000L, spec)
        assertTrue(midCatchUp.transitioned)
        assertFalse(midCatchUp.finished)
        assertEquals(PomodoroLogic.PHASE_FOCUS, midCatchUp.phase)
        assertEquals(1, midCatchUp.completedFocusRounds)
        assertEquals(t0 + 22 * 60_000L, midCatchUp.endAtMs)
        assertEquals(2, midCatchUp.transitions)
        assertEquals(t0 + 12 * 60_000L, midCatchUp.lastTransitionAtMs)

        // 跨越休息段：now 在 11 分钟（处于休息 10..12 内）
        val inRest = PomodoroLogic.advanceToNow(PomodoroLogic.PHASE_FOCUS, 0, t0 + 10 * 60_000L, t0 + 11 * 60_000L, spec)
        assertEquals(PomodoroLogic.PHASE_REST, inRest.phase)
        assertEquals(1, inRest.completedFocusRounds)
        assertEquals(t0 + 12 * 60_000L, inRest.endAtMs)
        assertEquals(1, inRest.transitions)

        // 一次性跨过整组：返回 finished 且完成轮数等于总轮数
        val doneAll = PomodoroLogic.advanceToNow(PomodoroLogic.PHASE_FOCUS, 0, t0 + 10 * 60_000L, t0 + 50 * 60_000L, spec)
        assertTrue(doneAll.finished)
        assertEquals(3, doneAll.completedFocusRounds)
        assertEquals(t0 + 34 * 60_000L, doneAll.endAtMs)
    }

    @Test
    fun reminderLabelsPresetsAndEventTodoTriggerTimes() {
        assertNull(ReminderLogic.normalizeEventAdvance(null))
        assertNull(ReminderLogic.normalizeEventAdvance(-10))
        assertEquals(0, ReminderLogic.normalizeEventAdvance(0))
        assertEquals(15, ReminderLogic.normalizeEventAdvance(15))
        assertEquals(ReminderLogic.MAX_EVENT_ADVANCE_MIN, ReminderLogic.normalizeEventAdvance(999999))

        assertEquals(ReminderLogic.MAX_SECTION_ADVANCE_MIN, ReminderLogic.normalizeSectionAdvance(9999))
        assertEquals(0, ReminderLogic.normalizeSectionAdvance(-3))
        assertEquals(20, ReminderLogic.normalizeSectionAdvance(20))

        assertEquals("不提醒", ReminderLogic.remindLabel(null))
        assertEquals("到点准时提醒", ReminderLogic.remindLabel(0))
        assertEquals("提前 15 分钟", ReminderLogic.remindLabel(15))
        assertEquals("提前 1 小时", ReminderLogic.remindLabel(60))
        assertEquals("提前 2 小时", ReminderLogic.remindLabel(120))
        assertEquals("提前 1 天", ReminderLogic.remindLabel(1440))

        // SimpleDropdown 编码往返：null 用 -1L，自定义（不在预设里的值）能正确编码解码
        assertEquals(-1L, ReminderLogic.advanceToOptionId(null))
        assertNull(ReminderLogic.optionIdToAdvance(-1L))
        assertEquals(0, ReminderLogic.optionIdToAdvance(ReminderLogic.advanceToOptionId(0)))
        assertEquals(45, ReminderLogic.optionIdToAdvance(ReminderLogic.advanceToOptionId(45)))

        // 跨午夜：2026-12-25 00:10 提前 30 分钟 = 2026-12-24 23:40
        val day25 = LocalDate.of(2026, 12, 25).toEpochDay()
        val day24 = LocalDate.of(2026, 12, 24).toEpochDay()
        val now = day24 * 86_400_000L // 仅取远早于目标的一个 now
        val trig = ReminderLogic.eventTriggerAtMillis(day25, 10, 30, now, zone)!!
        val expectedTarget = ReminderLogic.dateTimeMillis(day25, 10, zone)
        val expectedTrigger = ReminderLogic.dateTimeMillis(day24, 23 * 60 + 40, zone)
        assertEquals(expectedTarget, ReminderLogic.dateTimeMillis(day25, 10, zone))
        assertEquals(expectedTrigger, trig)

        // 不提醒 / 提前量为 null / 触发时间已过去（含等于当前时间）一律不返回
        assertNull(ReminderLogic.eventTriggerAtMillis(day25, 10, null, now, zone))
        assertNull(ReminderLogic.eventTriggerAtMillis(day25, 10, 30, expectedTrigger, zone))
        assertNull(ReminderLogic.eventTriggerAtMillis(day25, 10, 30, expectedTrigger + 60_000L, zone))
        assertEquals(expectedTarget, ReminderLogic.eventTriggerAtMillis(day25, 10, 0, now, zone))

        // 待办必须同时有截止日期、具体时间、未完成、设置了提醒，四个条件缺一不可
        assertEquals(expectedTrigger, ReminderLogic.todoTriggerAtMillis(day25, 10, false, 30, now, zone))
        assertNull(ReminderLogic.todoTriggerAtMillis(day25, 10, true, 30, now, zone))
        assertNull(ReminderLogic.todoTriggerAtMillis(null, 10, false, 30, now, zone))
        assertNull(ReminderLogic.todoTriggerAtMillis(day25, null, false, 30, now, zone))
        assertNull(ReminderLogic.todoTriggerAtMillis(day25, 10, false, null, now, zone))
    }

    @Test
    fun sectionRemindDefaultOffWeekFilterOddEvenAndMissingTime() {
        val zoneId = ZoneId.of("Asia/Shanghai")
        val monday = LocalDate.of(2026, 12, 21) // 周一
        val mondayEpoch = monday.toEpochDay()
        // 2026-12-21 09:00 所在时刻的 now 基准
        val now = monday.atTime(9, 0).atZone(zoneId).toInstant().toEpochMilli()

        val times = listOf(
            ReminderLogic.SectionTimeLite(1, 8 * 60, 8 * 60 + 45),       // 08:00 - 08:45
            ReminderLogic.SectionTimeLite(2, 8 * 60 + 55, 9 * 60 + 40),   // 08:55 - 09:40
            ReminderLogic.SectionTimeLite(3, null, 14 * 60)               // 未填上课时刻，只填下课时刻
        )
        val slots = listOf(
            ReminderLogic.SlotLite("电路原理", "一教201", 1, 1, 2, setOf(1, 2, 3)), // 周一 1~2 节，第 1/2/3 周
            ReminderLogic.SlotLite("高等数学", null, 1, 1, 1, setOf(2)),            // 周一第 1 节且只在第 2 周（1 节内嵌套测试）
            ReminderLogic.SlotLite("离散数学", "三教105", 1, 3, 4, setOf(1))         // 第 1 节有课时才覆盖第 3 小节？slot 范围 3..4 才覆盖第 3 节，改一下见下
        ).mapIndexed { idx, s -> if (idx == 2) s.copy(startSection = 3, endSection = 4) else s }

        // 1) 默认配置（不勾选任何小节）= 不提醒
        val defCfg = ReminderLogic.SectionRemindConfig()
        assertTrue(defCfg.startSections.isEmpty() && defCfg.endSections.isEmpty())
        assertTrue(
            ReminderLogic.computeSectionReminders(now, 7 * 86_400_000L, mondayEpoch, 20, times, slots, defCfg, zoneId).isEmpty()
        )

        // 2) 未设置 week1Monday（学期未设第一周周一）时不排任何提醒
        assertTrue(
            ReminderLogic.computeSectionReminders(now, 7 * 86_400_000L, null, 20, times, slots, ReminderLogic.SectionRemindConfig(setOf(3)), zoneId).isEmpty()
        )

        // 3) 第 1 周周二~周日之间：扫描未来 3 小时（到周一 12:00），此时 08:00/08:55 都已过去（不补弹），09:40 的第 2 节下课时刻在未来
        val nearNow = monday.atTime(8, 50).atZone(zoneId).toInstant().toEpochMilli()
        val occ2 = ReminderLogic.computeSectionReminders(
            nearNow, 3 * 3600_000L, mondayEpoch, 20, times, slots,
            ReminderLogic.SectionRemindConfig(startSections = setOf(1), endSections = setOf(2), advanceMinutes = 10),
            zoneId
        )
        assertEquals(1, occ2.size)
        assertFalse(occ2.single().isStart)
        assertEquals(2, occ2.single().sectionNo)
        assertTrue(occ2.single().body.contains("电路原理")) // 第 2 小节当天有电路原理（1..2 节覆盖）
        // 触发时间 = 09:40 减 10 分钟 = 09:30
        assertEquals(monday.atTime(9, 30).atZone(zoneId).toInstant().toEpochMilli(), occ2.single().triggerAtMillis)

        // 4) 单双周与周次过滤：第 2 周（12-28 周一）第 1 小节有「电路原理」和「高等数学」（都覆盖第 1 小节且 weeks 含 2），合并为一条通知
        val week2Start = monday.plusWeeks(1).atTime(7, 0).atZone(zoneId).toInstant().toEpochMilli()
        val occWeek2 = ReminderLogic.computeSectionReminders(
            week2Start, 24 * 3600_000L, mondayEpoch, 20, times, slots,
            ReminderLogic.SectionRemindConfig(startSections = setOf(1), endSections = emptySet(), advanceMinutes = 0),
            zoneId
        ).filter { it.sectionNo == 1 && it.isStart }
        assertEquals(1, occWeek2.size)
        assertTrue(occWeek2.single().body.contains("电路原理"))
        assertTrue(occWeek2.single().body.contains("高等数学"))

        // 第 4 周（12-21 + 21 天 = 2027-01-11 周一）：电路原理只在 1..3 周、高等数学只在 2 周，因此第 4 周周一第 1 节无课，不提醒
        val week4Start = monday.plusWeeks(3).atTime(7, 0).atZone(zoneId).toInstant().toEpochMilli()
        val occWeek4 = ReminderLogic.computeSectionReminders(
            week4Start, 24 * 3600_000L, mondayEpoch, 20, times, slots,
            ReminderLogic.SectionRemindConfig(startSections = setOf(1), endSections = emptySet(), advanceMinutes = 0),
            zoneId
        ).filter { it.sectionNo == 1 }
        assertTrue(occWeek4.isEmpty())

        // 5) 总周数限制：设学期只有 1 周，则第 2 周不提醒
        val overTotalWeeks = ReminderLogic.computeSectionReminders(
            week2Start, 24 * 3600_000L, mondayEpoch, 1, times, slots,
            ReminderLogic.SectionRemindConfig(startSections = setOf(1)), zoneId
        )
        assertTrue(overTotalWeeks.isEmpty())

        // 6) 第 3 节未填上课时刻，即使勾了上课提醒也跳过；下课时刻已填则正常提醒
        val monday7 = monday.atTime(7, 0).atZone(zoneId).toInstant().toEpochMilli()
        val sec3 = ReminderLogic.computeSectionReminders(
            monday7, 24 * 3600_000L, mondayEpoch, 20, times, slots,
            ReminderLogic.SectionRemindConfig(startSections = setOf(3), endSections = setOf(3), advanceMinutes = 5),
            zoneId
        )
        assertEquals(1, sec3.size)
        assertFalse(sec3.single().isStart)
        assertEquals(monday.atTime(13, 55).atZone(zoneId).toInstant().toEpochMilli(), sec3.single().triggerAtMillis)
    }

    @Test
    fun bigSectionMergeMappingAndFlexibleTimeParser() {
        assertEquals(1, ScheduleLogic.bigSectionIndexOf(1))
        assertEquals(1, ScheduleLogic.bigSectionIndexOf(2))
        assertEquals(2, ScheduleLogic.bigSectionIndexOf(3))
        assertEquals(2, ScheduleLogic.bigSectionIndexOf(4))
        assertEquals(5, ScheduleLogic.bigSectionIndexOf(9))
        assertEquals(5, ScheduleLogic.bigSectionIndexOf(10))

        assertEquals("第一大节", ScheduleLogic.bigSectionName(1))
        assertEquals("第二大节", ScheduleLogic.bigSectionName(2))
        assertEquals("第三大节", ScheduleLogic.bigSectionName(3))
        assertEquals("第四大节", ScheduleLogic.bigSectionName(4))
        assertEquals("第五大节", ScheduleLogic.bigSectionName(5))

        val spans10 = ScheduleLogic.bigSectionSpans(10)
        assertEquals(5, spans10.size)
        for (i in 0 until 5) {
            assertEquals(i + 1, spans10[i].bigIndex)
            assertEquals(i * 2 + 1, spans10[i].startSection)
            assertEquals(i * 2 + 2, spans10[i].endSection)
            assertEquals(2, spans10[i].sectionCount)
        }
        // 奇数小节兜底不越界
        val spans11 = ScheduleLogic.bigSectionSpans(11)
        assertEquals(6, spans11.size)
        assertEquals(11, spans11.last().startSection)
        assertEquals(11, spans11.last().endSection)
        assertEquals(1, spans11.last().sectionCount)
        assertTrue(ScheduleLogic.bigSectionSpans(0).isEmpty())

        // 小节时刻输入容错
        assertEquals(8 * 60 + 45, ScheduleLogic.parseFlexibleTimeInput("08:45"))
        assertEquals(8 * 60 + 5, ScheduleLogic.parseFlexibleTimeInput("8:5"))
        assertEquals(8 * 60 + 45, ScheduleLogic.parseFlexibleTimeInput("845"))
        assertEquals(8 * 60 + 5, ScheduleLogic.parseFlexibleTimeInput("0805"))
        assertEquals(8 * 60, ScheduleLogic.parseFlexibleTimeInput("8"))
        assertEquals(23 * 60 + 59, ScheduleLogic.parseFlexibleTimeInput(" 23：59 "))
        assertNull(ScheduleLogic.parseFlexibleTimeInput("24:00"))
        assertNull(ScheduleLogic.parseFlexibleTimeInput("12:60"))
        assertNull(ScheduleLogic.parseFlexibleTimeInput("2560"))
        assertNull(ScheduleLogic.parseFlexibleTimeInput("abc"))
        assertNull(ScheduleLogic.parseFlexibleTimeInput(""))
    }
}
