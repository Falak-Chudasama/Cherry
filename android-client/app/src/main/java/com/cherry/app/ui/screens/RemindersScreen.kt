package com.cherry.app.ui.screens

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cherry.app.data.local.ReminderEntity
import com.cherry.app.reminders.ReminderParser
import com.cherry.app.reminders.ReminderScheduler
import com.cherry.app.ui.components.ReminderHighlightField
import com.cherry.app.ui.theme.LocalCherryPalette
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
                    false,
                ).show()
            },
            initial.year,
            initial.monthValue - 1,
            initial.dayOfMonth,
        ).show()
    }

    val nowMs = remember(upcoming) { System.currentTimeMillis() }
    val overdue = remember(upcoming, nowMs) { upcoming.filter { it.triggerAtMs <= nowMs }.sortedBy { it.triggerAtMs } }
    val future = remember(upcoming, nowMs) { upcoming.filter { it.triggerAtMs > nowMs }.sortedBy { it.triggerAtMs } }
    val cardShape = RoundedCornerShape(20.dp)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Reminders",
                    style = MaterialTheme.typography.displaySmall.copy(
                        fontSize = 26.sp,
                        letterSpacing = (-0.65).sp,
                    ),
                    color = p.textPrimary,
                )
                Text(
                    text = "On this phone only",
                    style = MaterialTheme.typography.bodySmall,
                    color = p.textMuted,
                )
            }
        }

        if (!canExactAlarm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(cardShape)
                        .background(p.telemetryJpBg)
                        .clickable {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                                        data = Uri.parse("package:${context.packageName}")
                                    }
                                )
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Enable exact alarms for on-time alerts",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = p.telemetryJp,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "Open",
                        style = MaterialTheme.typography.labelLarge,
                        color = p.telemetryJp,
                    )
                }
            }
        }

        // Smart Capture Card (Airbnb 20.dp soft-shadow card)
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(
                        elevation = if (p.isDark) 0.dp else 4.dp,
                        shape = cardShape,
                        ambientColor = p.ambientShadow,
                        spotColor = p.spotShadow,
                        clip = false,
                    )
                    .background(p.surface, cardShape)
                    .border(if (p.isDark) 1.dp else 0.5.dp, p.cardRim, cardShape)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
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
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(p.iconButtonBg)
                            .clickable(onClick = openManualPicker)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = "Pick time",
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                            color = p.textPrimary,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (input.isNotBlank()) p.accent else p.iconButtonBg)
                            .clickable(enabled = input.isNotBlank(), onClick = submit)
                            .padding(horizontal = 18.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = "Remind",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = if (input.isNotBlank()) p.onAccent else p.textMuted,
                        )
                    }
                }
            }
        }

        // Single unified active card (Overdue sorted first -> Upcoming), no box soup
        val activeAll = overdue.map { it to true } + future.map { it to false }
        if (activeAll.isNotEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shadow(
                            elevation = if (p.isDark) 0.dp else 4.dp,
                            shape = cardShape,
                            ambientColor = p.ambientShadow,
                            spotColor = p.spotShadow,
                            clip = false,
                        )
                        .background(p.surface, cardShape)
                        .border(if (p.isDark) 1.dp else 0.5.dp, p.cardRim, cardShape),
                ) {
                    activeAll.forEachIndexed { idx, (rem, isOverdue) ->
                        ReminderRow(
                            reminder = rem,
                            isOverdue = isOverdue,
                            onDone = { onToggleComplete(rem, true) },
                            onSnooze = { onSnooze(rem, if (isOverdue) 15 else 60) },
                            onDelete = { onDelete(rem) },
                        )
                        if (idx < activeAll.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 56.dp, end = 16.dp),
                                thickness = 1.dp,
                                color = p.border,
                            )
                        }
                    }
                }
            }
        } else {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "No active reminders",
                        style = MaterialTheme.typography.bodyMedium,
                        color = p.textMuted,
                    )
                }
            }
        }

        if (completed.isNotEmpty()) {
            item {
                Spacer(Modifier.height(4.dp))
                Text(
                    "Done",
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = p.textMuted,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                Spacer(Modifier.height(6.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shadow(
                            elevation = if (p.isDark) 0.dp else 6.dp,
                            shape = cardShape,
                            ambientColor = p.ambientShadow,
                            spotColor = p.spotShadow,
                            clip = false,
                        )
                        .background(p.surface, cardShape)
                        .border(if (p.isDark) 1.dp else 0.5.dp, p.cardRim, cardShape),
                ) {
                    val doneList = completed.take(15)
                    doneList.forEachIndexed { idx, rem ->
                        ReminderRow(
                            reminder = rem,
                            isOverdue = false,
                            onDone = { onToggleComplete(rem, false) },
                            onSnooze = {},
                            onDelete = { onDelete(rem) },
                        )
                        if (idx < doneList.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 56.dp, end = 16.dp),
                                thickness = 1.dp,
                                color = p.border,
                            )
                        }
                    }
                }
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

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = if (reminder.isCompleted) 0.60f else 1f }
            .heightIn(min = 58.dp)
            .padding(start = 6.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 48dp touch target wrapping bare 21dp round checkbox
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(role = Role.Checkbox, onClick = onDone),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(21.dp)
                    .clip(CircleShape)
                    .background(if (reminder.isCompleted) p.positiveSoft else Color.Transparent)
                    .border(
                        1.6.dp,
                        when {
                            reminder.isCompleted -> p.positive
                            isOverdue -> p.accent
                            else -> p.borderStrong
                        },
                        CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (reminder.isCompleted) {
                    Icon(Icons.Rounded.Check, null, tint = p.positive, modifier = Modifier.size(13.dp))
                }
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 2.dp, top = 12.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = reminder.title,
                style = MaterialTheme.typography.titleSmall,
                color = p.textPrimary,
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
                    text = if (isOverdue && !reminder.isCompleted) "Overdue · $timeLabel" else timeLabel,
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = if (isOverdue && !reminder.isCompleted) p.accent else p.textMuted,
                )
            }
        }

        if (!reminder.isCompleted) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onSnooze),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Snooze, "Snooze", tint = p.textMuted, modifier = Modifier.size(18.dp))
            }
        }
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .clickable(onClick = onDelete),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.DeleteOutline, "Delete", tint = p.textMuted, modifier = Modifier.size(18.dp))
        }
    }
}
