package com.augi.schedule.domain

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * 本地系统通知提醒的纯计算规则（不依赖 Android 框架，便于 JVM 单元测试）。
 * 提前分钟数约定：null = 不提醒；0 = 到点准时提醒；正整数 = 提前 N 分钟提醒。
 */
object ReminderLogic {
    const val MAX_EVENT_ADVANCE_MIN: Int = 10080 // 日程/待办最多提前 7 天
    const val MAX_SECTION_ADVANCE_MIN: Int = 180 // 上下课提醒最多提前 3 小时

    val PRESET_OPTIONS: List<Pair<Int?, String>> = listOf(
        null to "不提醒",
        0 to "到点准时提醒",
        5 to "提前 5 分钟",
        15 to "提前 15 分钟",
        30 to "提前 30 分钟",
        60 to "提前 1 小时",
        120 to "提前 2 小时",
        1440 to "提前 1 天"
    )

    fun normalizeEventAdvance(minutes: Int?): Int? {
        if (minutes == null || minutes < 0) return null
        return minutes.coerceAtMost(MAX_EVENT_ADVANCE_MIN)
    }

    fun normalizeSectionAdvance(minutes: Int): Int = minutes.coerceIn(0, MAX_SECTION_ADVANCE_MIN)

    fun remindLabel(minutes: Int?): String = when {
        minutes == null || minutes < 0 -> "不提醒"
        minutes == 0 -> "到点准时提醒"
        minutes % 1440 == 0 -> "提前 ${minutes / 1440} 天"
        minutes % 60 == 0 -> "提前 ${minutes / 60} 小时"
        else -> "提前 $minutes 分钟"
    }

    fun dateTimeMillis(dateEpochDay: Long, minuteOfDay: Int, zone: ZoneId): Long {
        val t = minuteOfDay.coerceIn(0, 1439)
        return LocalDate.ofEpochDay(dateEpochDay)
            .atTime(LocalTime.of(t / 60, t % 60))
            .atZone(zone)
            .toInstant()
            .toEpochMilli()
    }

    /** 日程提醒触发时间戳；remindBefore 为 null 或目标开始时刻已不晚于当前时间时不返回有效提醒。 */
    fun eventTriggerAtMillis(
        startEpochDay: Long,
        startMinute: Int,
        remindBefore: Int?,
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault()
    ): Long? {
        val adv = normalizeEventAdvance(remindBefore) ?: return null
        val target = dateTimeMillis(startEpochDay, startMinute, zone)
        val trigger = target - adv * 60_000L
        return if (trigger > nowMillis) trigger else null
    }

    /** 待办提醒触发时间戳：必须同时有截止日期和具体时间、未完成、设置了提前提醒且触发时刻在未来。 */
    fun todoTriggerAtMillis(
        dueEpochDay: Long?,
        dueMinute: Int?,
        isDone: Boolean,
        remindBefore: Int?,
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault()
    ): Long? {
        if (isDone || dueEpochDay == null || dueMinute == null) return null
        val adv = normalizeEventAdvance(remindBefore) ?: return null
        val target = dateTimeMillis(dueEpochDay, dueMinute, zone)
        val trigger = target - adv * 60_000L
        return if (trigger > nowMillis) trigger else null
    }

    data class SectionTimeLite(
        val sectionNo: Int,
        val startMinute: Int?,
        val endMinute: Int?
    )

    data class SlotLite(
        val courseName: String,
        val room: String?,
        val dayOfWeek: Int,
        val startSection: Int,
        val endSection: Int,
        val weeks: Set<Int>
    )

    /** 小节上下课提醒配置：默认两个集合都为空 = 默认不提醒。 */
    data class SectionRemindConfig(
        val startSections: Set<Int> = emptySet(),
        val endSections: Set<Int> = emptySet(),
        val advanceMinutes: Int = 10
    )

    data class SectionOccurrence(
        val sectionNo: Int,
        val isStart: Boolean,
        val targetAtMillis: Long,
        val triggerAtMillis: Long,
        val notifyId: Int,
        val title: String,
        val body: String
    )

    fun sectionNotifyId(sectionNo: Int, isStart: Boolean): Int =
        4000 + sectionNo * 2 + (if (isStart) 0 else 1)

