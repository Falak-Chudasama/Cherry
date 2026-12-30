package com.cherry.app.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.cherry.app.CherryApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (
            action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_TIME_CHANGED &&
            action != Intent.ACTION_TIMEZONE_CHANGED &&
            action != "android.intent.action.QUICKBOOT_POWERON" &&
            action != "com.samsung.intent.action.BOOT_COMPLETED"
        ) {
            return
        }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val graph = (context.applicationContext as? CherryApp)?.graph ?: return@launch
                graph.repository.purgeExpiredPeriodReminders()
                val now = System.currentTimeMillis()
                val pending = graph.db.reminderDao().getFuturePending(now)
                pending.forEach { ReminderScheduler.schedule(context, it) }
                TaskAlarmStore.getFuturePending(context, now).forEach { a ->
                    ReminderScheduler.scheduleTask(context, a.taskId, a.title, a.triggerAtMs)
                }
                DailyDigestScheduler.scheduleNext(context)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
