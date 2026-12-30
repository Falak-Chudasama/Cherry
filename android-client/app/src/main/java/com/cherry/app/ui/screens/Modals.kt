package com.cherry.app.ui.screens

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.ui.draw.rotate
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cherry.app.data.local.JsonCodecs
import com.cherry.app.data.local.RuleEntity
import com.cherry.app.data.local.SubtaskItem
import com.cherry.app.data.local.TaskEntity
import com.cherry.app.domain.CherryCalendar
import com.cherry.app.domain.LocalRatingEngine
import com.cherry.app.domain.RatingConstants
import com.cherry.app.domain.Tier
import com.cherry.app.reminders.ReminderParser
import com.cherry.app.reminders.ReminderScheduler
import com.cherry.app.reminders.TaskAlarmStore
import com.cherry.app.ui.components.ReminderHighlightField
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import com.cherry.app.ui.components.CherryDropdown
import com.cherry.app.ui.components.CherryInputField
import com.cherry.app.ui.components.CherrySliderColors
import com.cherry.app.ui.components.SegmentedPills
import com.cherry.app.ui.theme.LocalCherryPalette
import kotlinx.coroutines.delay
import java.util.UUID

@Composable
private fun CherryModalDialog(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    val p = LocalCherryPalette.current
    val shape = RoundedCornerShape(28.dp)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .padding(vertical = 24.dp)
                .shadow(
                    elevation = if (p.isDark) 4.dp else 16.dp,
                    shape = shape,
                    ambientColor = p.ambientShadow,
                    spotColor = p.spotShadow,
                    clip = false,
                )
                .background(p.surface, shape)
                .border(if (p.isDark) 1.dp else 0.5.dp, p.cardRim, shape),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
            ) {
                content()
            }
        }
    }
}

@Composable
private fun ModalCloseButton(onClick: () -> Unit) {
    val p = LocalCherryPalette.current
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(p.iconButtonBg)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.Close, "Close", tint = p.textSecondary, modifier = Modifier.size(18.dp))
    }
}

