package com.augi.schedule.notify

import android.content.Context
import com.augi.schedule.domain.PomodoroLogic
import com.augi.schedule.ui.MainTabs

data class PomodoroState(
    val status: String,
    val phase: String,
    val durationMinutes: Int,
    val focusMinutes: Int,
    val restMinutes: Int,
    val totalRounds: Int,
    val completedFocusRounds: Int,
    val endAtMs: Long,
    val pausedRemainingMs: Long,
    val lastCompletedAtMs: Long,
    val lastCompletedRounds: Int,
    val lastCompletedFocusMin: Int
) {
    val isRunning: Boolean get() = status == PomodoroStore.STATUS_RUNNING
    val isPaused: Boolean get() = status == PomodoroStore.STATUS_PAUSED
    val isFocusPhase: Boolean get() = phase == PomodoroLogic.PHASE_FOCUS
    val isRestPhase: Boolean get() = phase == PomodoroLogic.PHASE_REST

    val spec: PomodoroLogic.CycleSpec get() = PomodoroLogic.CycleSpec(focusMinutes, restMinutes, totalRounds)

    /** 当前段正在进行的第几轮专注（1..totalRounds；休息时下一轮专注为 completedFocusRounds + 1）。 */
    val nextFocusRound: Int get() = (completedFocusRounds + 1).coerceAtMost(totalRounds)

    fun remainingMs(nowMs: Long): Long = when (status) {
        PomodoroStore.STATUS_RUNNING -> PomodoroLogic.remainingMs(endAtMs, nowMs)
        PomodoroStore.STATUS_PAUSED -> pausedRemainingMs.coerceAtLeast(0L)
        else -> 0L
    }

    fun displayRemainingMs(nowMs: Long): Long = when (status) {
        PomodoroStore.STATUS_RUNNING -> remainingMs(nowMs)
        PomodoroStore.STATUS_PAUSED -> pausedRemainingMs.coerceAtLeast(0L)
        else -> focusMinutes.coerceIn(PomodoroLogic.MIN_MINUTES, PomodoroLogic.MAX_MINUTES) * 60_000L
    }

    val totalDurationMs: Long get() = durationMinutes.coerceAtLeast(1) * 60_000L
}

/**
 * 循环番茄钟状态持久化：用 SharedPreferences 保存专注/休息阶段、轮数与目标结束时间戳；
 * 真正到点推进与系统通知由 AlarmManager + ReminderReceiver 触发本类统一处理，退到后台或息屏也会连续进行。
 */
object PomodoroStore {
    const val STATUS_IDLE = "IDLE"
    const val STATUS_RUNNING = "RUNNING"
    const val STATUS_PAUSED = "PAUSED"

    private const val PREFS = "kebiao_pomodoro"
    private const val KEY_STATUS = "status"
    private const val KEY_PHASE = "phase"
    private const val KEY_DURATION_MIN = "duration_min"
    private const val KEY_DEFAULT_MIN = "default_min"
    private const val KEY_FOCUS_MIN = "focus_min"
    private const val KEY_REST_MIN = "rest_min"
    private const val KEY_TOTAL_ROUNDS = "total_rounds"
    private const val KEY_COMPLETED_ROUNDS = "completed_rounds"
    private const val KEY_END_AT_MS = "end_at_ms"
    private const val KEY_PAUSED_REMAINING = "paused_remaining_ms"
    private const val KEY_LAST_COMPLETED_AT = "last_completed_at"
    private const val KEY_LAST_COMPLETED_ROUNDS = "last_completed_rounds"
    private const val KEY_LAST_COMPLETED_FOCUS_MIN = "last_completed_focus_min"

