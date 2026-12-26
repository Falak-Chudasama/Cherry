package com.cherry.app.ui.screens

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cherry.app.data.local.ReminderEntity
import com.cherry.app.reminders.ReminderParser
import com.cherry.app.reminders.ReminderScheduler
import com.cherry.app.ui.components.ReminderHighlightField
import com.cherry.app.ui.theme.HostGrotesk
import com.cherry.app.ui.theme.LocalCherryPalette
import com.cherry.app.ui.theme.Newsreader
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

@Composable
fun RemindersScreen(
    upcoming: List<ReminderEntity>,
    completed: List<ReminderEntity>,
    onCreateReminder: (String, Long?) -> Unit,
    onToggleComplete: (ReminderEntity, Boolean) -> Unit,
    onSnooze: (ReminderEntity, Long) -> Unit,
    onDelete: (ReminderEntity) -> Unit,
) {
    val p = LocalCherryPalette.current
    val context = LocalContext.current

    var input by remember { mutableStateOf("") }
    var dismissedMatch by remember { mutableStateOf(false) }
    var manualOverrideMs by remember { mutableStateOf<Long?>(null) }

    val parsed = remember(input) { ReminderParser.parse(input) }
    val manualLabel = remember(manualOverrideMs) {
        manualOverrideMs?.let { ReminderParser.formatDisplayLabel(it) }
    }
    val canExactAlarm = remember { ReminderScheduler.canScheduleExactAlarms(context) }

    val submit: () -> Unit = {
        val trimmed = input.trim()
        if (trimmed.isNotEmpty()) {
            val override = manualOverrideMs ?: if (dismissedMatch) null else parsed.triggerAtMs
            onCreateReminder(trimmed, override)
            input = ""
            dismissedMatch = false
            manualOverrideMs = null
        }
    }

    val openManualPicker: () -> Unit = {
        val initial = ZonedDateTime.ofInstant(
            Instant.ofEpochMilli(manualOverrideMs ?: parsed.triggerAtMs ?: System.currentTimeMillis()),
            ReminderParser.ZONE,
        )
        DatePickerDialog(
            context,
            { _, year, month, day ->
                TimePickerDialog(
                    context,
                    { _, hour, minute ->
                        val chosen = ZonedDateTime.of(
                            LocalDate.of(year, month + 1, day),
                            LocalTime.of(hour, minute),
                            ReminderParser.ZONE,
                        )
                        manualOverrideMs = chosen.toInstant().toEpochMilli()
                    },
                    initial.hour,
                    initial.minute,
                    false, // 12-hour AM/PM picker
                ).show()
            },
            initial.year,
            initial.monthValue - 1,
            initial.dayOfMonth,
        ).show()
    }

    val nowMs = System.currentTimeMillis()
    val overdue = remember(upcoming, nowMs) { upcoming.filter { it.triggerAtMs <= nowMs } }
    val future = remember(upcoming, nowMs) { upcoming.filter { it.triggerAtMs > nowMs } }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Reminders",
                    fontFamily = Newsreader,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Medium,
                    color = p.textPrimary,
                )
                Text(
                    text = "On this phone only",
                    fontFamily = HostGrotesk,
                    fontSize = 12.5.sp,
                    color = p.textMuted,
                )
            }
        }

        if (!canExactAlarm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            item {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = p.warningSoft,
                    border = BorderStroke(1.dp, p.warning.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                                        data = Uri.parse("package:${context.packageName}")
                                    }
                                )
                            }
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Enable exact alarms for on-time alerts",
                            fontFamily = HostGrotesk,
                            fontSize = 12.5.sp,
                            color = p.warning,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "Open",
                            fontFamily = HostGrotesk,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = p.warning,
                        )
                    }
                }
            }
        }

        // Smart Natural-Language Capture
        item {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = p.surface,
                border = BorderStroke(1.dp, p.borderStrong),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ReminderHighlightField(
                        value = input,
                        onValueChange = {
                            input = it
                            dismissedMatch = false
                            manualOverrideMs = null
                        },
                        parsed = parsed,
                        dismissedMatch = dismissedMatch,
                        onDismissMatch = {
                            dismissedMatch = true
                            manualOverrideMs = null
                        },
                        onChipClick = openManualPicker,
                        onSubmit = submit,
                        overrideChipLabel = manualLabel,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Pick time",
                            fontFamily = HostGrotesk,
                            fontSize = 12.5.sp,
                            color = p.textSecondary,
                            modifier = Modifier.clickable(onClick = openManualPicker),
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (input.isNotBlank()) p.accent else p.pillBg)
                                .clickable(enabled = input.isNotBlank(), onClick = submit)
                                .padding(horizontal = 14.dp, vertical = 7.dp),
                        ) {
                            Text(
                                text = "Remind",
                                fontFamily = HostGrotesk,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (input.isNotBlank()) Color.White else p.textMuted,
                            )
                        }
                    }
                }
            }
        }

        if (overdue.isNotEmpty()) {
            item {
                Text("Overdue", fontFamily = HostGrotesk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.accent)
            }
            items(overdue, key = { it.reminderId }) { item ->
                ReminderRow(
                    reminder = item,
                    isOverdue = true,
                    onDone = { onToggleComplete(item, true) },
                    onSnooze = { onSnooze(item, 15) },
                    onDelete = { onDelete(item) },
                )
            }
        }

        if (future.isNotEmpty()) {
            item {
                Text("Upcoming", fontFamily = HostGrotesk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.textSecondary)
            }
            items(future, key = { it.reminderId }) { item ->
                ReminderRow(
                    reminder = item,
                    isOverdue = false,
                    onDone = { onToggleComplete(item, true) },
                    onSnooze = { onSnooze(item, 60) },
                    onDelete = { onDelete(item) },
                )
            }
        }

        if (overdue.isEmpty() && future.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "No active reminders",
                        fontFamily = HostGrotesk,
                        fontSize = 13.5.sp,
                        color = p.textMuted,
                    )
                }
            }
        }

        if (completed.isNotEmpty()) {
            item {
                Spacer(Modifier.height(4.dp))
                Text("Done", fontFamily = HostGrotesk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.textMuted)
            }
            items(completed.take(15), key = { it.reminderId }) { item ->
                ReminderRow(
                    reminder = item,
                    isOverdue = false,
                    onDone = { onToggleComplete(item, false) },
                    onSnooze = {},
                    onDelete = { onDelete(item) },
                )
            }
        }
    }
}

