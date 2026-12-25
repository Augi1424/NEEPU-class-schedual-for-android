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

    /**
     * 小节时刻手动输入容错解析：支持 "08:45"、"8:5"、"850"、"0830"、"8点"不识别，空串返回 null，非法时间返回 null。
     * 返回 0..1439 的分钟数，仅用于设置页手动填写小节时刻，不影响表格导入解析。
     */
    fun parseFlexibleTimeInput(raw: String): Int? {
        val t = raw.trim().replace('：', ':').replace('.', ':').replace(" ", "")
        if (t.isEmpty()) return null
        if (t.contains(':')) {
            val parts = t.split(':')
            if (parts.size != 2 || parts[0].isEmpty() || parts[1].isEmpty()) return null
            if (!parts[0].all { it.isDigit() } || !parts[1].all { it.isDigit() }) return null
            if (parts[0].length > 2 || parts[1].length > 2) return null
            val h = parts[0].toIntOrNull() ?: return null
            val m = parts[1].toIntOrNull() ?: return null
            return if (h in 0..23 && m in 0..59) h * 60 + m else null
        }
        if (!t.all { it.isDigit() }) return null
        return when (t.length) {
            1, 2 -> t.toIntOrNull()?.takeIf { it in 0..23 }?.times(60)
            3 -> {
                val h = t.substring(0, 1).toIntOrNull() ?: return null
                val m = t.substring(1).toIntOrNull() ?: return null
                if (m in 0..59) h * 60 + m else null
            }
            4 -> {
                val h = t.substring(0, 2).toIntOrNull() ?: return null
                val m = t.substring(2).toIntOrNull() ?: return null
                if (h in 0..23 && m in 0..59) h * 60 + m else null
            }
            else -> null
        }
    }

    /** 小节所属大节序号：1、2 节为第 1 大节，3、4 节为第 2 大节，依此类推。 */
    fun bigSectionIndexOf(sectionNo: Int): Int = if (sectionNo < 1) 1 else (sectionNo - 1) / 2 + 1

    private fun chineseNumber(n: Int): String {
        if (n <= 10) return arrayOf("", "一", "二", "三", "四", "五", "六", "七", "八", "九", "十")[n]
        if (n < 20) return "十" + chineseNumber(n - 10)
        if (n < 100) {
            val tens = n / 10
            val ones = n % 10
            return chineseNumber(tens) + "十" + (if (ones == 0) "" else chineseNumber(ones))
        }
        return n.toString()
    }

    fun bigSectionName(bigIndex: Int): String = "第${chineseNumber(bigIndex.coerceAtLeast(1))}大节"

    /** 把 1..maxSection 两两合并成大节区间（如 1..10 得到 5 个大节，各跨 2 行）。 */
    fun bigSectionSpans(maxSection: Int): List<BigSectionSpan> {
        if (maxSection < 1) return emptyList()
        val out = ArrayList<BigSectionSpan>()
        var sec = 1
        var idx = 1
        while (sec <= maxSection) {
            val end = minOf(sec + 1, maxSection)
            out.add(BigSectionSpan(idx, sec, end, end - sec + 1))
            sec += 2
            idx++
        }
        return out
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

data class BigSectionSpan(
    val bigIndex: Int,
    val startSection: Int,
    val endSection: Int,
    val sectionCount: Int
)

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
