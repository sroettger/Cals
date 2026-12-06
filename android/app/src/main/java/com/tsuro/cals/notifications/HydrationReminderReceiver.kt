package com.tsuro.cals.notifications

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.tsuro.cals.CalsApp
import com.tsuro.cals.MainActivity
import com.tsuro.cals.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDate

class HydrationReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val app = context.applicationContext as? CalsApp ?: return

        when (action) {
            HydrationReminderScheduler.ACTION_SHOW_REMINDER -> {
                val pendingResult = goAsync()
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    try {
                        val uid = app.container.sessionStore.session.value?.userId ?: return@launch
                        val profile = app.container.repository.getProfileOnce(uid) ?: return@launch
                        if (!profile.eveningReminderEnabled) return@launch
                        val todayKey = LocalDate.now().toString()
                        val checkin = app.container.repository.getCheckinOnce(uid, todayKey)
                        if (checkin?.hydrationStatus != null) return@launch
                        postNotification(context)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
            HydrationReminderScheduler.ACTION_RECORD_HYDRATION -> {
                val status = intent.getStringExtra(HydrationReminderScheduler.EXTRA_HYDRATION_STATUS) ?: return
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                nm?.cancel(HydrationReminderScheduler.NOTIFICATION_ID)

                val pendingResult = goAsync()
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    try {
                        app.container.repository.setHydrationStatus(LocalDate.now(), status)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }

    private fun postNotification(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        HydrationReminderScheduler.ensureChannel(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPending = PendingIntent.getActivity(
            context,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notif = NotificationCompat.Builder(context, HydrationReminderScheduler.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_cals)
            .setContentTitle("Did you drink enough today?")
            .setContentText("Quick check-in to keep hydration & recovery calibrated.")
            .setContentIntent(contentPending)
            .setAutoCancel(true)
            .addAction(0, "Low", actionPending(context, 1, "low"))
            .addAction(0, "Enough", actionPending(context, 2, "enough"))
            .addAction(0, "Plenty", actionPending(context, 3, "plenty"))
            .build()

        nm.notify(HydrationReminderScheduler.NOTIFICATION_ID, notif)
    }

    private fun actionPending(context: Context, reqCode: Int, statusValue: String): PendingIntent {
        val i = Intent(context, HydrationReminderReceiver::class.java).apply {
            action = HydrationReminderScheduler.ACTION_RECORD_HYDRATION
            putExtra(HydrationReminderScheduler.EXTRA_HYDRATION_STATUS, statusValue)
        }
        return PendingIntent.getBroadcast(
            context,
            4200 + reqCode,
            i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
