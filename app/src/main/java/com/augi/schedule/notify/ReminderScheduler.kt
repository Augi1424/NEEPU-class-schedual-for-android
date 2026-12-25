package com.augi.schedule.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.augi.schedule.KebiaoApp
import com.augi.schedule.data.db.AppDatabase
import com.augi.schedule.data.db.ScheduleEventEntity
import com.augi.schedule.data.db.TodoEntity
import com.augi.schedule.domain.ReminderLogic
import com.augi.schedule.domain.ScheduleLogic
import com.augi.schedule.domain.WeekCodec

/**
 * 本地提醒闹钟调度器。
 * - 有精确闹钟权限（SCHEDULE_EXACT_ALARM，Android 12+）时使用 setExactAndAllowWhileIdle 分秒不差触发；
 * - 未授权时降级使用免权限的 setAndAllowWhileIdle（仍会提醒，可能有几分钟系统级延迟），不抛异常；
 * - 每次覆盖安装、开机、App 回前台或相关数据变更后重新同步，保证闹钟不丢不重。
 */
object ReminderScheduler {
    const val ACTION_POMODORO = "com.augi.schedule.action.POMODORO_DONE"
    const val ACTION_EVENT = "com.augi.schedule.action.EVENT_REMIND"
    const val ACTION_TODO = "com.augi.schedule.action.TODO_REMIND"
    const val ACTION_SECTION = "com.augi.schedule.action.SECTION_REMIND"

    const val EXTRA_NOTIFY_ID = "notify_id"
    const val EXTRA_TITLE = "notify_title"
    const val EXTRA_BODY = "notify_body"

    const val REQ_POMODORO = 910001
    private const val EVENT_REQ_BASE = 100_000
    private const val TODO_REQ_BASE = 300_000
    private const val SECTION_SLOT_BASE = 500_000
    private const val SECTION_SLOT_COUNT = 64

    /** 小节提醒滚动窗口：未来 48 小时内的提醒一次性排入系统，每次触发后再滚动续排。 */
    private const val SECTION_HORIZON_MS = 48L * 3600_000L

    fun eventRequestCode(id: Long): Int = EVENT_REQ_BASE + ((id % 100_000L).toInt())
    fun todoRequestCode(id: Long): Int = TODO_REQ_BASE + ((id % 100_000L).toInt())