    /** 所有番茄钟通知共用一个通知 ID：新阶段直接覆盖旧通知，通知栏只保留最新一条。 */
    const val POMODORO_NOTIFY_ID = 2001

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun state(context: Context): PomodoroState {
        val p = prefs(context)
        val rawStatus = p.getString(KEY_STATUS, STATUS_IDLE) ?: STATUS_IDLE
        val status = if (rawStatus in listOf(STATUS_IDLE, STATUS_RUNNING, STATUS_PAUSED)) rawStatus else STATUS_IDLE
        val rawPhase = p.getString(KEY_PHASE, PomodoroLogic.PHASE_FOCUS)
        val phase = if (rawPhase == PomodoroLogic.PHASE_REST) PomodoroLogic.PHASE_REST else PomodoroLogic.PHASE_FOCUS

        val focusMin = PomodoroLogic.normalizeMinutes(
            p.getInt(KEY_FOCUS_MIN, p.getInt(KEY_DEFAULT_MIN, PomodoroLogic.DEFAULT_FOCUS_MINUTES))
        )
        val restMin = PomodoroLogic.normalizeRestMinutes(
            p.getInt(KEY_REST_MIN, PomodoroLogic.DEFAULT_REST_MINUTES)
        )
        val totalRounds = PomodoroLogic.normalizeRounds(
            p.getInt(KEY_TOTAL_ROUNDS, PomodoroLogic.DEFAULT_ROUNDS)
        )
        val durationMin = PomodoroLogic.normalizeMinutes(p.getInt(KEY_DURATION_MIN, focusMin))
        val completed = if (status == STATUS_IDLE) 0 else p.getInt(KEY_COMPLETED_ROUNDS, 0).coerceIn(0, totalRounds)

        return PomodoroState(
            status = status,
            phase = phase,
            durationMinutes = if (status == STATUS_IDLE) focusMin else durationMin,
            focusMinutes = focusMin,
            restMinutes = restMin,
            totalRounds = totalRounds,
            completedFocusRounds = completed,
            endAtMs = p.getLong(KEY_END_AT_MS, 0L),
            pausedRemainingMs = p.getLong(KEY_PAUSED_REMAINING, 0L),
            lastCompletedAtMs = p.getLong(KEY_LAST_COMPLETED_AT, 0L),
            lastCompletedRounds = p.getInt(KEY_LAST_COMPLETED_ROUNDS, 0),
            lastCompletedFocusMin = p.getInt(KEY_LAST_COMPLETED_FOCUS_MIN, 0)
        )
    }

    /** 开始一组新的循环番茄钟：立即进入第 1 轮专注，记住本次三项设定作为下次初始值。 */
    @Synchronized
    fun start(
        context: Context,
        focusMinutes: Int,
        restMinutes: Int,
        rounds: Int,
        nowMs: Long = System.currentTimeMillis()
    ): PomodoroLogic.CycleSpec {
        val f = PomodoroLogic.normalizeMinutes(focusMinutes)
        val r = PomodoroLogic.normalizeRestMinutes(restMinutes)
        val n = PomodoroLogic.normalizeRounds(rounds)
        val endAt = nowMs + f * 60_000L
        prefs(context).edit()
            .putString(KEY_STATUS, STATUS_RUNNING)
            .putString(KEY_PHASE, PomodoroLogic.PHASE_FOCUS)
            .putInt(KEY_DURATION_MIN, f)
            .putInt(KEY_DEFAULT_MIN, f)
            .putInt(KEY_FOCUS_MIN, f)
            .putInt(KEY_REST_MIN, r)
            .putInt(KEY_TOTAL_ROUNDS, n)
            .putInt(KEY_COMPLETED_ROUNDS, 0)
            .putLong(KEY_END_AT_MS, endAt)
            .putLong(KEY_PAUSED_REMAINING, 0L)
            .putLong(KEY_LAST_COMPLETED_AT, 0L)
            .apply()
        ReminderScheduler.schedulePomodoro(context, endAt)
        return PomodoroLogic.CycleSpec(f, r, n)
    }

    @Synchronized
    fun pause(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        var st = state(context)
        if (st.status != STATUS_RUNNING) return false
        if (nowMs >= st.endAtMs) {
            // 点暂停时本段已经到点：先推进到当前应处阶段（不弹过期通知），若已整组完成则直接结束
            st = advanceLocked(context, nowMs, sendNotification = false)
            if (st.status != STATUS_RUNNING) return true
        }
        val rem = st.remainingMs(nowMs)
        if (rem <= 0L) return false
        prefs(context).edit()
            .putString(KEY_STATUS, STATUS_PAUSED)
            .putLong(KEY_PAUSED_REMAINING, rem)
            .putLong(KEY_END_AT_MS, 0L)
            .apply()
        ReminderScheduler.cancelPomodoro(context)
        return true
    }

