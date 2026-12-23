package com.augi.schedule.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

object ScheduleLogic {
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
    private val weekCn = arrayOf("", "一", "二", "三", "四", "五", "六", "日")

    fun dayLabel(day: Int): String = "星期" + (weekCn.getOrNull(day) ?: "$day")

    fun relativeTermOf(termCode: String?, cohortYear: Int?): Int? {
        if (termCode.isNullOrBlank() || cohortYear == null) return null
        val m = Regex("""(\d{4})\s*-\s*(\d{4})\s*-\s*(\d+)""").find(termCode) ?: return null
        val y1 = m.groupValues[1].toIntOrNull() ?: return null
        val k = m.groupValues[3].toIntOrNull() ?: return null
        val s = (y1 - cohortYear) * 2 + k
        return if (s > 0) s else null
    }

    fun mondayOfWeekDate(date: LocalDate): LocalDate = date.with(DayOfWeek.MONDAY)

    /** 相对 week1Monday 计算日期所在教学周；week1Monday 之前为 0 或负数，超过总周数为较大值。 */
    fun weekNumberOfDate(week1Monday: LocalDate, date: LocalDate): Int {
        val days = ChronoUnit.DAYS.between(week1Monday, date)
        return (Math.floorDiv(days, 7L) + 1L).toInt()
    }

    fun mondayOfTeachingWeek(week1Monday: LocalDate, week: Int): LocalDate =
        week1Monday.plusWeeks((week - 1).toLong())

    fun dateForSlot(week1Monday: LocalDate, week: Int, dayOfWeek: Int): LocalDate =
        mondayOfTeachingWeek(week1Monday, week).plusDays((dayOfWeek - 1).toLong())

    fun minutesOf(text: String): Int? {
        val parts = text.trim().split(':')
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }

    fun formatMinutes(minute: Int?): String {
        if (minute == null) return ""
        return LocalTime.of(minute / 60, minute % 60).format(timeFmt)
    }

    fun sectionLabel(start: Int, end: Int): String = if (start == end) "第${start}节" else "第${start}-${end}节"

    fun weeksSummary(weeks: Set<Int>): String = WeekCodec.formatRanges(weeks, "、")

    fun defaultColorIndex(key: String): Int = (key.hashCode() and 0x7fffffff) % 10

    fun defaultTotalWeeks(coursesWeeks: Iterable<Int>, base: Int = 20): Int =
        maxOf(base, coursesWeeks.maxOrNull() ?: 1).coerceAtMost(40)

    /**
     * 根据一次水平滑动的累计位移计算目标教学周：左滑（位移为负）下一周，右滑（位移为正）上一周。
     * 未达触发阈值不切换；结果限制在 1..totalWeeks，单次手势最多切换一周。
     */
    fun weekAfterHorizontalSwipe(
        currentWeek: Int,
        totalWeeks: Int,
        totalDragX: Float,
        thresholdPx: Float
    ): Int {
        val maxWeek = totalWeeks.coerceAtLeast(1)
        val cur = currentWeek.coerceIn(1, maxWeek)
        if (thresholdPx <= 0f) return cur
        return when {
            totalDragX <= -thresholdPx -> (cur + 1).coerceAtMost(maxWeek)
            totalDragX >= thresholdPx -> (cur - 1).coerceAtLeast(1)
            else -> cur
        }
    }

    fun epochMillis(date: LocalDate, minuteOfDay: Int, zoneOffsetSeconds: Int = 0): Long {
        // 纯日期时间算术（按本地日历偏移后的 UTC 毫秒，用于跨日期时间段冲突比较）
        val ldt = LocalDateTime.of(date, LocalTime.of(minuteOfDay / 60, minuteOfDay % 60))
        return (ldt.toEpochSecond(java.time.ZoneOffset.ofTotalSeconds(zoneOffsetSeconds))) * 1000L
    }
}

data class ConflictWindow(
    val label: String,
    val startEpochDay: Long,
    val startMinute: Int,
    val endEpochDay: Long,
    val endMinute: Int
) {
    val startAbs: Long get() = startEpochDay * 1440L + startMinute
    val endAbs: Long get() = endEpochDay * 1440L + endMinute
}

fun conflictsWith(target: ConflictWindow, others: List<ConflictWindow>): List<ConflictWindow> {
    if (target.endAbs <= target.startAbs) return emptyList()
    return others.filter { it.endAbs > it.startAbs && target.startAbs < it.endAbs && it.startAbs < target.endAbs }
}

data class PlacedInterval<T>(val value: T, val lane: Int, val laneCount: Int)

/** 将同一列中互相重叠（或 transitive 重叠）的时间块分配到并排泳道；首尾相接不算重叠。 */
fun <T> assignLanes(items: List<T>, startOf: (T) -> Int, endOf: (T) -> Int): List<PlacedInterval<T>> {
    if (items.isEmpty()) return emptyList()
    val sorted = items.sortedWith(compareBy({ startOf(it) }, { endOf(it) }))
    val result = mutableListOf<PlacedInterval<T>>()
    var i = 0
    while (i < sorted.size) {
        val cluster = mutableListOf<T>()
        var clusterEnd = endOf(sorted[i])
        var j = i
        while (j < sorted.size) {
            val item = sorted[j]
            if (j > i && startOf(item) >= clusterEnd) break
            cluster.add(item)
            clusterEnd = maxOf(clusterEnd, endOf(item))
            j++
        }
        val laneEnds = mutableListOf<Int>()
        val laneOf = mutableMapOf<T, Int>()
        for (item in cluster) {
            var chosen = laneEnds.indexOfFirst { it <= startOf(item) }
            if (chosen < 0) {
                chosen = laneEnds.size
                laneEnds.add(endOf(item))
            } else {
                laneEnds[chosen] = endOf(item)
            }
            laneOf[item] = chosen
        }
        val totalLanes = laneEnds.size.coerceAtLeast(1)
        for (item in cluster) {
            result.add(PlacedInterval(item, laneOf[item] ?: 0, totalLanes))
        }
        i = j
    }
    return result
}
