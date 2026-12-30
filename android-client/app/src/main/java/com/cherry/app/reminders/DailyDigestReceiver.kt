package com.cherry.app.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.cherry.app.CherryApp
import com.cherry.app.MainActivity
import com.cherry.app.R
import com.cherry.app.data.local.TaskEntity
import com.cherry.app.domain.CherryCalendar
import com.cherry.app.domain.LocalRatingEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

object DailyDigestScheduler {
    const val DIGEST_HOUR = 21 // 9:00 PM local time
    const val DIGEST_MINUTE = 0
    private const val REQUEST_CODE = 21_000_009
    private const val NOTIF_ID = 21_000_010

    fun computeNextTriggerMs(nowZdt: ZonedDateTime = ZonedDateTime.now(CherryCalendar.ZONE)): Long {
        val todayAtNine = nowZdt.toLocalDate()
            .atTime(LocalTime.of(DIGEST_HOUR, DIGEST_MINUTE))
            .atZone(CherryCalendar.ZONE)
        // Always schedule for tomorrow if we're already at or past 9:00 PM today
        val target = if (!todayAtNine.isAfter(nowZdt)) {
            todayAtNine.plusDays(1)
        } else {
            todayAtNine
        }
        return target.toInstant().toEpochMilli()
    }

    fun scheduleNext(context: Context, nowZdt: ZonedDateTime = ZonedDateTime.now(CherryCalendar.ZONE)) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = digestPendingIntent(context)
        val triggerAt = computeNextTriggerMs(nowZdt)
        try {
            if (ReminderScheduler.canScheduleExactAlarms(context)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        }
    }

    fun buildDigestCopy(
        pendingTasks: List<TaskEntity>,
    ): Pair<String, String>? {
        if (pendingTasks.isEmpty()) return null
        val count = pendingTasks.size
        val title = if (count == 1) "1 task left today" else "$count tasks left today"
        val mustCount = pendingTasks.count { it.tier.equals("Must Do", ignoreCase = true) }
        val shouldCount = pendingTasks.count { it.tier.equals("Should Do", ignoreCase = true) }
        val routineCount = pendingTasks.count { it.tier.equals("Routine", ignoreCase = true) }
        val parts = buildList {
            if (mustCount > 0) add("$mustCount Must Do")
            if (shouldCount > 0) add("$shouldCount Should Do")
            if (routineCount > 0) add("$routineCount Routine")
        }
        val body = if (parts.isNotEmpty()) {
            parts.joinToString(" · ")
        } else {
            "Open Cherry to wrap up before midnight."
        }
        return title to body
    }

    fun notificationId(): Int = NOTIF_ID

    private fun digestPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, DailyDigestReceiver::class.java)
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

/**
 * Fires daily at 9:00 PM local time (Asia/Kolkata).
 * Posts a notification ONLY if the user still has unfinished tasks scheduled for today,
 * and always reschedules itself for tomorrow's 9:00 PM.
 */
class DailyDigestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Reschedule tomorrow's 9:00 PM alarm immediately (with +1 min guard against sub-second early wakes)
        val guardNow = ZonedDateTime.now(CherryCalendar.ZONE).plusMinutes(1)
        DailyDigestScheduler.scheduleNext(context, guardNow)

        ReminderScheduler.ensureChannels(context)

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as? CherryApp ?: return@launch
                val today: LocalDate = CherryCalendar.todayLocal()
                val todayStr = CherryCalendar.formatDate(today)
                val (_, currentPid) = CherryCalendar.getPeriodForDay(today)
                val meta = CherryCalendar.parsePeriodMeta(currentPid)
                val dayNum = CherryCalendar.getDayNumberInPeriod(today)

                val tasks = app.graph.db.taskDao().getByPeriod(currentPid)
                val remaining = tasks.filter { t ->
                    t.deletedAt == null &&
                        LocalRatingEngine.isScheduledOnDay(t, dayNum, meta.totalDays) &&
                        LocalRatingEngine.getEffectiveStatus(t, todayStr) != "Done"
                }

                val (title, body) = DailyDigestScheduler.buildDigestCopy(remaining) ?: return@launch
                showDigestNotification(context, title, body)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun showDigestNotification(context: Context, title: String, body: String) {
        val hasPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasPermission) {
            return
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("navigate_to", "today")
        }
        val openPi = PendingIntent.getActivity(
            context,
            DailyDigestScheduler.notificationId(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, ReminderScheduler.CHANNEL_DAILY_DIGEST)
            .setSmallIcon(R.drawable.ic_tile_task)
            .setColor(0xFFFF5252.toInt())
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(openPi)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(DailyDigestScheduler.notificationId(), notification)
        }
    }
}
