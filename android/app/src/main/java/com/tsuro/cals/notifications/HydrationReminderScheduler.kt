package com.tsuro.cals.notifications

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Schedules or cancels the opt-in daily 20:30 hydration check-in notification.
 * Off by default per design; uses inexact repeating alarm so no SCHEDULE_EXACT_ALARM permission is needed.
 */
object HydrationReminderScheduler {
    const val CHANNEL_ID = "cals_evening_hydration"
    const val NOTIFICATION_ID = 4201
    const val ACTION_SHOW_REMINDER = "com.tsuro.cals.action.SHOW_HYDRATION_REMINDER"
    const val ACTION_RECORD_HYDRATION = "com.tsuro.cals.action.RECORD_HYDRATION"
    const val EXTRA_HYDRATION_STATUS = "hydration_status"

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val ch = NotificationChannel(
            CHANNEL_ID,
            "Evening Hydration Check-In",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Optional evening one-tap check-in: Did you drink enough today?"
        }
        nm.createNotificationChannel(ch)
    }

    fun syncSchedule(context: Context, enabled: Boolean) {
        val appCtx = context.applicationContext
        val am = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pending = reminderPendingIntent(appCtx)
        am.cancel(pending)
        if (!enabled) return

        ensureChannel(appCtx)
        val now = LocalDateTime.now()
        var firstFire = now.withHour(20).withMinute(30).withSecond(0).withNano(0)
        if (!firstFire.isAfter(now)) {
            firstFire = firstFire.plusDays(1)
        }
        val triggerMs = firstFire.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        am.setInexactRepeating(
            AlarmManager.RTC_WAKEUP,
            triggerMs,
            AlarmManager.INTERVAL_DAY,
            pending,
        )
    }

    private fun reminderPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, HydrationReminderReceiver::class.java).apply {
            action = ACTION_SHOW_REMINDER
        }
        return PendingIntent.getBroadcast(
            context,
            2030,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