@Composable
fun TaskSheetModal(
    existing: TaskEntity?,
    defaultPeriodId: String,
    defaultDay: Int?,
    onDismiss: () -> Unit,
    onSave: (title: String, description: String, tier: String, status: String, periodId: String, days: List<Int>, subtasks: List<SubtaskItem>, alarmTriggerMs: Long?) -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    val p = LocalCherryPalette.current
    val context = LocalContext.current
    val resolvedPid = existing?.periodId ?: defaultPeriodId
    val meta = remember(resolvedPid) { CherryCalendar.parsePeriodMeta(resolvedPid) }
    val today = remember { CherryCalendar.todayLocal() }
    val defaultDays = remember(existing, defaultDay, resolvedPid) {
        if (existing != null) {
            JsonCodecs.decodeIntList(existing.scheduledDaysJson).ifEmpty { listOf(1) }
        } else if (defaultDay != null) {
            listOf(defaultDay)
        } else if (resolvedPid == CherryCalendar.getPeriodForDay(today).second) {
            listOf(CherryCalendar.getDayNumberInPeriod(today))
        } else {
            listOf(1)
        }
    }

    val todayStr = remember(today) { CherryCalendar.formatDate(today) }
    val initialStatus = remember(existing, todayStr) {
        existing?.let { LocalRatingEngine.getEffectiveStatus(it, todayStr) } ?: "Not started"
    }
    var title by remember { mutableStateOf(existing?.title.orEmpty()) }
    var description by remember { mutableStateOf(existing?.description.orEmpty()) }
    var tier by remember { mutableStateOf(existing?.tier ?: "Must Do") }
    var status by remember { mutableStateOf(initialStatus) }
    val existingAlarm = remember(existing) { existing?.let { TaskAlarmStore.get(context, it.taskId) } }
    var dismissedMatch by remember { mutableStateOf(false) }
    var manualOverrideMs by remember { mutableStateOf<Long?>(existingAlarm?.triggerAtMs) }
    val parsed = remember(title) { ReminderParser.parse(title) }
    val manualLabel = remember(manualOverrideMs) { manualOverrideMs?.let { ReminderParser.formatDisplayLabel(it) } }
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
                        manualOverrideMs = ZonedDateTime.of(
                            LocalDate.of(year, month + 1, day),
                            LocalTime.of(hour, minute),
                            ReminderParser.ZONE,
                        ).toInstant().toEpochMilli()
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
    val selectedDays = remember { mutableStateListOf<Int>().apply { addAll(defaultDays) } }
    val subtasks = remember {
        mutableStateListOf<SubtaskItem>().apply {
            if (existing != null) addAll(JsonCodecs.decodeSubtasks(existing.subtasksJson))
        }
    }
    var newSubtask by remember { mutableStateOf("") }

    CherryModalDialog(onDismiss = onDismiss) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (existing == null) "New task" else "Edit task",
                style = MaterialTheme.typography.titleLarge,
                color = p.textPrimary,
            )
            ModalCloseButton(onClick = onDismiss)
        }

        Spacer(Modifier.height(14.dp))
        ReminderHighlightField(
            value = title,
            onValueChange = {
                title = it
                dismissedMatch = false
                if (manualOverrideMs != null && existingAlarm == null) {
                    manualOverrideMs = null
                }
            },
            parsed = parsed,
            dismissedMatch = dismissedMatch,
            onDismissMatch = {
                dismissedMatch = true
                manualOverrideMs = null
            },
            onChipClick = openManualPicker,
            onSubmit = { /* keep modal open so user can finish editing fields */ },
            placeholder = "Task title (e.g. Call Sam 5pm)",
            overrideChipLabel = manualLabel,
        )
        Spacer(Modifier.height(10.dp))
        CherryInputField(
            value = description,
            onValueChange = { description = it },
            placeholder = "Notes...",
            singleLine = false,
            minLines = 2,
        )

        Spacer(Modifier.height(14.dp))
        Text("Tier", style = MaterialTheme.typography.labelMedium, color = p.textMuted)
        Spacer(Modifier.height(6.dp))
        SegmentedPills(
            options = listOf("Routine", "Must Do", "Should Do"),
            selected = tier,
            onSelect = { tier = it },
            activeColors = CherrySliderColors.tierFilter(p.isDark),
        )

        Spacer(Modifier.height(14.dp))
        Text("Status", style = MaterialTheme.typography.labelMedium, color = p.textMuted)
        Spacer(Modifier.height(6.dp))
        SegmentedPills(
            options = listOf("Not started", "In progress", "Done"),
            selected = status,
            onSelect = {
                if (initialStatus != "Done") status = it
            },
            activeColors = CherrySliderColors.status(p.isDark),
        )

        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Days", style = MaterialTheme.typography.labelMedium, color = p.textMuted)
            Text(
                text = "All",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = p.accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable {
                        val all = (1..meta.totalDays).toList()
                        if (selectedDays.size == all.size) {
                            selectedDays.clear()
                            selectedDays.add(1)
                        } else {
                            selectedDays.clear()
                            selectedDays.addAll(all)
                        }
                    }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (d in 1..meta.totalDays) {
                val active = d in selectedDays
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 38.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (active) p.selectedChipRing else p.inputBg)
                        .clickable {
                            if (active && selectedDays.size > 1) selectedDays.remove(d)
                            else if (!active) selectedDays.add(d)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = d.toString(),
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = if (active) (if (p.isDark) Color(0xFF121211) else Color.White) else p.textSecondary,
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Text("Subtasks", style = MaterialTheme.typography.labelMedium, color = p.textMuted)
        Spacer(Modifier.height(6.dp))
        subtasks.forEachIndexed { idx, st ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(if (st.is_completed) p.positiveSoft else Color.Transparent)
                        .border(1.5.dp, if (st.is_completed) p.positive else p.borderStrong, CircleShape)
                        .clickable { subtasks[idx] = st.copy(is_completed = !st.is_completed) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (st.is_completed) {
                        Icon(Icons.Rounded.Check, null, tint = p.positive, modifier = Modifier.size(12.dp))
                    }
                }
                Text(
                    text = st.title,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                    color = if (st.is_completed) p.textMuted else p.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    Icons.Rounded.Close,
                    "Remove",
                    tint = p.textMuted,
                    modifier = Modifier
                        .size(18.dp)
                        .clickable { subtasks.removeAt(idx) },
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CherryInputField(
                value = newSubtask,
                onValueChange = { newSubtask = it },
                placeholder = "Add subtask...",
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(p.iconButtonBg)
                    .clickable {
                        val t = newSubtask.trim()
                        if (t.isNotEmpty()) {
                            subtasks.add(SubtaskItem(UUID.randomUUID().toString(), t, false))
                            newSubtask = ""
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Add, "Add subtask", tint = p.textPrimary, modifier = Modifier.size(18.dp))
            }
        }

        Spacer(Modifier.height(20.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (existing != null && onDelete != null) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(p.telemetryViolationsBg)
                        .clickable {
                            onDelete()
                            onDismiss()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.DeleteOutline, "Delete task", tint = p.telemetryViolations, modifier = Modifier.size(19.dp))
                }
            } else {
                Spacer(Modifier.size(1.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .heightIn(min = 40.dp)
                        .clip(RoundedCornerShape(50))
                        .background(p.iconButtonBg)
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Cancel", style = MaterialTheme.typography.labelLarge, color = p.textPrimary)
                }
                Box(
                    modifier = Modifier
                        .heightIn(min = 40.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (title.isNotBlank()) p.accent else p.iconButtonBg)
                        .clickable(enabled = title.isNotBlank()) {
                            val effectiveAlarm = manualOverrideMs ?: if (dismissedMatch) null else parsed.triggerAtMs
                            val cleanTitle = if (effectiveAlarm != null && manualOverrideMs == null && !dismissedMatch && parsed.cleanTitle.isNotBlank()) {
                                parsed.cleanTitle
                            } else {
                                title.trim()
                            }
                            onSave(
                                cleanTitle,
                                description.trim(),
                                tier,
                                status,
                                resolvedPid,
                                selectedDays.toList(),
                                subtasks.toList(),
                                effectiveAlarm,
                            )
                            onDismiss()
                        }
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (existing == null) "Create" else "Save",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = if (title.isNotBlank()) p.onAccent else p.textMuted,
                    )
                }
            }
        }
    }
}

@Composable
fun JpViolationModal(
    initialTab: String,
    jpUsed: Double,
    jpLimit: Double,
    keysRemaining: Int,
    currentTier: Tier = Tier.HARDENED,
    rules: List<RuleEntity>,
    onDismiss: () -> Unit,
    onLogJp: (food: String, base: Double, extra: Double, servings: Double, notes: String) -> Unit,
    onLogViolation: (ruleId: String, ruleName: String, notes: String) -> Unit,
    onQuickAddRule: (name: String) -> Unit,
) {
    val p = LocalCherryPalette.current
    var tab by remember { mutableStateOf(initialTab) }

    var food by remember { mutableStateOf("") }
    var baseStr by remember { mutableStateOf("5") }
    var extraStr by remember { mutableStateOf("0") }
    var servingsStr by remember { mutableStateOf("1") }
    var jpNotes by remember { mutableStateOf("") }

    var selectedRuleId by remember { mutableStateOf<String?>(rules.firstOrNull()?.ruleId) }
    val selectedRule = remember(rules, selectedRuleId) {
        rules.firstOrNull { it.ruleId == selectedRuleId } ?: rules.firstOrNull()
    }
    var violNotes by remember { mutableStateOf("") }
    var showInlineRule by remember { mutableStateOf(false) }
    var newRuleName by remember { mutableStateOf("") }
    var isSubmitting by remember { mutableStateOf(false) }
    val zeroQkPenaltyPct = remember(currentTier) { RatingConstants.zeroQkPenaltyPercent(currentTier) }

    val base = baseStr.toDoubleOrNull()
    val extra = extraStr.toDoubleOrNull() ?: 0.0
    val servings = servingsStr.toDoubleOrNull()
    val safeBase = base ?: 0.0
    val safeServings = servings ?: 0.0
    val totalJp = ((safeBase + extra) * safeServings).coerceAtLeast(0.0)
    val baseInvalid = base == null || base !in 0.0..10.0
    val servingsInvalid = servings == null || servings <= 0.0
    val canLogJp = food.isNotBlank() && !baseInvalid && !servingsInvalid

    CherryModalDialog(onDismiss = onDismiss) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SegmentedPills(
                options = listOf("Junk Points", "Violation"),
                selected = tab,
                onSelect = { tab = it },
                modifier = Modifier.weight(1f),
            )
            ModalCloseButton(onClick = onDismiss)
        }

        Spacer(Modifier.height(10.dp))
        Text(
            text = if (tab == "Junk Points") {
                "${LocalRatingEngine.stripTrailingZeros(jpUsed)} / ${LocalRatingEngine.stripTrailingZeros(jpLimit)} JP used"
            } else {
                "$keysRemaining ${if (keysRemaining == 1) "key" else "keys"} remaining"
            },
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum",
            ),
            color = if (tab == "Junk Points") p.telemetryJp else if (keysRemaining > 0) p.telemetryKeys else p.telemetryViolations,
        )

        Spacer(Modifier.height(12.dp))

        if (tab == "Junk Points") {
            CherryInputField(value = food, onValueChange = { food = it }, placeholder = "Food item")
            Spacer(Modifier.height(8.dp))
            CherryInputField(value = jpNotes, onValueChange = { jpNotes = it }, placeholder = "Add note...")
            Spacer(Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Base", style = MaterialTheme.typography.labelMedium, color = p.textMuted)
                    Spacer(Modifier.height(4.dp))
                    CherryInputField(
                        value = baseStr,
                        onValueChange = { baseStr = it },
                        placeholder = "5",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text("Extra", style = MaterialTheme.typography.labelMedium, color = p.textMuted)
                    Spacer(Modifier.height(4.dp))
                    CherryInputField(
                        value = extraStr,
                        onValueChange = { extraStr = it },
                        placeholder = "0",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text("Servings", style = MaterialTheme.typography.labelMedium, color = p.textMuted)
                    Spacer(Modifier.height(4.dp))
                    CherryInputField(
                        value = servingsStr,
                        onValueChange = { servingsStr = it },
                        placeholder = "1",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                }
            }
            if (baseInvalid || servingsInvalid) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = when {
                        baseInvalid -> "Base score must be between 0 and 10."
                        else -> "Servings must be greater than 0."
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = p.accent,
                )
            }
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "(${LocalRatingEngine.stripTrailingZeros(safeBase)} + ${LocalRatingEngine.stripTrailingZeros(extra)}) × ${LocalRatingEngine.stripTrailingZeros(safeServings)} = ${LocalRatingEngine.stripTrailingZeros(totalJp)} JP",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontWeight = FontWeight.Medium,
                        fontFeatureSettings = "tnum",
                    ),
                    color = p.textSecondary,
                )
                Box(
                    modifier = Modifier
                        .heightIn(min = 40.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (canLogJp && !isSubmitting) p.accent else p.iconButtonBg)
                        .clickable(enabled = canLogJp && !isSubmitting) {
                            isSubmitting = true
                            onLogJp(food.trim(), safeBase, extra, safeServings, jpNotes.trim())
                            onDismiss()
                        }
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "Log",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = if (canLogJp) p.onAccent else p.textMuted,
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CherryDropdown(
                    label = "Select rule",
                    selectedLabel = selectedRule?.name.orEmpty(),
                    items = rules,
                    itemLabel = { it.name },
                    onSelect = { selectedRuleId = it.ruleId },
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(p.iconButtonBg)
                        .clickable { showInlineRule = !showInlineRule }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = "+ Rule",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = p.textPrimary,
                    )
                }
            }
            if (showInlineRule) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CherryInputField(
                        value = newRuleName,
                        onValueChange = { newRuleName = it },
                        placeholder = "New rule name",
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .heightIn(min = 40.dp)
                            .clip(RoundedCornerShape(50))
                            .background(p.iconButtonBg)
                            .clickable(enabled = newRuleName.isNotBlank()) {
                                onQuickAddRule(newRuleName.trim())
                                newRuleName = ""
                                showInlineRule = false
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("Add", style = MaterialTheme.typography.labelLarge, color = p.textPrimary)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            CherryInputField(
                value = violNotes,
                onValueChange = { violNotes = it },
                placeholder = "Note (optional)...",
                singleLine = false,
                minLines = 2,
            )
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (keysRemaining <= 0) "0 keys left · -$zeroQkPenaltyPct% rating" else "",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = p.telemetryViolations,
                )
                val canRecord = selectedRule != null && !isSubmitting
                Box(
                    modifier = Modifier
                        .heightIn(min = 40.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (canRecord) p.accent else p.iconButtonBg)
                        .clickable(enabled = canRecord) {
                            val r = selectedRule ?: return@clickable
                            isSubmitting = true
                            onLogViolation(r.ruleId, r.name, violNotes.trim())
                            onDismiss()
                        }
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "Record",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = if (canRecord) p.onAccent else p.textMuted,
                    )
                }
            }
        }
    }
}

