package com.cherry.app.reminders

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.cherry.app.CherryApp
import com.cherry.app.MainActivity
import com.cherry.app.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val itemId = intent.getStringExtra(ReminderScheduler.EXTRA_REMINDER_ID) ?: return
        val title = intent.getStringExtra(ReminderScheduler.EXTRA_TITLE) ?: "Reminder"
        val triggerMs = intent.getLongExtra(ReminderScheduler.EXTRA_TRIGGER_MS, System.currentTimeMillis())
        val isTask = intent.getBooleanExtra(ReminderScheduler.EXTRA_IS_TASK, false)

        ReminderScheduler.ensureChannels(context)

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as? CherryApp
                val displayTitle: String
                if (isTask) {
                    val task = app?.graph?.db?.taskDao()?.getById(itemId)
                    if (task != null && (task.deletedAt != null || task.status == "Done")) {
                        TaskAlarmStore.removeAndCancel(context, itemId)
                        return@launch
                    }
                    displayTitle = task?.title ?: title
                } else {
                    val entity = app?.graph?.db?.reminderDao()?.getById(itemId)
                    if (entity != null && entity.isCompleted) {
                        return@launch
                    }
                    displayTitle = entity?.title ?: title
                }
                val timeLabel = ReminderParser.formatTime12h(
                    java.time.Instant.ofEpochMilli(triggerMs).atZone(ReminderParser.ZONE).toLocalTime()
                )
                showNotification(context, itemId, displayTitle, timeLabel, isTask)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun showNotification(
        context: Context,
        itemId: String,
        title: String,
        timeLabel: String,
        isTask: Boolean,
    ) {
        val hasPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU && !hasPermission) {
            return
        }

        val code = ReminderScheduler.requestCodeFor(if (isTask) "task:$itemId" else itemId)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("navigate_to", if (isTask) "today" else "reminders")
        }
        val openPi = PendingIntent.getActivity(
            context,
            code,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val donePi = actionPendingIntent(context, code + 1, itemId, ReminderScheduler.ACTION_DONE, isTask)
        val snooze15Pi = actionPendingIntent(context, code + 2, itemId, ReminderScheduler.ACTION_SNOOZE_15M, isTask)
        val snooze1hPi = actionPendingIntent(context, code + 3, itemId, ReminderScheduler.ACTION_SNOOZE_1H, isTask)

        val notification = NotificationCompat.Builder(context, ReminderScheduler.CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.ic_tile_remind)
            .setColor(0xFFFF5252.toInt())
            .setContentTitle(title)
            .setContentText(if (isTask) "Task · $timeLabel" else "Reminder · $timeLabel")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(openPi)
            .addAction(0, "Done", donePi)
            .addAction(0, "15m", snooze15Pi)
            .addAction(0, "1h", snooze1hPi)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(code, notification)
        }
    }

    private fun actionPendingIntent(
        context: Context,
        reqCode: Int,
        itemId: String,
        action: String,
        isTask: Boolean,
    ): PendingIntent {
        val intent = Intent(context, ReminderActionReceiver::class.java).apply {
            this.action = action
            putExtra(ReminderScheduler.EXTRA_REMINDER_ID, itemId)
            putExtra(ReminderScheduler.EXTRA_ACTION, action)
            putExtra(ReminderScheduler.EXTRA_IS_TASK, isTask)
        }
        return PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
