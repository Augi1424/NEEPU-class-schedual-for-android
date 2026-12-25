package com.augi.schedule.domain

import java.util.Locale
import kotlin.math.ceil

/**
 * 循环番茄钟纯计算规则（不依赖 Android，便于单元测试）。
 * 一轮流程：专注 → 休息，自动连续进行，共进行 totalRounds 轮专注；最后一轮专注完成后直接结束，不再计时休息。
 * 不做通用正计时与单次倒计时器（手机自带计时器已具备）。
 */
object PomodoroLogic {
    const val DEFAULT_MINUTES: Int = 25
    const val DEFAULT_FOCUS_MINUTES: Int = 25
    const val DEFAULT_REST_MINUTES: Int = 5
    const val DEFAULT_ROUNDS: Int = 4

    const val MIN_MINUTES: Int = 1
    const val MAX_MINUTES: Int = 240
    const val MIN_REST_MINUTES: Int = 1
    const val MAX_REST_MINUTES: Int = 120
    const val MIN_ROUNDS: Int = 1
    const val MAX_ROUNDS: Int = 20

    const val PHASE_FOCUS: String = "FOCUS"
    const val PHASE_REST: String = "REST"

    // ---------- 专注分钟数 ----------
    fun isValidMinutes(minutes: Int): Boolean = minutes in MIN_MINUTES..MAX_MINUTES

    /** 非法值回退到默认 25 分钟，越界值夹紧到合法区间。 */
    fun normalizeMinutes(minutes: Int): Int = when {
        minutes == 0 -> DEFAULT_FOCUS_MINUTES
        minutes < MIN_MINUTES -> MIN_MINUTES
        minutes > MAX_MINUTES -> MAX_MINUTES
        else -> minutes
    }

    fun parseMinutesInput(text: String): Int? {
        val v = text.trim().toIntOrNull() ?: return null
        return if (isValidMinutes(v)) v else null
    }

    // ---------- 休息分钟数 ----------
    fun isValidRestMinutes(minutes: Int): Boolean = minutes in MIN_REST_MINUTES..MAX_REST_MINUTES

    /** 0 回退默认 5 分钟，负值夹紧到最小 1，超上限夹紧到 120。 */
    fun normalizeRestMinutes(minutes: Int): Int = when {
        minutes == 0 -> DEFAULT_REST_MINUTES
        minutes < MIN_REST_MINUTES -> MIN_REST_MINUTES
        minutes > MAX_REST_MINUTES -> MAX_REST_MINUTES
        else -> minutes
    }

    fun parseRestMinutesInput(text: String): Int? {
        val v = text.trim().toIntOrNull() ?: return null
        return if (isValidRestMinutes(v)) v else null
    }

    // ---------- 轮数 ----------
    fun isValidRounds(rounds: Int): Boolean = rounds in MIN_ROUNDS..MAX_ROUNDS

    /** 0 回退默认 4 轮，负值夹紧到最小 1，超上限夹紧到 20。 */
    fun normalizeRounds(rounds: Int): Int = when {
        rounds == 0 -> DEFAULT_ROUNDS
        rounds < MIN_ROUNDS -> MIN_ROUNDS
        rounds > MAX_ROUNDS -> MAX_ROUNDS
        else -> rounds
    }

    fun parseRoundsInput(text: String): Int? {
        val v = text.trim().toIntOrNull() ?: return null
        return if (isValidRounds(v)) v else null
    }

    /** 整组预计总分钟数（含休息）：N 次专注 + (N-1) 次休息；输入非法时返回 0。 */
    fun estimatedTotalMinutes(focusMinutes: Int, restMinutes: Int, totalRounds: Int): Int {
        if (!isValidMinutes(focusMinutes) || !isValidRestMinutes(restMinutes) || !isValidRounds(totalRounds)) return 0
        return focusMinutes * totalRounds + restMinutes * (totalRounds - 1)
    }