@Composable
fun SettingsModal(
    serverUrl: String,
    syncConnected: Boolean,
    lastSyncStatus: String,
    clientPresenceSummary: String? = null,
    isSyncing: Boolean = false,
    pendingOutboxCount: Int,
    quarterJpLimit: Double,
    surplusJpLimit: Double,
    soundEnabled: Boolean,
    themeMode: String,
    rules: List<RuleEntity>,
    onDismiss: () -> Unit,
    onSyncNow: () -> Unit,
    onSaveJpLimits: (Double, Double) -> Unit,
    onToggleSound: (Boolean) -> Unit,
    onChangeThemeMode: (String) -> Unit,
    onAddRule: (String) -> Unit,
    onDeleteRule: (String) -> Unit,
) {
    val p = LocalCherryPalette.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    val resolvedUrl = remember(serverUrl) {
        serverUrl.trim().ifBlank { "https://leopard.tail067772.ts.net:8441" }
    }
    var copiedUrl by remember { mutableStateOf(false) }
    var qLimitStr by remember(quarterJpLimit) { mutableStateOf(LocalRatingEngine.stripTrailingZeros(quarterJpLimit)) }
    var sLimitStr by remember(surplusJpLimit) { mutableStateOf(LocalRatingEngine.stripTrailingZeros(surplusJpLimit)) }
    var ruleInput by remember { mutableStateOf("") }

    val syncRotation = if (isSyncing) {
        val transition = rememberInfiniteTransition(label = "syncSpin")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = -360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 850, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "syncAngle",
        ).value
    } else {
        0f
    }

    LaunchedEffect(copiedUrl) {
        if (copiedUrl) {
            delay(1800)
            copiedUrl = false
        }
    }

    val exactOk = ReminderScheduler.canScheduleExactAlarms(context)
    val pm = context.getSystemService(PowerManager::class.java)
    val batteryUnrestricted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
    } else true

    CherryModalDialog(onDismiss = onDismiss) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Settings", style = MaterialTheme.typography.titleLarge, color = p.textPrimary)
            ModalCloseButton(onClick = onDismiss)
        }

        Spacer(Modifier.height(14.dp))
        Text("Sync server", style = MaterialTheme.typography.labelMedium, color = p.textMuted)
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(p.inputBg)
                .border(1.dp, p.border, RoundedCornerShape(10.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Text(
                text = resolvedUrl,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 13.sp,
                    fontFeatureSettings = "tnum",
                ),
                color = p.textPrimary,
                maxLines = 2,
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (copiedUrl) p.positiveSoft else p.iconButtonBg)
                    .clickable {
                        clipboard.setText(AnnotatedString(resolvedUrl))
                        copiedUrl = true
                    }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    imageVector = if (copiedUrl) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                    contentDescription = "Copy webapp URL",
                    tint = if (copiedUrl) p.positive else p.textSecondary,
                    modifier = Modifier.size(13.dp),
                )
                Text(
                    text = if (copiedUrl) "Copied" else "Copy URL",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = if (copiedUrl) p.positive else p.textPrimary,
                )
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(p.iconButtonBg)
                    .clickable {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(resolvedUrl))
                            )
                        }
                    }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.OpenInBrowser,
                    contentDescription = "Open in browser",
                    tint = p.textSecondary,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = "Open",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = p.textPrimary,
                )
            }
            Spacer(Modifier.weight(1f))
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(p.iconButtonBg)
                    .clickable(enabled = !isSyncing) {
                        onSyncNow()
                    }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Sync,
                    contentDescription = "Sync now",
                    tint = p.textPrimary,
                    modifier = Modifier
                        .size(14.dp)
                        .rotate(syncRotation),
                )
                Text(
                    text = if (isSyncing) "Syncing" else "Sync",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = p.textPrimary,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = lastSyncStatus,
                style = MaterialTheme.typography.bodySmall,
                color = if (syncConnected) p.positive else p.textMuted,
            )
            if (pendingOutboxCount > 0) {
                Text(
                    text = "· $pendingOutboxCount queued",
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = p.telemetryJp,
                )
            }
        }
        if (!clientPresenceSummary.isNullOrBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = clientPresenceSummary,
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = p.textMuted,
            )
        }

        Spacer(Modifier.height(16.dp))
        HorizontalDivider(thickness = 1.dp, color = p.border)
        Spacer(Modifier.height(14.dp))

        Text("JP Limits", style = MaterialTheme.typography.labelMedium, color = p.textMuted)
        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Quarter", style = MaterialTheme.typography.labelMedium, color = p.textMuted)
                Spacer(Modifier.height(4.dp))
                CherryInputField(value = qLimitStr, onValueChange = { qLimitStr = it }, placeholder = "50", keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
            Column(Modifier.weight(1f)) {
                Text("Surplus", style = MaterialTheme.typography.labelMedium, color = p.textMuted)
                Spacer(Modifier.height(4.dp))
                CherryInputField(value = sLimitStr, onValueChange = { sLimitStr = it }, placeholder = "20", keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
        }
        Spacer(Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(p.iconButtonBg)
                .clickable {
                    val q = qLimitStr.toDoubleOrNull() ?: 50.0
                    val s = sLimitStr.toDoubleOrNull() ?: 20.0
                    onSaveJpLimits(q, s)
                }
                .padding(horizontal = 14.dp, vertical = 7.dp),
        ) {
            Text(
                text = "Save limits",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = p.textPrimary,
            )
        }

        Spacer(Modifier.height(14.dp))
        HorizontalDivider(thickness = 1.dp, color = p.border)
        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Sound effects", style = MaterialTheme.typography.titleSmall, color = p.textPrimary)
            Switch(
                checked = soundEnabled,
                onCheckedChange = onToggleSound,
                colors = SwitchDefaults.colors(checkedTrackColor = p.accent),
            )
        }

        Spacer(Modifier.height(10.dp))
        Text("Theme", style = MaterialTheme.typography.labelMedium, color = p.textMuted)
        Spacer(Modifier.height(6.dp))
        SegmentedPills(
            options = listOf("System", "Light", "Dark"),
            selected = when (themeMode) {
                "light" -> "Light"
                "dark" -> "Dark"
                else -> "System"
            },
            onSelect = { opt -> onChangeThemeMode(opt.lowercase()) },
        )

        Spacer(Modifier.height(14.dp))
        Text("Rules", style = MaterialTheme.typography.labelMedium, color = p.textMuted)
        Spacer(Modifier.height(6.dp))
        if (rules.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(p.inputBg),
            ) {
                rules.forEachIndexed { idx, r ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(r.name, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp), color = p.textPrimary, modifier = Modifier.weight(1f))
                        Icon(Icons.Rounded.Close, "Delete rule", tint = p.textMuted, modifier = Modifier.size(16.dp).clickable { onDeleteRule(r.ruleId) })
                    }
                    if (idx < rules.lastIndex) {
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 12.dp), thickness = 1.dp, color = p.border)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CherryInputField(value = ruleInput, onValueChange = { ruleInput = it }, placeholder = "Add rule...", modifier = Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(p.iconButtonBg)
                    .clickable {
                        if (ruleInput.isNotBlank()) {
                            onAddRule(ruleInput.trim())
                            ruleInput = ""
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Add, "Add rule", tint = p.textPrimary, modifier = Modifier.size(18.dp))
            }
        }

        Spacer(Modifier.height(14.dp))
        Text("Reliability (One UI)", style = MaterialTheme.typography.labelMedium, color = p.textMuted)
        Spacer(Modifier.height(6.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(p.inputBg),
        ) {
            ReliabilityRow("Exact alarms", exactOk) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                                data = Uri.parse("package:${context.packageName}")
                            }
                        )
                    }
                }
            }
            HorizontalDivider(modifier = Modifier.padding(horizontal = 12.dp), thickness = 1.dp, color = p.border)
            ReliabilityRow("Battery unrestricted", batteryUnrestricted) {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                            data = Uri.parse("package:${context.packageName}")
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun ReliabilityRow(
    label: String,
    ok: Boolean,
    onClick: () -> Unit,
) {
    val p = LocalCherryPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp), color = p.textPrimary)
        Text(
            text = if (ok) "On" else "Fix",
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = if (ok) p.positive else p.accent,
        )
    }
}
