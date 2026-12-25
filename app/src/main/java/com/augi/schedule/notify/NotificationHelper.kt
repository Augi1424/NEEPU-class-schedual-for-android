package com.augi.schedule.notify

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.augi.schedule.MainActivity
import com.augi.schedule.R

/** 本地系统通知工具：渠道创建、权限检查与通知发送（全程本地，不联网）。 */
object NotificationHelper {
    const val CHANNEL_POMODORO = "pomodoro_timer"
    const val CHANNEL_SCHEDULE_TODO = "schedule_todo_remind"
    const val CHANNEL_CLASS = "section_class_remind"

    const val EXTRA_OPEN_TAB = "open_tab"
    const val EXTRA_OPEN_POMODORO = "open_pomodoro"
    const val EXTRA_OPEN_PLAN_SUB_TAB = "open_plan_sub_tab"

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channels = listOf(
            NotificationChannel(CHANNEL_POMODORO, "番茄钟提醒", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "循环番茄钟专注结束、休息结束及整组完成时提醒"
                enableVibration(true)
                setShowBadge(true)
            },
            NotificationChannel(CHANNEL_SCHEDULE_TODO, "日程与待办提醒", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "你设置了具体日期时间和提前提醒时间的日程、待办通知"
                enableVibration(true)
                setShowBadge(true)
            },
            NotificationChannel(CHANNEL_CLASS, "上下课提醒", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "所选小节在当天有课时，按你设定的提前时间提醒上课或下课"
                enableVibration(true)
                setShowBadge(true)
            }
        )
        for (c in channels) {
            c.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            nm.createNotificationChannel(c)
        }
    }

    fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33) {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) return true
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return try { am.canScheduleExactAlarms() } catch (_: Exception) { false }
    }

    fun show(
        context: Context,
        channelId: String,
        notificationId: Int,
        title: String,
        text: String,
        openTab: Int = 0,
        openPomodoro: Boolean = false,
        planSubTab: Int? = null
    ): Boolean {
        if (!canPostNotifications(context)) return false
        NotificationHelper.createChannels(context)

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_TAB, openTab)
            putExtra(EXTRA_OPEN_POMODORO, openPomodoro)
            if (planSubTab != null) putExtra(EXTRA_OPEN_PLAN_SUB_TAB, planSubTab)
        }
        val pi = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(pi)
            .setWhen(System.currentTimeMillis())
            .build()

        return try {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }
}