@Composable
private fun ReminderRow(
    reminder: ReminderEntity,
    isOverdue: Boolean,
    onDone: () -> Unit,
    onSnooze: () -> Unit,
    onDelete: () -> Unit,
) {
    val p = LocalCherryPalette.current
    val timeLabel = remember(reminder.triggerAtMs) {
        ReminderParser.formatDisplayLabel(reminder.triggerAtMs)
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = p.surface,
        border = BorderStroke(1.dp, if (isOverdue) p.accent.copy(alpha = 0.28f) else p.border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(if (reminder.isCompleted) p.positiveSoft else Color.Transparent)
                    .border(1.4.dp, if (reminder.isCompleted) p.positive else p.borderStrong, CircleShape)
                    .clickable(onClick = onDone),
                contentAlignment = Alignment.Center,
            ) {
                if (reminder.isCompleted) {
                    Icon(Icons.Rounded.Check, null, tint = p.positive, modifier = Modifier.size(13.dp))
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = reminder.title,
                    fontFamily = HostGrotesk,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (reminder.isCompleted) p.textMuted else p.textPrimary,
                    textDecoration = if (reminder.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        Icons.Rounded.Alarm,
                        null,
                        tint = if (isOverdue && !reminder.isCompleted) p.accent else p.textMuted,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = timeLabel,
                        fontFamily = HostGrotesk,
                        fontSize = 11.5.sp,
                        color = if (isOverdue && !reminder.isCompleted) p.accent else p.textMuted,
                    )
                }
            }
            if (!reminder.isCompleted) {
                Icon(
                    Icons.Rounded.Snooze,
                    "Snooze",
                    tint = p.textMuted,
                    modifier = Modifier
                        .size(18.dp)
                        .clickable(onClick = onSnooze),
                )
            }
            Icon(
                Icons.Rounded.DeleteOutline,
                "Delete",
                tint = p.textMuted,
                modifier = Modifier
                    .size(18.dp)
                    .clickable(onClick = onDelete),
            )
        }
    }
}
