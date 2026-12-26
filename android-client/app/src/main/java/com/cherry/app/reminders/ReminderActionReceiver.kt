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
        val reminderId = intent.getStringExtra(ReminderScheduler.EXTRA_REMINDER_ID) ?: return
        val action = intent.action ?: intent.getStringExtra(ReminderScheduler.EXTRA_ACTION) ?: return

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(ReminderScheduler.requestCodeFor(reminderId))

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val graph = (context.applicationContext as? CherryApp)?.graph ?: return@launch
                val existing = graph.db.reminderDao().getById(reminderId) ?: return@launch
                val now = System.currentTimeMillis()
                when (action) {
                    ReminderScheduler.ACTION_DONE -> {
                        graph.db.reminderDao().setCompleted(reminderId, true, now)
                        ReminderScheduler.cancel(context, reminderId)
                    }
                    ReminderScheduler.ACTION_SNOOZE_15M -> {
                        val nextMs = now + 15L * 60_000L
                        graph.db.reminderDao().snooze(reminderId, nextMs, existing.triggerAtMs, now)
                        ReminderScheduler.schedule(context, existing.copy(triggerAtMs = nextMs))
                    }
                    ReminderScheduler.ACTION_SNOOZE_1H -> {
                        val nextMs = now + 60L * 60_000L
                        graph.db.reminderDao().snooze(reminderId, nextMs, existing.triggerAtMs, now)
                        ReminderScheduler.schedule(context, existing.copy(triggerAtMs = nextMs))
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
