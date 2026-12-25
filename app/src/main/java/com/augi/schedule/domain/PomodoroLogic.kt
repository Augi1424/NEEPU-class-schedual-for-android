package com.augi.schedule.domain

import java.util.Locale
import kotlin.math.ceil

/** 番茄钟纯计算规则（不依赖 Android，便于单元测试）。只做可自定义时长的番茄钟，不做通用正计时/倒计时器。 */
object PomodoroLogic {
    const val DEFAULT_MINUTES: Int = 25
    const val MIN_MINUTES: Int = 1
    const val MAX_MINUTES: Int = 240

    fun isValidMinutes(minutes: Int): Boolean = minutes in MIN_MINUTES..MAX_MINUTES

    /** 非法值回退到默认 25 分钟，越界值夹紧到合法区间。 */
    fun normalizeMinutes(minutes: Int): Int = when {
        minutes < MIN_MINUTES -> if (minutes == 0) DEFAULT_MINUTES else MIN_MINUTES
        minutes > MAX_MINUTES -> MAX_MINUTES
        else -> minutes
    }

    fun parseMinutesInput(text: String): Int? {
        val v = text.trim().toIntOrNull() ?: return null
        return if (isValidMinutes(v)) v else null
    }

    fun remainingMs(endAtMs: Long, nowMs: Long): Long = (endAtMs - nowMs).coerceAtLeast(0L)

    /** 剩余时间格式化为 MM:SS；非整秒向上取整，避免最后不足 1 秒时提前显示 00:00。 */
    fun formatRemaining(remainingMs: Long): String {
        val totalSeconds = ceil(remainingMs.coerceAtLeast(0L) / 1000.0).toLong()
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }

    /** 已进行进度 0f..1f；时长为 0 时返回 0f。 */
    fun progress(totalDurationMs: Long, remainingMs: Long): Float {
        if (totalDurationMs <= 0L) return 0f
        val done = (totalDurationMs - remainingMs.coerceIn(0L, totalDurationMs)).toFloat()
        return (done / totalDurationMs.toFloat()).coerceIn(0f, 1f)
    }
}