    private fun alarmManager(context: Context): AlarmManager =
        context.applicationContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    private fun broadcastPi(
        context: Context,
        requestCode: Int,
        action: String,
        extras: (Intent.() -> Unit)? = null,
        noCreate: Boolean = false
    ): PendingIntent? {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            this.action = action
            extras?.invoke(this)
        }
        val flags = if (noCreate) {
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        }
        return PendingIntent.getBroadcast(context, requestCode, intent, flags)
    }

    /**
     * 注册一个唤醒型闹钟；返回 true 表示以精确模式注册，false 表示因无精确闹钟权限降级为近似闹钟或未注册。
     */
    private fun scheduleAt(context: Context, triggerAtMs: Long, requestCode: Int, action: String, extras: Intent.() -> Unit): Boolean {
        if (triggerAtMs <= System.currentTimeMillis()) return false
        val pi = broadcastPi(context, requestCode, action, extras, noCreate = false) ?: return false
        val am = alarmManager(context)
        if (NotificationHelper.canScheduleExactAlarms(context)) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            return true
        }
        if (Build.VERSION.SDK_INT < 31) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            return true
        }
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
        return false
    }

    private fun cancel(context: Context, requestCode: Int, action: String) {
        val am = alarmManager(context)
        val pi = broadcastPi(context, requestCode, action, extras = null, noCreate = true)
        if (pi != null) {
            am.cancel(pi)
            pi.cancel()
        }
    }

    // ---------- 番茄钟 ----------
    fun schedulePomodoro(context: Context, endAtMs: Long) {
        scheduleAt(context, endAtMs, REQ_POMODORO, ACTION_POMODORO) { }
    }

    fun cancelPomodoro(context: Context) {
        cancel(context, REQ_POMODORO, ACTION_POMODORO)
    }

    // ---------- 日程提醒 ----------
    fun cancelEventReminder(context: Context, eventId: Long) {
        cancel(context, eventRequestCode(eventId), ACTION_EVENT)
    }

    fun syncEventReminder(context: Context, event: ScheduleEventEntity): Boolean {
        cancelEventReminder(context, event.id)
        if (event.id == 0L) return false
        val trigger = ReminderLogic.eventTriggerAtMillis(
            event.startEpochDay, event.startMinute, event.remindBeforeMinutes, System.currentTimeMillis()
        ) ?: return false
        val startText = "${java.time.LocalDate.ofEpochDay(event.startEpochDay)} ${ScheduleLogic.formatMinutes(event.startMinute)}"
        val body = buildString {
            append("开始时间：$startText")
            if (event.location.isNotBlank()) append(" · 地点：${event.location}")
        }
        return scheduleAt(context, trigger, eventRequestCode(event.id), ACTION_EVENT) {
            putExtra(EXTRA_NOTIFY_ID, 1000 + (event.id % 100_000L).toInt())
            putExtra(EXTRA_TITLE, "日程提醒 · ${event.title}")
            putExtra(EXTRA_BODY, body)
        }
    }

    // ---------- 待办提醒 ----------
    fun cancelTodoReminder(context: Context, todoId: Long) {
        cancel(context, todoRequestCode(todoId), ACTION_TODO)
    }

    fun syncTodoReminder(context: Context, todo: TodoEntity): Boolean {
        cancelTodoReminder(context, todo.id)
        if (todo.id == 0L) return false
        val trigger = ReminderLogic.todoTriggerAtMillis(
            todo.dueDateEpochDay, todo.dueMinuteOfDay, todo.isDone, todo.remindBeforeMinutes, System.currentTimeMillis()
        ) ?: return false
        val dueDay = todo.dueDateEpochDay ?: return false
        val dueMin = todo.dueMinuteOfDay ?: return false
        val body = "截止时间：${java.time.LocalDate.ofEpochDay(dueDay)} ${ScheduleLogic.formatMinutes(dueMin)}"
        return scheduleAt(context, trigger, todoRequestCode(todo.id), ACTION_TODO) {
            putExtra(EXTRA_NOTIFY_ID, 2000 + (todo.id % 100_000L).toInt())
            putExtra(EXTRA_TITLE, "待办提醒 · ${todo.title}")
            putExtra(EXTRA_BODY, body)
        }
    }

    // ---------- 小节上下课提醒（滚动窗口 + 固定槽位） ----------
    suspend fun syncSectionReminders(context: Context) {
        val app = context.applicationContext as? KebiaoApp ?: return
        syncSectionReminders(context, app.database)
    }

    suspend fun syncSectionReminders(context: Context, db: AppDatabase) {
        val appContext = context.applicationContext
        // 先清空全部小节槽位，保证关闭或取消后旧闹钟零残留
        for (slot in 0 until SECTION_SLOT_COUNT) {
            cancel(appContext, SECTION_SLOT_BASE + slot, ACTION_SECTION)
        }

        val settingsStore = com.augi.schedule.data.repo.SettingsStore(appContext)
        val cfg = ReminderLogic.SectionRemindConfig(
            startSections = settingsStore.sectionRemindStartSections.value,
            endSections = settingsStore.sectionRemindEndSections.value,
            advanceMinutes = settingsStore.sectionRemindAdvanceMinutes.value
        )
        if (cfg.startSections.isEmpty() && cfg.endSections.isEmpty()) return

        val sems = db.semesterDao().getAll()
        if (sems.isEmpty()) return
        val currentId = appContext.getSharedPreferences("kebiao_settings", Context.MODE_PRIVATE)
            .getLong("current_semester_id", 0L)
        val activeSem = sems.firstOrNull { it.id == currentId } ?: sems.lastOrNull() ?: return
        val week1Monday = activeSem.week1MondayEpochDay ?: return

        val sectionTimes = db.semesterDao().getSectionTimesForSemester(activeSem.id).map {
            ReminderLogic.SectionTimeLite(it.sectionNo, it.startMinute, it.endMinute)
        }
        val courseNamesById = db.courseDao().getForSemester(activeSem.id).associate { it.id to it.name }
        val slots = db.courseDao().getSlotsForSemester(activeSem.id).map { s ->
            ReminderLogic.SlotLite(
                courseName = courseNamesById[s.courseId] ?: "课程",
                room = s.room,
                dayOfWeek = s.dayOfWeek,
                startSection = s.startSection,
                endSection = s.endSection,
                weeks = WeekCodec.decode(s.weeksCsv)
            )
        }

        val now = System.currentTimeMillis()
        val occurrences = ReminderLogic.computeSectionReminders(
            nowMillis = now,
            horizonMillis = SECTION_HORIZON_MS,
            week1MondayEpochDay = week1Monday,
            totalWeeks = activeSem.totalWeeks,
            sectionTimes = sectionTimes,
            slots = slots,
            config = cfg
        ).take(SECTION_SLOT_COUNT)

        for ((index, occ) in occurrences.withIndex()) {
            scheduleAt(appContext, occ.triggerAtMillis, SECTION_SLOT_BASE + index, ACTION_SECTION) {
                putExtra(EXTRA_NOTIFY_ID, occ.notifyId)
                putExtra(EXTRA_TITLE, occ.title)
                putExtra(EXTRA_BODY, occ.body)
            }
        }
    }

    /** 全量恢复：日程、待办、小节提醒与番茄钟统一重排（用于开机、覆盖安装、改时间、App 回前台）。 */
    suspend fun syncAllReminders(context: Context, db: AppDatabase) {
        val now = System.currentTimeMillis()
        for (e in db.scheduleEventDao().getAllList()) {
            syncEventReminder(context, e)
        }
        for (t in db.todoDao().getAllList()) {
            syncTodoReminder(context, t)
        }
        syncSectionReminders(context, db)
        PomodoroStore.restoreAfterReboot(context, now)
    }

    suspend fun syncAllReminders(context: Context) {
        val app = context.applicationContext as? KebiaoApp ?: return
        syncAllReminders(context, app.database)
    }
}