    @Synchronized
    fun resume(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        val st = state(context)
        if (st.status != STATUS_PAUSED || st.pausedRemainingMs <= 0L) return false
        val endAt = nowMs + st.pausedRemainingMs
        prefs(context).edit()
            .putString(KEY_STATUS, STATUS_RUNNING)
            .putLong(KEY_END_AT_MS, endAt)
            .putLong(KEY_PAUSED_REMAINING, 0L)
            .apply()
        ReminderScheduler.schedulePomodoro(context, endAt)
        return true
    }

    /** 手动跳过当前段（提前结束本次专注进入休息，或提前结束休息进入下一轮专注），从当前时刻起算完整下一段，不发系统通知。 */
    @Synchronized
    fun skipCurrentSegment(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        val st = state(context)
        if (st.status == STATUS_IDLE) return false
        val next = PomodoroLogic.nextSegment(st.phase, st.completedFocusRounds, nowMs, st.spec)
        if (next.isFinished) {
            writeFinishedLocked(context, nowMs, st.totalRounds, st.totalRounds * st.focusMinutes)
            return true
        }
        val durMin = (next.durationMs / 60_000L).toInt()
        prefs(context).edit()
            .putString(KEY_STATUS, STATUS_RUNNING)
            .putString(KEY_PHASE, next.phase)
            .putInt(KEY_DURATION_MIN, durMin)
            .putInt(KEY_COMPLETED_ROUNDS, next.completedFocusRounds)
            .putLong(KEY_END_AT_MS, next.endAtMs)
            .putLong(KEY_PAUSED_REMAINING, 0L)
            .apply()
        ReminderScheduler.schedulePomodoro(context, next.endAtMs)
        return true
    }

    /** 结束当前整组计时并回到初始待开始状态；restoreFactoryDefault=true 时恢复 25 分钟专注 / 5 分钟休息 / 4 轮。 */
    @Synchronized
    fun reset(context: Context, restoreFactoryDefault: Boolean = false) {
        ReminderScheduler.cancelPomodoro(context)
        val editor = prefs(context).edit()
            .putString(KEY_STATUS, STATUS_IDLE)
            .putString(KEY_PHASE, PomodoroLogic.PHASE_FOCUS)
            .putInt(KEY_COMPLETED_ROUNDS, 0)
            .putLong(KEY_END_AT_MS, 0L)
            .putLong(KEY_PAUSED_REMAINING, 0L)
            .putLong(KEY_LAST_COMPLETED_AT, 0L)
        if (restoreFactoryDefault) {
            editor.putInt(KEY_DURATION_MIN, PomodoroLogic.DEFAULT_FOCUS_MINUTES)
                .putInt(KEY_DEFAULT_MIN, PomodoroLogic.DEFAULT_FOCUS_MINUTES)
                .putInt(KEY_FOCUS_MIN, PomodoroLogic.DEFAULT_FOCUS_MINUTES)
                .putInt(KEY_REST_MIN, PomodoroLogic.DEFAULT_REST_MINUTES)
                .putInt(KEY_TOTAL_ROUNDS, PomodoroLogic.DEFAULT_ROUNDS)
        }
        editor.apply()
    }

    /**
     * 闹钟广播触发入口（内部负责推进状态、排下一段闹钟并发送对应系统通知）。
     * 返回 true 表示本次确实推进了阶段；若未到点或为用户已暂停/结束后迟到的旧广播则返回 false，绝不误发通知。
     */
    @Synchronized
    fun handleAlarm(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        val st = state(context)
        if (st.status != STATUS_RUNNING) return false
        if (nowMs < st.endAtMs - 2_000L) {
            ReminderScheduler.schedulePomodoro(context, st.endAtMs)
            return false
        }
        advanceLocked(context, maxOf(nowMs, st.endAtMs), sendNotification = true)
        return true
    }

    /** App 在前台轮询发现已到点但广播尚未送达时的兜底：推进到当前应处阶段并发一次最新通知；返回是否发生了推进。 */
    @Synchronized
    fun advanceIfDueInForeground(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        val st = state(context)
        if (st.status != STATUS_RUNNING || nowMs < st.endAtMs) return false
        advanceLocked(context, nowMs, sendNotification = true)
        return true
    }