    data class CycleSpec(
        val focusMinutes: Int,
        val restMinutes: Int,
        val totalRounds: Int
    ) {
        val focusMs: Long get() = focusMinutes.toLong() * 60_000L
        val restMs: Long get() = restMinutes.toLong() * 60_000L
    }

    data class NextSegment(
        val isFinished: Boolean,
        val phase: String,
        val completedFocusRounds: Int,
        val durationMs: Long,
        val endAtMs: Long
    )

    /**
     * 计算「当前段结束后」紧接着进入的下一段。
     * @param phase 当前刚结束的段（FOCUS 或 REST）
     * @param completedFocusRounds 当前段开始前已经完成的专注轮数（FOCUS 段结束时则 +1）
     * @param startAtMs 下一段的起点时间戳
     */
    fun nextSegment(phase: String, completedFocusRounds: Int, startAtMs: Long, spec: CycleSpec): NextSegment {
        val total = spec.totalRounds.coerceIn(MIN_ROUNDS, MAX_ROUNDS)
        return if (phase == PHASE_FOCUS) {
            val newCompleted = completedFocusRounds + 1
            if (newCompleted >= total) {
                NextSegment(
                    isFinished = true,
                    phase = PHASE_FOCUS,
                    completedFocusRounds = total,
                    durationMs = 0L,
                    endAtMs = startAtMs
                )
            } else {
                NextSegment(
                    isFinished = false,
                    phase = PHASE_REST,
                    completedFocusRounds = newCompleted,
                    durationMs = spec.restMs,
                    endAtMs = startAtMs + spec.restMs
                )
            }
        } else {
            NextSegment(
                isFinished = false,
                phase = PHASE_FOCUS,
                completedFocusRounds = completedFocusRounds,
                durationMs = spec.focusMs,
                endAtMs = startAtMs + spec.focusMs
            )
        }
    }

    data class AdvanceResult(
        val transitioned: Boolean,
        val finished: Boolean,
        val phase: String,
        val completedFocusRounds: Int,
        val durationMs: Long,
        val endAtMs: Long,
        val transitions: Int,
        val lastTransitionAtMs: Long
    )

    /**
     * 把运行中的计时沿理论时间轴推进到 nowMs 所在的段（或整组完成）。
     * 新段起点锚定上一段的理论结束时刻，单次闹钟延迟不会造成后续轮次整体后移漂移。
     */
    fun advanceToNow(
        phase: String,
        completedFocusRounds: Int,
        endAtMs: Long,
        nowMs: Long,
        spec: CycleSpec
    ): AdvanceResult {
        var curPhase = if (phase == PHASE_REST) PHASE_REST else PHASE_FOCUS
        var completed = completedFocusRounds.coerceIn(0, spec.totalRounds.coerceAtLeast(1))
        var curEnd = endAtMs
        var lastTransition = endAtMs
        var count = 0
        while (nowMs >= curEnd) {
            val next = nextSegment(curPhase, completed, curEnd, spec)
            count++
            lastTransition = curEnd
            if (next.isFinished) {
                return AdvanceResult(
                    transitioned = true,
                    finished = true,
                    phase = PHASE_FOCUS,
                    completedFocusRounds = next.completedFocusRounds,
                    durationMs = 0L,
                    endAtMs = curEnd,
                    transitions = count,
                    lastTransitionAtMs = lastTransition
                )
            }
            curPhase = next.phase
            completed = next.completedFocusRounds
            curEnd = next.endAtMs
        }
        val durMs = if (curPhase == PHASE_FOCUS) spec.focusMs else spec.restMs
        return AdvanceResult(
            transitioned = count > 0,
            finished = false,
            phase = curPhase,
            completedFocusRounds = completed,
            durationMs = durMs,
            endAtMs = curEnd,
            transitions = count,
            lastTransitionAtMs = lastTransition
        )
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