    /**
     * 计算 [nowMillis, nowMillis + horizonMillis] 窗口内的小节上下课提醒。
     * 仅在该天处于学期周次内、且该小节当天确实有课程时段（星期与小节范围匹配、周次命中）时提醒；
     * 同一小节同一时刻若有多门分组课，合并为一条通知，避免连响。
     */
    fun computeSectionReminders(
        nowMillis: Long,
        horizonMillis: Long,
        week1MondayEpochDay: Long?,
        totalWeeks: Int,
        sectionTimes: List<SectionTimeLite>,
        slots: List<SlotLite>,
        config: SectionRemindConfig,
        zone: ZoneId = ZoneId.systemDefault()
    ): List<SectionOccurrence> {
        if (config.startSections.isEmpty() && config.endSections.isEmpty()) return emptyList()
        if (week1MondayEpochDay == null || totalWeeks < 1) return emptyList()

        val adv = normalizeSectionAdvance(config.advanceMinutes)
        val timeBySec = sectionTimes.associateBy { it.sectionNo }
        val baseDate: LocalDate = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val week1Monday = LocalDate.ofEpochDay(week1MondayEpochDay)
        val windowEnd = nowMillis + horizonMillis
        val result = ArrayList<SectionOccurrence>()

        // 从今天起扫描，直到覆盖窗口末尾（额外多扫一天以覆盖提前量跨午夜触发的情况）
        val lastOffset = ((windowEnd - nowMillis) / 86_400_000L).toInt() + 2
        for (dayOffset in 0..lastOffset) {
            val date = baseDate.plusDays(dayOffset.toLong())
            val week = ScheduleLogic.weekNumberOfDate(week1Monday, date)
            if (week !in 1..totalWeeks) continue

            val tasks = config.startSections.map { it to true } + config.endSections.map { it to false }
            for ((sec, isStart) in tasks) {
                if (sec < 1) continue
                val st = timeBySec[sec] ?: continue
                val minute: Int = (if (isStart) st.startMinute else st.endMinute) ?: continue

                val matchingSlots = slots.filter { s ->
                    s.dayOfWeek == date.dayOfWeek.value &&
                        sec in s.startSection..s.endSection &&
                        week in s.weeks
                }
                if (matchingSlots.isEmpty()) continue

                val targetAt = date.atTime(LocalTime.of(minute / 60, minute % 60))
                    .atZone(zone).toInstant().toEpochMilli()
                val triggerAt = targetAt - adv * 60_000L
                if (triggerAt <= nowMillis || triggerAt > windowEnd) continue

                val names = matchingSlots.map { it.courseName }.distinct()
                val coursePart = names.take(2).joinToString("、") + if (names.size > 2) " 等${names.size}门" else ""
                val room = matchingSlots.firstNotNullOfOrNull { it.room?.takeIf { r -> r.isNotBlank() } }
                val roomPart = if (room != null) "（$room）" else ""
                val timeStr = ScheduleLogic.formatMinutes(minute)
                val title = if (isStart) "上课提醒 · 第${sec}节" else "下课提醒 · 第${sec}节"
                val body = when {
                    adv == 0 && isStart -> "现在上课（$timeStr）：$coursePart$roomPart"
                    adv == 0 && !isStart -> "现在下课（$timeStr）：$coursePart"
                    isStart -> "$coursePart$roomPart · $adv 分钟后上课（$timeStr）"
                    else -> "$coursePart · $adv 分钟后下课（$timeStr）"
                }

                result.add(
                    SectionOccurrence(
                        sectionNo = sec,
                        isStart = isStart,
                        targetAtMillis = targetAt,
                        triggerAtMillis = triggerAt,
                        notifyId = sectionNotifyId(sec, isStart),
                        title = title,
                        body = body
                    )
                )
            }
        }
        return result.sortedBy { it.triggerAtMillis }
    }

    /** 提前分钟数下拉选项编码，供 SimpleDropdown 使用（null 编码为 -1L）。 */
    fun advanceToOptionId(minutes: Int?): Long = (minutes ?: -1).toLong()
    fun optionIdToAdvance(id: Long): Int? = if (id < 0L) null else id.toInt()
}
