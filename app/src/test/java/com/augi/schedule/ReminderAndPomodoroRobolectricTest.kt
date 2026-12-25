package com.augi.schedule

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.room.Room
import com.augi.schedule.data.db.*
import com.augi.schedule.domain.PomodoroLogic
import com.augi.schedule.notify.*
import com.augi.schedule.ui.MainTabs
import com.augi.schedule.ui.PlanSubTabs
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

/** Robolectric 测试：验证真实 Android 框架语义下的通知发出与跳转目标、AlarmManager 闹钟注册与取消、小节槽位清理重排与循环番茄钟持久化。 */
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
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancelAll()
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

    private fun openTabOfNotification(title: String): Int {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val n = shadowOf(nm).allNotifications.firstOrNull { it.extras.getString("android.title") == title }
        assertNotNull("找不到标题为「$title」的通知", n)
        val pi = n!!.contentIntent
        assertNotNull(pi)
        return shadowOf(pi).savedIntent.getIntExtra(NotificationHelper.EXTRA_OPEN_TAB, -1)
    }

    private fun planSubTabOfNotification(title: String): Int {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val n = shadowOf(nm).allNotifications.firstOrNull { it.extras.getString("android.title") == title }!!
        return shadowOf(n.contentIntent).savedIntent.getIntExtra(NotificationHelper.EXTRA_OPEN_PLAN_SUB_TAB, -1)
    }

    @Test
    fun notificationHelperCreatesChannelsAndPostsSystemNotification() {
        NotificationHelper.createChannels(context)
        assertTrue(NotificationHelper.canPostNotifications(context))
        assertTrue(NotificationHelper.canScheduleExactAlarms(context))

        val ok = NotificationHelper.show(
            context, NotificationHelper.CHANNEL_POMODORO, 9527, "番茄钟时间到", "第 1 轮专注完成",
            openTab = MainTabs.POMODORO
        )
        assertTrue(ok)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val sent = shadowOf(nm).allNotifications.firstOrNull { it.extras.getString("android.title") == "番茄钟时间到" }
        assertNotNull(sent)
        assertNotNull(sent!!.contentIntent)
        assertEquals(MainTabs.POMODORO, openTabOfNotification("番茄钟时间到"))
    }

    @Test
    fun reminderReceiverPostsExpectedNotificationAndRoutesToCorrectBottomTabs() {
        val rc = ReminderReceiver()

        // 先模拟一个已经结束时间但尚未收到广播的番茄钟，再发 POMODORO 广播：应自动进入休息并发通知到番茄钟 Tab
        PomodoroStore.start(context, 25, 5, 4, nowMs = System.currentTimeMillis() - 26 * 60_000L)
        rc.onReceive(context, Intent(context, ReminderReceiver::class.java).setAction(ReminderScheduler.ACTION_POMODORO))
        assertEquals(PomodoroStore.STATUS_RUNNING, PomodoroStore.state(context).status)
        assertEquals(PomodoroLogic.PHASE_REST, PomodoroStore.state(context).phase)
        assertTrue(notificationTitles().contains("专注完成 · 开始休息"))
        assertEquals(MainTabs.POMODORO, openTabOfNotification("专注完成 · 开始休息"))

        rc.onReceive(
            context,
            Intent(context, ReminderReceiver::class.java).setAction(ReminderScheduler.ACTION_EVENT)
                .putExtra(ReminderScheduler.EXTRA_NOTIFY_ID, 1101)
                .putExtra(ReminderScheduler.EXTRA_TITLE, "日程提醒 · 组会")
                .putExtra(ReminderScheduler.EXTRA_BODY, "开始时间：2026-12-26 10:00")
        )
        assertTrue(notificationTitles().contains("日程提醒 · 组会"))
        // 日程与待办合并进底部「计划」(index 1)，日程通知必须落到计划-日程子选项卡(0)
        assertEquals(MainTabs.PLAN, openTabOfNotification("日程提醒 · 组会"))
        assertEquals(PlanSubTabs.SCHEDULE, planSubTabOfNotification("日程提醒 · 组会"))

        rc.onReceive(
            context,
            Intent(context, ReminderReceiver::class.java).setAction(ReminderScheduler.ACTION_TODO)
                .putExtra(ReminderScheduler.EXTRA_NOTIFY_ID, 2201)
                .putExtra(ReminderScheduler.EXTRA_TITLE, "待办提醒 · 交实验报告")
                .putExtra(ReminderScheduler.EXTRA_BODY, "截止时间：2026-12-26 20:00")
        )
        assertTrue(notificationTitles().contains("待办提醒 · 交实验报告"))
        // 待办通知同样进入底部「计划」(index 1)，但必须落到计划-待办子选项卡(1)，不能停在日程子页
        assertEquals(MainTabs.PLAN, openTabOfNotification("待办提醒 · 交实验报告"))
        assertEquals(PlanSubTabs.TODO, planSubTabOfNotification("待办提醒 · 交实验报告"))

        rc.onReceive(
            context,
            Intent(context, ReminderReceiver::class.java).setAction(ReminderScheduler.ACTION_SECTION)
                .putExtra(ReminderScheduler.EXTRA_NOTIFY_ID, 4002)
                .putExtra(ReminderScheduler.EXTRA_TITLE, "上课提醒 · 第1节")
                .putExtra(ReminderScheduler.EXTRA_BODY, "10 分钟后上课")
        )
        assertTrue(notificationTitles().contains("上课提醒 · 第1节"))
        assertEquals(MainTabs.TIMETABLE, openTabOfNotification("上课提醒 · 第1节"))

        // 锁定底部导航与二级选项卡常量值，防后续调整时无意改乱导致通知跳错位置
        assertEquals(5, MainTabs.COUNT)
        assertEquals(0, MainTabs.TIMETABLE)
        assertEquals(1, MainTabs.PLAN)
        assertEquals(2, MainTabs.POMODORO)
        assertEquals(3, MainTabs.GPA)
        assertEquals(4, MainTabs.SETTINGS)
        assertEquals(0, PlanSubTabs.SCHEDULE)
        assertEquals(1, PlanSubTabs.TODO)
    }

    @Test
    fun pomodoroStoreLifecycleAndAntiStaleAlarm() {
        val baseNow = 1_800_000_000_000L
        PomodoroStore.reset(context, restoreFactoryDefault = true)
        val idle0 = PomodoroStore.state(context)
        assertEquals(25, idle0.focusMinutes)
        assertEquals(5, idle0.restMinutes)
        assertEquals(4, idle0.totalRounds)
        assertEquals(PomodoroStore.STATUS_IDLE, idle0.status)

        // 自定义专注40 / 休息10 / 共3轮：进入第1轮专注，写入记忆配置、注册闹钟
        val used = PomodoroStore.start(context, 40, 10, 3, nowMs = baseNow)
        assertEquals(PomodoroLogic.CycleSpec(40, 10, 3), used)
        val st1 = PomodoroStore.state(context)
        assertEquals(PomodoroStore.STATUS_RUNNING, st1.status)
        assertEquals(PomodoroLogic.PHASE_FOCUS, st1.phase)
        assertEquals(40, st1.focusMinutes)
        assertEquals(10, st1.restMinutes)
        assertEquals(3, st1.totalRounds)
        assertEquals(0, st1.completedFocusRounds)
        assertEquals(baseNow + 40 * 60_000L, st1.endAtMs)
        assertEquals(40 * 60_000L, st1.remainingMs(baseNow))
        assertTrue(entriesByAction(ReminderScheduler.ACTION_POMODORO).any { it.triggerAt == st1.endAtMs })

        // 提前触发不推进（防误报）
        assertFalse(PomodoroStore.handleAlarm(context, nowMs = baseNow + 10 * 60_000L))
        assertEquals(PomodoroLogic.PHASE_FOCUS, PomodoroStore.state(context).phase)

        // 暂停取消闹钟并保留剩余毫秒，暂停中触发 handleAlarm 返回 false
        val pauseAt = baseNow + 5 * 60_000L
        assertTrue(PomodoroStore.pause(context, nowMs = pauseAt))
        assertEquals(PomodoroStore.STATUS_PAUSED, PomodoroStore.state(context).status)
        val pausedRem = PomodoroStore.state(context).pausedRemainingMs
        assertEquals(35 * 60_000L, pausedRem)
        assertTrue(entriesByAction(ReminderScheduler.ACTION_POMODORO).isEmpty())
        assertFalse(PomodoroStore.handleAlarm(context, nowMs = baseNow + 100 * 60_000L))

        // 继续计时：按暂停剩余时长恢复 endAtMs
        val resumeAt = pauseAt + 3 * 60_000L
        assertTrue(PomodoroStore.resume(context, nowMs = resumeAt))
        val firstFocusEnd = resumeAt + pausedRem
        assertEquals(firstFocusEnd, PomodoroStore.state(context).endAtMs)

        // 第1轮专注到点：自动连续进入休息段（起点锚定 firstFocusEnd，时长 10 分钟），并发通知、重排闹钟
        assertTrue(PomodoroStore.handleAlarm(context, nowMs = firstFocusEnd))
        val inRest = PomodoroStore.state(context)
        assertEquals(PomodoroStore.STATUS_RUNNING, inRest.status)
        assertEquals(PomodoroLogic.PHASE_REST, inRest.phase)
        assertEquals(1, inRest.completedFocusRounds)
        assertEquals(10, inRest.durationMinutes)
        assertEquals(firstFocusEnd + 10 * 60_000L, inRest.endAtMs)
        assertTrue(entriesByAction(ReminderScheduler.ACTION_POMODORO).any { it.triggerAt == inRest.endAtMs })
        assertTrue(notificationTitles().contains("专注完成 · 开始休息"))
        assertEquals(1, notificationTitles().count { it == "专注完成 · 开始休息" })

        // 手动跳过休息：立即进入第2轮专注（从现在算完整 40 分钟），手动操作不额外弹「时间到」通知
        val skipAt = firstFocusEnd + 4 * 60_000L
        assertTrue(PomodoroStore.skipCurrentSegment(context, nowMs = skipAt))
        val round2 = PomodoroStore.state(context)
        assertEquals(PomodoroLogic.PHASE_FOCUS, round2.phase)
        assertEquals(1, round2.completedFocusRounds)
        assertEquals(40, round2.durationMinutes)
        assertEquals(skipAt + 40 * 60_000L, round2.endAtMs)
        assertEquals(1, notificationTitles().count { it == "专注完成 · 开始休息" })

        // 暂停状态下跳过本段也可直接进入下一段 RUNNING
        assertTrue(PomodoroStore.pause(context, nowMs = skipAt + 5 * 60_000L))
        assertEquals(PomodoroStore.STATUS_PAUSED, PomodoroStore.state(context).status)
        val skip2At = skipAt + 7 * 60_000L
        assertTrue(PomodoroStore.skipCurrentSegment(context, nowMs = skip2At))
        val rest2 = PomodoroStore.state(context)
        assertEquals(PomodoroStore.STATUS_RUNNING, rest2.status)
        assertEquals(PomodoroLogic.PHASE_REST, rest2.phase)
        assertEquals(2, rest2.completedFocusRounds)
        assertEquals(skip2At + 10 * 60_000L, rest2.endAtMs)

        // 模拟关机跨过多个阶段（休息结束并跨入第3轮专注）：restoreAfterReboot 静默对齐时间轴且不补发任何过期通知
        val beforeNotif = notificationTitles().size
        val wakeAt = rest2.endAtMs + 15 * 60_000L // 休息10分钟结束进入第3轮专注40分钟，醒来后处于第3轮专注第5分钟
        PomodoroStore.restoreAfterReboot(context, nowMs = wakeAt)
        val afterWake = PomodoroStore.state(context)
        assertEquals(PomodoroStore.STATUS_RUNNING, afterWake.status)
        assertEquals(PomodoroLogic.PHASE_FOCUS, afterWake.phase)
        assertEquals(2, afterWake.completedFocusRounds)
        assertEquals(rest2.endAtMs + 40 * 60_000L, afterWake.endAtMs)
        assertEquals(beforeNotif, notificationTitles().size)
        assertTrue(entriesByAction(ReminderScheduler.ACTION_POMODORO).any { it.triggerAt == afterWake.endAtMs })

        // 关机跨过整组全部完成时刻：静默归位 IDLE，不补发通知，记录完成轮数与总专注分钟
        PomodoroStore.restoreAfterReboot(context, nowMs = afterWake.endAtMs + 60_000L)
        val doneSilent = PomodoroStore.state(context)
        assertEquals(PomodoroStore.STATUS_IDLE, doneSilent.status)
        assertEquals(beforeNotif, notificationTitles().size)
        assertTrue(entriesByAction(ReminderScheduler.ACTION_POMODORO).isEmpty())

        // 前台兜底到点推进并发一次通知，之后重复前台轮询与迟到广播都不重复发
        PomodoroStore.start(context, 25, 5, 2, nowMs = baseNow)
        val finishAt = baseNow + 25 * 60_000L
        assertTrue(PomodoroStore.advanceIfDueInForeground(context, nowMs = finishAt))
        assertFalse(PomodoroStore.advanceIfDueInForeground(context, nowMs = finishAt + 500L))
        assertFalse(PomodoroStore.handleAlarm(context, nowMs = finishAt + 1000L))
        assertEquals(1, notificationTitles().count { it == "专注完成 · 开始休息" })

        // 记忆上次自定义配置：未勾 restoreFactoryDefault 时 reset 保留 25/5/2 中的记忆，勾选后恢复出厂 25/5/4
        PomodoroStore.start(context, 50, 15, 6, nowMs = baseNow)
        PomodoroStore.reset(context, restoreFactoryDefault = false)
        val remembered = PomodoroStore.state(context)
        assertEquals(50, remembered.focusMinutes)
        assertEquals(15, remembered.restMinutes)
        assertEquals(6, remembered.totalRounds)
        PomodoroStore.reset(context, restoreFactoryDefault = true)
        val factory = PomodoroStore.state(context)
        assertEquals(25, factory.focusMinutes)
        assertEquals(5, factory.restMinutes)
        assertEquals(4, factory.totalRounds)
    }

    @Test
    fun pomodoroMultiRoundContinuousLoopEndToEnd() {
        val baseNow = 1_800_000_000_000L
        // 专注 10 分钟、休息 3 分钟、共 3 轮：时间轴 0-10专注1, 10-13休1, 13-23专注2, 23-26休2, 26-36专注3（36 分钟整组结束）
        PomodoroStore.start(context, 10, 3, 3, nowMs = baseNow)

        // 第 1 轮专注结束 → 休息 1
        assertTrue(PomodoroStore.handleAlarm(context, nowMs = baseNow + 10 * 60_000L))
        assertEquals(PomodoroLogic.PHASE_REST, PomodoroStore.state(context).phase)
        assertEquals(1, PomodoroStore.state(context).completedFocusRounds)
        assertSinglePomodoroNotification("专注完成 · 开始休息", "第 1 / 3 轮专注已完成，休息 3 分钟")

        // 休息 1 结束 → 第 2 轮专注
        assertTrue(PomodoroStore.handleAlarm(context, nowMs = baseNow + 13 * 60_000L))
        assertEquals(PomodoroLogic.PHASE_FOCUS, PomodoroStore.state(context).phase)
        assertEquals(1, PomodoroStore.state(context).completedFocusRounds)
        assertSinglePomodoroNotification("休息结束 · 开始专注", "开始第 2 / 3 轮专注（10 分钟）")

        // 第 2 轮专注结束 → 休息 2
        assertTrue(PomodoroStore.handleAlarm(context, nowMs = baseNow + 23 * 60_000L))
        assertEquals(PomodoroLogic.PHASE_REST, PomodoroStore.state(context).phase)
        assertEquals(2, PomodoroStore.state(context).completedFocusRounds)
        assertSinglePomodoroNotification("专注完成 · 开始休息", "第 2 / 3 轮专注已完成，休息 3 分钟")

        // 休息 2 结束 → 第 3 轮（最后一轮）专注
        assertTrue(PomodoroStore.handleAlarm(context, nowMs = baseNow + 26 * 60_000L))
        assertEquals(PomodoroLogic.PHASE_FOCUS, PomodoroStore.state(context).phase)
        assertEquals(2, PomodoroStore.state(context).completedFocusRounds)
        assertSinglePomodoroNotification("休息结束 · 开始专注", "开始第 3 / 3 轮专注（10 分钟）")

        // 最后一轮专注结束 → 整组直接结束（不再进入休息），发完成通知并取消闹钟
        assertTrue(PomodoroStore.handleAlarm(context, nowMs = baseNow + 36 * 60_000L))
        val fin = PomodoroStore.state(context)
        assertEquals(PomodoroStore.STATUS_IDLE, fin.status)
        assertEquals(3, fin.lastCompletedRounds)
        assertEquals(30, fin.lastCompletedFocusMin)
        assertSinglePomodoroNotification("番茄钟全部完成", "已完成全部 3 轮专注（共 30 分钟），休息一下吧")
        assertTrue(entriesByAction(ReminderScheduler.ACTION_POMODORO).isEmpty())

        // 结束时钟之后迟到的重复广播不再触发任何动作
        assertFalse(PomodoroStore.handleAlarm(context, nowMs = baseNow + 40 * 60_000L))
        assertEquals(PomodoroStore.STATUS_IDLE, PomodoroStore.state(context).status)
    }

    private fun assertSinglePomodoroNotification(title: String, text: String) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val list = shadowOf(nm).allNotifications
        assertEquals("同 ID 覆盖更新，番茄钟通知栏只保留最新 1 条", 1, list.size)
        assertEquals(title, list[0].extras.getString("android.title"))
        assertEquals(text, list[0].extras.getString("android.text"))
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
