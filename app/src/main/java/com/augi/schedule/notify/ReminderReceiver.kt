package com.augi.schedule.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** 接收系统 AlarmManager 到点广播，立即发本地系统通知。 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val ctx = context.applicationContext
        NotificationHelper.createChannels(ctx)

        when (intent.action) {
            ReminderScheduler.ACTION_POMODORO -> {
                val finishedMin = PomodoroStore.handleAlarm(ctx)
                if (finishedMin != null) {
                    NotificationHelper.show(
                        ctx,
                        NotificationHelper.CHANNEL_POMODORO,
                        2001,
                        "番茄钟时间到",
                        "本次 $finishedMin 分钟专注已完成，休息一下吧",
                        openTab = 1,
                        openPomodoro = true
                    )
                }
            }

            ReminderScheduler.ACTION_EVENT -> {
                val title = intent.getStringExtra(ReminderScheduler.EXTRA_TITLE) ?: "日程提醒"
                val body = intent.getStringExtra(ReminderScheduler.EXTRA_BODY) ?: ""
                val notifyId = intent.getIntExtra(ReminderScheduler.EXTRA_NOTIFY_ID, 1001)
                NotificationHelper.show(
                    ctx, NotificationHelper.CHANNEL_SCHEDULE_TODO, notifyId, title, body, openTab = 1
                )
            }

            ReminderScheduler.ACTION_TODO -> {
                val title = intent.getStringExtra(ReminderScheduler.EXTRA_TITLE) ?: "待办提醒"
                val body = intent.getStringExtra(ReminderScheduler.EXTRA_BODY) ?: ""
                val notifyId = intent.getIntExtra(ReminderScheduler.EXTRA_NOTIFY_ID, 2001)
                NotificationHelper.show(
                    ctx, NotificationHelper.CHANNEL_SCHEDULE_TODO, notifyId, title, body, openTab = 2
                )
            }

            ReminderScheduler.ACTION_SECTION -> {
                val title = intent.getStringExtra(ReminderScheduler.EXTRA_TITLE) ?: "上下课提醒"
                val body = intent.getStringExtra(ReminderScheduler.EXTRA_BODY) ?: ""
                val notifyId = intent.getIntExtra(ReminderScheduler.EXTRA_NOTIFY_ID, 4001)
                NotificationHelper.show(
                    ctx, NotificationHelper.CHANNEL_CLASS, notifyId, title, body, openTab = 0
                )
                // 滚动续航：触发后立刻把未来 48 小时的小节提醒窗口往后推进一步，避免长期未打开 App 时断档
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        ReminderScheduler.syncSectionReminders(ctx)
                    } catch (_: Exception) {
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }
}
