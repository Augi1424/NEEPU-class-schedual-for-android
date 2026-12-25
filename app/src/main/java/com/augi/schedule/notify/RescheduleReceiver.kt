package com.augi.schedule.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 系统状态变化后的提醒恢复器：
 * - BOOT_COMPLETED：手机重启后 AlarmManager 闹钟会清空，重启后自动重排；
 * - MY_PACKAGE_REPLACED：覆盖安装新版 APK 后系统会清掉旧闹钟，自动恢复（非常重要）；
 * - TIME_SET / TIMEZONE_CHANGED：用户手动改时间或跨时区后按新时间重算。
 */
class RescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val allowed = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED
        )
        if (action !in allowed) return

        val ctx = context.applicationContext
        NotificationHelper.createChannels(ctx)
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                ReminderScheduler.syncAllReminders(ctx)
            } catch (_: Exception) {
            } finally {
                pendingResult.finish()
            }
        }
    }
}
