package com.cherry.app.reminders

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class TaskAlarm(
    val taskId: String,
    val title: String,
    val triggerAtMs: Long,
)

/**
 * Local phone-only storage for task reminder timings (zero Room migration, zero server drift).
 * Uses AlarmManager via ReminderScheduler so notifications fire identically to Reminders.
 */
object TaskAlarmStore {
    private const val PREFS_NAME = "cherry_task_alarms"
    private const val KEY_ALARMS = "alarms_json"

    @Volatile
    private var initialized = false
    private val _alarms = MutableStateFlow<Map<String, TaskAlarm>>(emptyMap())
    val alarms: StateFlow<Map<String, TaskAlarm>> = _alarms.asStateFlow()

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val raw = context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_ALARMS, "[]") ?: "[]"
            _alarms.value = decode(raw)
            initialized = true
        }
    }

    fun get(context: Context, taskId: String): TaskAlarm? {
        init(context)
        return _alarms.value[taskId]
    }

    fun getFuturePending(context: Context, nowMs: Long): List<TaskAlarm> {
        init(context)
        return _alarms.value.values.filter { it.triggerAtMs > nowMs }
    }

    fun setAndSchedule(context: Context, taskId: String, title: String, triggerAtMs: Long) {
        init(context)
        val entry = TaskAlarm(taskId = taskId, title = title, triggerAtMs = triggerAtMs)
        val next = _alarms.value.toMutableMap().apply { put(taskId, entry) }
        save(context, next)
        ReminderScheduler.scheduleTask(context, taskId, title, triggerAtMs)
    }

    fun removeAndCancel(context: Context, taskId: String) {
        init(context)
        val had = _alarms.value.containsKey(taskId)
        if (had) {
            val next = _alarms.value.toMutableMap().apply { remove(taskId) }
            save(context, next)
        }
        ReminderScheduler.cancelTask(context, taskId)
    }

    private fun save(context: Context, map: Map<String, TaskAlarm>) {
        val arr = JSONArray()
        map.values.forEach { a ->
            arr.put(
                JSONObject().apply {
                    put("taskId", a.taskId)
                    put("title", a.title)
                    put("triggerAtMs", a.triggerAtMs)
                }
            )
        }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ALARMS, arr.toString())
            .apply()
        _alarms.value = map
    }

    private fun decode(raw: String): Map<String, TaskAlarm> {
        val map = LinkedHashMap<String, TaskAlarm>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("taskId")
                val title = obj.optString("title")
                val trigger = obj.optLong("triggerAtMs", 0L)
                if (id.isNotBlank() && trigger > 0L) {
                    map[id] = TaskAlarm(id, title, trigger)
                }
            }
        }
        return map
    }
}
