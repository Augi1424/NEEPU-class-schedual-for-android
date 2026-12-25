package com.augi.schedule.notify

import android.content.Context
import com.augi.schedule.domain.PomodoroLogic

data class PomodoroState(
    val status: String,
    val durationMinutes: Int,
    val endAtMs: Long,
    val pausedRemainingMs: Long,
    val defaultMinutes: Int,
    val lastCompletedAtMs: Long,
    val lastCompletedDurationMin: Int
) {
    val isRunning: Boolean get() = status == PomodoroStore.STATUS_RUNNING
    val isPaused: Boolean get() = status == PomodoroStore.STATUS_PAUSED

    fun remainingMs(nowMs: Long): Long = when (status) {
        PomodoroStore.STATUS_RUNNING -> PomodoroLogic.remainingMs(endAtMs, nowMs)
        PomodoroStore.STATUS_PAUSED -> pausedRemainingMs.coerceAtLeast(0L)
        else -> 0L
    }

    fun displayRemainingMs(nowMs: Long): Long = when (status) {
        PomodoroStore.STATUS_RUNNING -> remainingMs(nowMs)
        PomodoroStore.STATUS_PAUSED -> pausedRemainingMs.coerceAtLeast(0L)
        else -> durationMinutes.coerceIn(PomodoroLogic.MIN_MINUTES, PomodoroLogic.MAX_MINUTES) * 60_000L
    }

    val totalDurationMs: Long get() = durationMinutes * 60_000L
}

/**
 * 番茄钟状态持久化：用 SharedPreferences 保存目标结束时间戳，Activity 或进程重建后都能恢复计时；
 * 真正到点提醒由 AlarmManager + ReminderReceiver 负责，退到后台或息屏也能收到系统通知。
 */
object PomodoroStore {
    const val STATUS_IDLE = "IDLE"
    const val STATUS_RUNNING = "RUNNING"
    const val STATUS_PAUSED = "PAUSED"

    private const val PREFS = "kebiao_pomodoro"
    private const val KEY_STATUS = "status"
    private const val KEY_DURATION_MIN = "duration_min"
    private const val KEY_DEFAULT_MIN = "default_min"
    private const val KEY_END_AT_MS = "end_at_ms"
    private const val KEY_PAUSED_REMAINING = "paused_remaining_ms"
    private const val KEY_LAST_COMPLETED_AT = "last_completed_at"
    private const val KEY_LAST_COMPLETED_DUR = "last_completed_dur"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun state(context: Context): PomodoroState {
        val p = prefs(context)
        val status = p.getString(KEY_STATUS, STATUS_IDLE) ?: STATUS_IDLE
        val duration = p.getInt(KEY_DURATION_MIN, PomodoroLogic.DEFAULT_MINUTES)
            .coerceIn(PomodoroLogic.MIN_MINUTES, PomodoroLogic.MAX_MINUTES)
        return PomodoroState(
            status = if (status in listOf(STATUS_IDLE, STATUS_RUNNING, STATUS_PAUSED)) status else STATUS_IDLE,
            durationMinutes = duration,
            endAtMs = p.getLong(KEY_END_AT_MS, 0L),
            pausedRemainingMs = p.getLong(KEY_PAUSED_REMAINING, 0L),
            defaultMinutes = p.getInt(KEY_DEFAULT_MIN, PomodoroLogic.DEFAULT_MINUTES)
                .coerceIn(PomodoroLogic.MIN_MINUTES, PomodoroLogic.MAX_MINUTES),
            lastCompletedAtMs = p.getLong(KEY_LAST_COMPLETED_AT, 0L),
            lastCompletedDurationMin = p.getInt(KEY_LAST_COMPLETED_DUR, 0)
        )
    }

    /** 开始一轮新的番茄钟；返回实际采用的时长（分钟）。 */
    @Synchronized
    fun start(context: Context, minutes: Int, nowMs: Long = System.currentTimeMillis()): Int {
        val m = PomodoroLogic.normalizeMinutes(minutes)
        val endAt = nowMs + m * 60_000L
        prefs(context).edit()
            .putString(KEY_STATUS, STATUS_RUNNING)
            .putInt(KEY_DURATION_MIN, m)
            .putInt(KEY_DEFAULT_MIN, m) // 记住本次自定义值作为下次初始值；可一键恢复 25 分钟默认值
            .putLong(KEY_END_AT_MS, endAt)
            .putLong(KEY_PAUSED_REMAINING, 0L)
            .putLong(KEY_LAST_COMPLETED_AT, 0L)
            .apply()
        ReminderScheduler.schedulePomodoro(context, endAt)
        return m
    }

