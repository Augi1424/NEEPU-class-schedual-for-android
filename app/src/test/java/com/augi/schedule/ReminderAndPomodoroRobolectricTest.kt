package com.augi.schedule

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.room.Room
import com.augi.schedule.data.db.*
import com.augi.schedule.notify.*
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/** Robolectric 测试：验证真实 Android 框架语义下的通知发出、AlarmManager 闹钟注册与取消、小节槽位清理重排与番茄钟持久化。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ReminderAndPomodoroRobolectricTest {

    private val context get() = RuntimeEnvironment.getApplication()
    private val openedDbs = ArrayList<AppDatabase>()

    @After
    fun tearDown() {
        openedDbs.forEach { runCatching { it.close() } }
        openedDbs.clear()
        PomodoroStore.reset(context, restoreFactoryDefault = true)
    }

    private data class AlarmEntry(val pi: PendingIntent, val triggerAt: Long, val action: String?)

    private fun entriesByAction(action: String): List<AlarmEntry> {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val shadowAm = shadowOf(am)
        return shadowAm.scheduledAlarms.mapNotNull { sa ->
            val pi = sa.operation ?: return@mapNotNull null
            val si = runCatching { shadowOf(pi).savedIntent }.getOrNull()
            if (si?.action == action) AlarmEntry(pi, sa.triggerAtTime, si.action) else null
        }
    }

    private fun notificationTitles(): List<String?> {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        return shadowOf(nm).allNotifications.map { it.extras.getString("android.title") }
    }

    @Test
    fun notificationHelperCreatesChannelsAndPostsSystemNotification() {
        NotificationHelper.createChannels(context)
        assertTrue(NotificationHelper.canPostNotifications(context))
        assertTrue(NotificationHelper.canScheduleExactAlarms(context))

        val ok = NotificationHelper.show(
            context, NotificationHelper.CHANNEL_POMODORO, 9527, "番茄钟时间到", "本次 25 分钟专注已完成", openTab = 1, openPomodoro = true
        )
        assertTrue(ok)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val sent = shadowOf(nm).allNotifications.firstOrNull { it.extras.getString("android.title") == "番茄钟时间到" }
        assertNotNull(sent)
        assertNotNull(sent!!.contentIntent)
        assertTrue(notificationTitles().contains("番茄钟时间到"))
    }

    @Test
    fun reminderReceiverPostsExpectedNotificationForEachAction() {
        val rc = ReminderReceiver()

        rc.onReceive(
            context,
            Intent(context, ReminderReceiver::class.java).setAction(ReminderScheduler.ACTION_EVENT)
                .putExtra(ReminderScheduler.EXTRA_NOTIFY_ID, 1101)
                .putExtra(ReminderScheduler.EXTRA_TITLE, "日程提醒 · 组会")
                .putExtra(ReminderScheduler.EXTRA_BODY, "开始时间：2026-12-26 10:00")
        )
        assertTrue(notificationTitles().contains("日程提醒 · 组会"))

        rc.onReceive(
            context,
            Intent(context, ReminderReceiver::class.java).setAction(ReminderScheduler.ACTION_TODO)
                .putExtra(ReminderScheduler.EXTRA_NOTIFY_ID, 2201)
                .putExtra(ReminderScheduler.EXTRA_TITLE, "待办提醒 · 交实验报告")
                .putExtra(ReminderScheduler.EXTRA_BODY, "截止时间：2026-12-26 20:00")
        )
        assertTrue(notificationTitles().contains("待办提醒 · 交实验报告"))

        rc.onReceive(
            context,
            Intent(context, ReminderReceiver::class.java).setAction(ReminderScheduler.ACTION_SECTION)
                .putExtra(ReminderScheduler.EXTRA_NOTIFY_ID, 4002)
                .putExtra(ReminderScheduler.EXTRA_TITLE, "上课提醒 · 第1节")
                .putExtra(ReminderScheduler.EXTRA_BODY, "10 分钟后上课")
        )
        assertTrue(notificationTitles().contains("上课提醒 · 第1节"))
    }

    @Test
    fun pomodoroStoreLifecycleAndAntiStaleAlarm() {
        val baseNow = 1_800_000_000_000L
        PomodoroStore.reset(context, restoreFactoryDefault = true)
        assertEquals(25, PomodoroStore.state(context).defaultMinutes)
        assertEquals(PomodoroStore.STATUS_IDLE, PomodoroStore.state(context).status)

        // 自定义 40 分钟启动：写入默认时长、状态 RUNNING、注册到点闹钟
        val used = PomodoroStore.start(context, 40, nowMs = baseNow)
        assertEquals(40, used)
        val st1 = PomodoroStore.state(context)
        assertEquals(PomodoroStore.STATUS_RUNNING, st1.status)
        assertEquals(40, st1.defaultMinutes)
        assertEquals(baseNow + 40 * 60_000L, st1.endAtMs)
        assertEquals(40 * 60_000L, st1.remainingMs(baseNow))
        assertTrue(entriesByAction(ReminderScheduler.ACTION_POMODORO).isNotEmpty())

        // 提前触发不完成（防误报）
        assertNull(PomodoroStore.handleAlarm(context, nowMs = baseNow + 10 * 60_000L))
        assertEquals(PomodoroStore.STATUS_RUNNING, PomodoroStore.state(context).status)

        // 暂停取消闹钟并保留剩余毫秒，暂停中触发 handleAlarm 返回 null
        val pauseAt = baseNow + 5 * 60_000L
        assertTrue(PomodoroStore.pause(context, nowMs = pauseAt))
        assertEquals(PomodoroStore.STATUS_PAUSED, PomodoroStore.state(context).status)
        val pausedRem = PomodoroStore.state(context).pausedRemainingMs
        assertEquals(35 * 60_000L, pausedRem)
        assertTrue(entriesByAction(ReminderScheduler.ACTION_POMODORO).isEmpty())
        assertNull(PomodoroStore.handleAlarm(context, nowMs = baseNow + 100 * 60_000L))

        // 继续专注：按暂停剩余时长恢复 endAtMs
        val resumeAt = pauseAt + 3 * 60_000L
        assertTrue(PomodoroStore.resume(context, nowMs = resumeAt))
        assertEquals(resumeAt + pausedRem, PomodoroStore.state(context).endAtMs)

        // 模拟关机跨过结束时刻：restoreAfterReboot 静默归位且不补发过期通知
        val beforeNotif = notificationTitles().size
        PomodoroStore.restoreAfterReboot(context, nowMs = resumeAt + pausedRem + 60_000L)
        assertEquals(PomodoroStore.STATUS_IDLE, PomodoroStore.state(context).status)
        assertEquals(beforeNotif, notificationTitles().size)

        // 前台兜底到点完成：发一次通知，之后迟到的广播不重复发
        PomodoroStore.start(context, 25, nowMs = baseNow)
        val finishAt = baseNow + 25 * 60_000L
        assertTrue(PomodoroStore.completeIfDueInForeground(context, nowMs = finishAt))
        assertFalse(PomodoroStore.completeIfDueInForeground(context, nowMs = finishAt + 500L))
        assertNull(PomodoroStore.handleAlarm(context, nowMs = finishAt + 1000L))
        assertEquals(1, notificationTitles().count { it == "番茄钟时间到" })
        assertEquals(25, PomodoroStore.state(context).lastCompletedDurationMin)

        // 恢复出厂默认
        PomodoroStore.start(context, 50, nowMs = baseNow)
        assertEquals(50, PomodoroStore.state(context).defaultMinutes)
        PomodoroStore.reset(context, restoreFactoryDefault = true)
        assertEquals(25, PomodoroStore.state(context).defaultMinutes)
    }

    @Test
    fun eventAndTodoRemindersScheduleUpdateAndCancelAlarms() {
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val target = java.time.Instant.ofEpochMilli(now + 6 * 3600_000L).atZone(zone)
        val futureDay = target.toLocalDate().toEpochDay()
        val futureMin = target.hour * 60 + target.minute

        // 日程默认 remindBeforeMinutes = null：不排闹钟
        val ev0 = ScheduleEventEntity(id = 42L, title = "开组会", startEpochDay = futureDay, startMinute = futureMin, endEpochDay = futureDay, endMinute = futureMin + 30)
        assertFalse(ReminderScheduler.syncEventReminder(context, ev0))
        assertEquals(0, entriesByAction(ReminderScheduler.ACTION_EVENT).size)

        // 设置提前 30 分钟：闹钟排上，triggerAt 恰好等于开始时刻减 30 分钟
        assertTrue(ReminderScheduler.syncEventReminder(context, ev0.copy(remindBeforeMinutes = 30)))
        val expectedTrig = com.augi.schedule.domain.ReminderLogic.eventTriggerAtMillis(futureDay, futureMin, 30, now)!!
        assertEquals(1, entriesByAction(ReminderScheduler.ACTION_EVENT).count { it.triggerAt == expectedTrig })

        // 改为提前 60 分钟：同一 requestCode 更新替换，不产生并发重复闹钟
        assertTrue(ReminderScheduler.syncEventReminder(context, ev0.copy(remindBeforeMinutes = 60)))
        val expectedTrig60 = com.augi.schedule.domain.ReminderLogic.eventTriggerAtMillis(futureDay, futureMin, 60, now)!!
        assertEquals(1, entriesByAction(ReminderScheduler.ACTION_EVENT).count { it.triggerAt == expectedTrig60 })
        assertEquals(0, entriesByAction(ReminderScheduler.ACTION_EVENT).count { it.triggerAt == expectedTrig })

        // 改回不提醒：闹钟取消
        assertFalse(ReminderScheduler.syncEventReminder(context, ev0.copy(remindBeforeMinutes = null)))
        assertEquals(0, entriesByAction(ReminderScheduler.ACTION_EVENT).size)

        // 待办：只有日期没有具体时间不排；补齐具体时间排上；勾选完成取消；删除取消
        val todo = TodoEntity(id = 77L, title = "交作业", dueDateEpochDay = futureDay, dueMinuteOfDay = null, remindBeforeMinutes = 15)
        assertFalse(ReminderScheduler.syncTodoReminder(context, todo))
        assertEquals(0, entriesByAction(ReminderScheduler.ACTION_TODO).size)

        val todoFull = todo.copy(dueMinuteOfDay = futureMin)
        assertTrue(ReminderScheduler.syncTodoReminder(context, todoFull))
        assertEquals(1, entriesByAction(ReminderScheduler.ACTION_TODO).size)

        assertFalse(ReminderScheduler.syncTodoReminder(context, todoFull.copy(isDone = true)))
        assertEquals(0, entriesByAction(ReminderScheduler.ACTION_TODO).size)

        assertTrue(ReminderScheduler.syncTodoReminder(context, todoFull))
        ReminderScheduler.cancelTodoReminder(context, 77L)
        assertEquals(0, entriesByAction(ReminderScheduler.ACTION_TODO).size)
    }

    @Test
    fun sectionRemindersSlotSchedulingClearsAllSlotsWhenDisabled() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        openedDbs.add(db)

        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val monday = today.with(java.time.DayOfWeek.MONDAY)
        val semId = db.semesterDao().insert(
            SemesterEntity(termCode = "2026-2027-1", week1MondayEpochDay = monday.toEpochDay(), totalWeeks = 20)
        )
        context.getSharedPreferences("kebiao_settings", Context.MODE_PRIVATE).edit().putLong("current_semester_id", semId).apply()

        // 选一个未来 90 分钟的小节时刻（既可能落在今天也可能跨午夜落在明天，用对应日期星期和教学周建 slot 与时刻）
        val targetMs = System.currentTimeMillis() + 90 * 60_000L
        val targetDate = java.time.Instant.ofEpochMilli(targetMs).atZone(zone)
        val targetDow = targetDate.dayOfWeek.value
        val targetWeek = ((targetDate.toLocalDate().toEpochDay() - monday.toEpochDay()) / 7L + 1L).toInt()
        val targetStartMin = targetDate.hour * 60 + targetDate.minute
        val targetEndMin = (targetStartMin + 40).coerceAtMost(1439)
        val testSec = 4

        val courseId = db.courseDao().insert(CourseEntity(semesterId = semId, name = "测试小节课程", credit = 2.0))
        db.courseDao().insertSlot(
            CourseSlotEntity(courseId = courseId, dayOfWeek = targetDow, startSection = testSec, endSection = testSec + 1, weeksCsv = "$targetWeek", room = "一教101")
        )
        db.semesterDao().insertSectionTime(SectionTimeEntity(semesterId = semId, sectionNo = testSec, startMinute = targetStartMin, endMinute = targetEndMin))

        val settings = com.augi.schedule.data.repo.SettingsStore(context)
        // 默认不勾选任何小节 → 0 条闹钟
        settings.setSectionRemindStartSections(emptySet())
        settings.setSectionRemindEndSections(emptySet())
        ReminderScheduler.syncSectionReminders(context, db)
        assertEquals(0, entriesByAction(ReminderScheduler.ACTION_SECTION).size)

        // 勾选第 testSec 节上课提醒提前 30 分钟 → 恰好 1 条该小节的到点提前闹钟
        settings.setSectionRemindStartSections(setOf(testSec))
        settings.setSectionRemindAdvanceMinutes(30)
        ReminderScheduler.syncSectionReminders(context, db)
        val sectionAlarms = entriesByAction(ReminderScheduler.ACTION_SECTION)
        assertEquals(1, sectionAlarms.size)
        val expectedTarget = targetDate.toLocalDate().atTime(targetStartMin / 60, targetStartMin % 60).atZone(zone).toInstant().toEpochMilli()
        assertEquals(expectedTarget - 30 * 60_000L, sectionAlarms.single().triggerAt)

        // 改为取消勾选上课提醒 → 重排先清 64 个槽位，旧闹钟 0 残留
        settings.setSectionRemindStartSections(emptySet())
        ReminderScheduler.syncSectionReminders(context, db)
        assertEquals(0, entriesByAction(ReminderScheduler.ACTION_SECTION).size)
    }
}
