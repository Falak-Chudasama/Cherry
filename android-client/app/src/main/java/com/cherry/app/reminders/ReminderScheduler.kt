package com.cherry.app.reminders

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import com.cherry.app.R
import com.cherry.app.data.local.ReminderEntity

object ReminderScheduler {
    const val CHANNEL_REMINDERS = "cherry_reminders_v2"
    const val CHANNEL_SYNC = "cherry_sync"
    const val CHANNEL_DAILY_DIGEST = "cherry_daily_digest_v2"

    const val EXTRA_REMINDER_ID = "extra_reminder_id"
    const val EXTRA_TITLE = "extra_title"
    const val EXTRA_TRIGGER_MS = "extra_trigger_ms"
    const val EXTRA_ACTION = "extra_action"
    const val EXTRA_IS_TASK = "extra_is_task"

    const val ACTION_DONE = "com.cherry.app.REMINDER_DONE"
    const val ACTION_SNOOZE_15M = "com.cherry.app.REMINDER_SNOOZE_15M"
    const val ACTION_SNOOZE_1H = "com.cherry.app.REMINDER_SNOOZE_1H"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        // Remove legacy v1 channels so users don't see duplicates after the bell chime upgrade
        runCatching { nm.deleteNotificationChannel("cherry_reminders") }
        runCatching { nm.deleteNotificationChannel("cherry_daily_digest") }

        val bellUri = Uri.parse("android.resource://${context.packageName}/${R.raw.sfx_notification}")
        val bellAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val reminderChannel = NotificationChannel(
            CHANNEL_REMINDERS,
            "Reminders",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Phone-only scheduled reminders"
            enableVibration(true)
            setShowBadge(true)
            setSound(bellUri, bellAttrs)
        }
        val syncChannel = NotificationChannel(
            CHANNEL_SYNC,
            "Sync status",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Background sync with Cherry laptop"
            setShowBadge(false)
        }
        val digestChannel = NotificationChannel(
            CHANNEL_DAILY_DIGEST,
            "Evening task check-in",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "9:00 PM summary of remaining tasks for today"
            enableVibration(true)
            setShowBadge(true)
            setSound(bellUri, bellAttrs)
        }
        nm.createNotificationChannel(reminderChannel)
        nm.createNotificationChannel(syncChannel)
        nm.createNotificationChannel(digestChannel)
    }

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return am.canScheduleExactAlarms()
    }

    fun schedule(context: Context, reminder: ReminderEntity) {
        if (reminder.isCompleted) {
            cancel(context, reminder.reminderId)
            return
        }
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = alarmPendingIntent(context, reminder.reminderId, reminder.title, reminder.triggerAtMs)
        val triggerAt = maxOf(reminder.triggerAtMs, System.currentTimeMillis() + 1_000L)

        try {
            if (canScheduleExactAlarms(context)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        }
    }

    fun cancel(context: Context, reminderId: String) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = alarmPendingIntent(context, reminderId, "", 0L, isTask = false)
        am.cancel(pi)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(requestCodeFor(reminderId))
    }

    fun scheduleTask(context: Context, taskId: String, title: String, triggerAtMs: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = alarmPendingIntent(context, taskId, title, triggerAtMs, isTask = true)
        val triggerAt = maxOf(triggerAtMs, System.currentTimeMillis() + 1_000L)
        try {
            if (canScheduleExactAlarms(context)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        }
    }

    fun cancelTask(context: Context, taskId: String) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = alarmPendingIntent(context, taskId, "", 0L, isTask = true)
        am.cancel(pi)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(requestCodeFor("task:$taskId"))
    }

    fun requestCodeFor(id: String): Int = id.hashCode() and 0x7FFFFFFF

    private fun alarmPendingIntent(
        context: Context,
        reminderId: String,
        title: String,
        triggerAtMs: Long,
        isTask: Boolean = false,
    ): PendingIntent {
        val key = if (isTask) "task:$reminderId" else reminderId
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            putExtra(EXTRA_REMINDER_ID, reminderId)
            putExtra(EXTRA_TITLE, title)
            putExtra(EXTRA_TRIGGER_MS, triggerAtMs)
            putExtra(EXTRA_IS_TASK, isTask)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCodeFor(key),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