    /** 开机、覆盖安装或回前台同步时调用：未结束则重排当前段闹钟；关机期间已跨过阶段则沿时间轴静默推进对齐，不补发过期通知。 */
    @Synchronized
    fun restoreAfterReboot(context: Context, nowMs: Long = System.currentTimeMillis()) {
        val st = state(context)
        when (st.status) {
            STATUS_PAUSED -> ReminderScheduler.cancelPomodoro(context)
            STATUS_RUNNING -> {
                if (nowMs >= st.endAtMs) {
                    advanceLocked(context, nowMs, sendNotification = false)
                } else {
                    ReminderScheduler.schedulePomodoro(context, st.endAtMs)
                }
            }
        }
    }

    private fun advanceLocked(context: Context, nowMs: Long, sendNotification: Boolean): PomodoroState {
        val before = state(context)
        val res = PomodoroLogic.advanceToNow(before.phase, before.completedFocusRounds, before.endAtMs, nowMs, before.spec)
        if (!res.transitioned) {
            if (before.status == STATUS_RUNNING) ReminderScheduler.schedulePomodoro(context, before.endAtMs)
            return before
        }
        if (res.finished) {
            val totalRounds = before.totalRounds
            val totalFocusMin = totalRounds * before.focusMinutes
            writeFinishedLocked(context, res.endAtMs, totalRounds, totalFocusMin)
            val after = state(context)
            if (sendNotification) postPhaseNotification(context, after, res.transitions)
            return after
        } else {
            val durMin = (res.durationMs / 60_000L).toInt()
            prefs(context).edit()
                .putString(KEY_STATUS, STATUS_RUNNING)
                .putString(KEY_PHASE, res.phase)
                .putInt(KEY_DURATION_MIN, durMin)
                .putInt(KEY_COMPLETED_ROUNDS, res.completedFocusRounds)
                .putLong(KEY_END_AT_MS, res.endAtMs)
                .putLong(KEY_PAUSED_REMAINING, 0L)
                .apply()
            ReminderScheduler.schedulePomodoro(context, res.endAtMs)
            val after = state(context)
            if (sendNotification) postPhaseNotification(context, after, res.transitions)
            return after
        }
    }

    private fun writeFinishedLocked(context: Context, finishedAtMs: Long, rounds: Int, focusMin: Int) {
        val keepFocusMin = state(context).focusMinutes
        prefs(context).edit()
            .putString(KEY_STATUS, STATUS_IDLE)
            .putString(KEY_PHASE, PomodoroLogic.PHASE_FOCUS)
            .putInt(KEY_DURATION_MIN, keepFocusMin)
            .putInt(KEY_COMPLETED_ROUNDS, 0)
            .putLong(KEY_END_AT_MS, 0L)
            .putLong(KEY_PAUSED_REMAINING, 0L)
            .putLong(KEY_LAST_COMPLETED_AT, finishedAtMs)
            .putInt(KEY_LAST_COMPLETED_ROUNDS, rounds)
            .putInt(KEY_LAST_COMPLETED_FOCUS_MIN, focusMin)
            .apply()
        ReminderScheduler.cancelPomodoro(context)
    }

    private fun postPhaseNotification(context: Context, st: PomodoroState, transitions: Int) {
        val title: String
        val body: String
        when {
            st.status == STATUS_IDLE -> {
                title = "番茄钟全部完成"
                body = "已完成全部 ${st.totalRounds} 轮专注（共 ${st.totalRounds * st.focusMinutes} 分钟），休息一下吧"
            }
            st.phase == PomodoroLogic.PHASE_FOCUS -> {
                val round = st.completedFocusRounds + 1
                title = if (transitions > 1) "番茄钟 · 第 $round/${st.totalRounds} 轮专注" else "休息结束 · 开始专注"
                body = "开始第 $round / ${st.totalRounds} 轮专注（${st.focusMinutes} 分钟）" +
                    if (transitions > 1) "，已自动对齐当前进度" else ""
            }
            else -> {
                title = if (transitions > 1) "番茄钟 · 休息中" else "专注完成 · 开始休息"
                body = "第 ${st.completedFocusRounds} / ${st.totalRounds} 轮专注已完成，休息 ${st.restMinutes} 分钟"
            }
        }
        NotificationHelper.show(
            context,
            NotificationHelper.CHANNEL_POMODORO,
            POMODORO_NOTIFY_ID,
            title,
            body,
            openTab = MainTabs.POMODORO
        )
    }
}