    @Synchronized
    fun pause(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        val st = state(context)
        if (st.status != STATUS_RUNNING) return false
        val rem = st.remainingMs(nowMs)
        if (rem <= 0L) {
            // 点暂停时其实已经到点，直接按完成处理
            completeLocked(context, nowMs, st.durationMinutes)
            notifyFinished(context, st.durationMinutes)
            return true
        }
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

    /** 结束当前计时并回到初始待开始状态；keepLastMinutes=false 时恢复系统默认 25 分钟。 */
    @Synchronized
    fun reset(context: Context, restoreFactoryDefault: Boolean = false) {
        ReminderScheduler.cancelPomodoro(context)
        val editor = prefs(context).edit()
            .putString(KEY_STATUS, STATUS_IDLE)
            .putLong(KEY_END_AT_MS, 0L)
            .putLong(KEY_PAUSED_REMAINING, 0L)
            .putLong(KEY_LAST_COMPLETED_AT, 0L)
        if (restoreFactoryDefault) editor.putInt(KEY_DEFAULT_MIN, PomodoroLogic.DEFAULT_MINUTES)
        editor.apply()
    }

    /**
     * 闹钟广播触发时调用。只有当前确实处于 RUNNING 且已到结束时间（允许 2 秒系统提前量容差）才结算并返回本次分钟数；
     * 若用户提前取消/暂停导致迟到广播到达，返回 null，绝不误发通知。
     */
    @Synchronized
    fun handleAlarm(context: Context, nowMs: Long = System.currentTimeMillis()): Int? {
        val st = state(context)
        if (st.status != STATUS_RUNNING) return null
        if (nowMs < st.endAtMs - 2_000L) {
            // 系统过早触发，重新排一次到点闹钟
            ReminderScheduler.schedulePomodoro(context, st.endAtMs)
            return null
        }
        completeLocked(context, nowMs, st.durationMinutes)
        return st.durationMinutes
    }

    private fun completeLocked(context: Context, nowMs: Long, durationMinutes: Int) {
        prefs(context).edit()
            .putString(KEY_STATUS, STATUS_IDLE)
            .putInt(KEY_DURATION_MIN, durationMinutes)
            .putLong(KEY_END_AT_MS, 0L)
            .putLong(KEY_PAUSED_REMAINING, 0L)
            .putLong(KEY_LAST_COMPLETED_AT, nowMs)
            .putInt(KEY_LAST_COMPLETED_DUR, durationMinutes)
            .apply()
        ReminderScheduler.cancelPomodoro(context)
    }

    private fun notifyFinished(context: Context, durationMinutes: Int) {
        NotificationHelper.show(
            context,
            NotificationHelper.CHANNEL_POMODORO,
            2001,
            "番茄钟时间到",
            "本次 $durationMinutes 分钟专注已完成，休息一下吧",
            openTab = 1,
            openPomodoro = true
        )
    }

    /** App 在前台轮询时发现已到点但广播尚未送达时的兜底：结算并发通知；返回是否刚刚完成。 */
    @Synchronized
    fun completeIfDueInForeground(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        val st = state(context)
        if (st.status != STATUS_RUNNING || nowMs < st.endAtMs) return false
        val finished = handleAlarm(context, nowMs)
        if (finished != null) {
            notifyFinished(context, finished)
            return true
        }
        return false
    }

    /** 开机或覆盖安装后恢复番茄钟闹钟：若关机期间已结束则静默归位，不补发过期通知；未结束则重排到点闹钟。 */
    @Synchronized
    fun restoreAfterReboot(context: Context, nowMs: Long = System.currentTimeMillis()) {
        val st = state(context)
        if (st.status != STATUS_RUNNING) return
        if (st.endAtMs > nowMs) {
            ReminderScheduler.schedulePomodoro(context, st.endAtMs)
        } else {
            completeLocked(context, st.endAtMs, st.durationMinutes)
        }
    }
}
