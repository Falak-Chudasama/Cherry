package com.cherry.app.reminders

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.cherry.app.CherryApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ReminderActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val itemId = intent.getStringExtra(ReminderScheduler.EXTRA_REMINDER_ID) ?: return
        val action = intent.action ?: intent.getStringExtra(ReminderScheduler.EXTRA_ACTION) ?: return
        val isTask = intent.getBooleanExtra(ReminderScheduler.EXTRA_IS_TASK, false)

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(ReminderScheduler.requestCodeFor(if (isTask) "task:$itemId" else itemId))

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val graph = (context.applicationContext as? CherryApp)?.graph ?: return@launch
                val now = System.currentTimeMillis()
                if (isTask) {
                    val existing = graph.db.taskDao().getById(itemId)
                    when (action) {
                        ReminderScheduler.ACTION_DONE -> {
                            TaskAlarmStore.removeAndCancel(context, itemId)
                            if (existing != null && existing.deletedAt == null) {
                                graph.repository.setTaskStatus(itemId, "Done")
                            }
                        }
                        ReminderScheduler.ACTION_SNOOZE_15M -> {
                            val title = existing?.title ?: TaskAlarmStore.get(context, itemId)?.title ?: "Task"
                            TaskAlarmStore.setAndSchedule(context, itemId, title, now + 15L * 60_000L)
                        }
                        ReminderScheduler.ACTION_SNOOZE_1H -> {
                            val title = existing?.title ?: TaskAlarmStore.get(context, itemId)?.title ?: "Task"
                            TaskAlarmStore.setAndSchedule(context, itemId, title, now + 60L * 60_000L)
                        }
                    }
                    return@launch
                }

                val existing = graph.db.reminderDao().getById(itemId) ?: return@launch
                when (action) {
                    ReminderScheduler.ACTION_DONE -> {
                        graph.db.reminderDao().setCompleted(itemId, true, now)
                        ReminderScheduler.cancel(context, itemId)
                    }
                    ReminderScheduler.ACTION_SNOOZE_15M -> {
                        val nextMs = now + 15L * 60_000L
                        graph.db.reminderDao().snooze(itemId, nextMs, existing.triggerAtMs, now)
                        ReminderScheduler.schedule(context, existing.copy(triggerAtMs = nextMs))
                    }
                    ReminderScheduler.ACTION_SNOOZE_1H -> {
                        val nextMs = now + 60L * 60_000L
                        graph.db.reminderDao().snooze(itemId, nextMs, existing.triggerAtMs, now)
                        ReminderScheduler.schedule(context, existing.copy(triggerAtMs = nextMs))
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
