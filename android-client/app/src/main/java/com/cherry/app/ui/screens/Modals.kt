package com.cherry.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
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
import kotlinx.coroutines.delay
import com.cherry.app.data.local.JsonCodecs
import com.cherry.app.data.local.RuleEntity
import com.cherry.app.data.local.SubtaskItem
import com.cherry.app.data.local.TaskEntity
import com.cherry.app.domain.CherryCalendar
import com.cherry.app.domain.LocalRatingEngine
import com.cherry.app.reminders.ReminderScheduler
import com.cherry.app.ui.components.CherryDropdown
import com.cherry.app.ui.components.CherryInputField
import com.cherry.app.ui.components.SegmentedPills
import com.cherry.app.ui.theme.HostGrotesk
import com.cherry.app.ui.theme.LocalCherryPalette
import java.util.UUID

@Composable
private fun CherryModalDialog(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    val p = LocalCherryPalette.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .padding(vertical = 24.dp),
            shape = RoundedCornerShape(12.dp),
            color = p.surface,
            border = BorderStroke(1.dp, p.borderStrong),
            shadowElevation = 12.dp,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            ) {
                content()
            }
        }
    }
}

@Composable
fun TaskSheetModal(
    existing: TaskEntity?,
    defaultPeriodId: String,
    defaultDay: Int?,
    onDismiss: () -> Unit,
    onSave: (title: String, description: String, tier: String, status: String, periodId: String, days: List<Int>, subtasks: List<SubtaskItem>) -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    val p = LocalCherryPalette.current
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
                fontFamily = HostGrotesk,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = p.textPrimary,
            )
            Icon(
                Icons.Rounded.Close,
                "Close",
                tint = p.textMuted,
                modifier = Modifier
                    .size(20.dp)
                    .clickable(onClick = onDismiss),
            )
        }

        Spacer(Modifier.height(14.dp))
        CherryInputField(
            value = title,
            onValueChange = { title = it },
            placeholder = "Task title",
        )
        Spacer(Modifier.height(10.dp))
        CherryInputField(
            value = description,
            onValueChange = { description = it },
            placeholder = "Notes...",
            singleLine = false,
            minLines = 2,
        )

        Spacer(Modifier.height(12.dp))
        Text("Tier", fontFamily = HostGrotesk, fontSize = 11.5.sp, color = p.textMuted)
        Spacer(Modifier.height(6.dp))
        SegmentedPills(
            options = listOf("Routine", "Must Do", "Should Do"),
            selected = tier,
            onSelect = { tier = it },
            activeColors = com.cherry.app.ui.components.CherrySliderColors.TIER_FILTER,
        )

        Spacer(Modifier.height(12.dp))
        Text("Status", fontFamily = HostGrotesk, fontSize = 11.5.sp, color = p.textMuted)
        Spacer(Modifier.height(6.dp))
        SegmentedPills(
            options = listOf("Not started", "In progress", "Done"),
            selected = status,
            onSelect = {
                if (initialStatus != "Done") status = it
            },
            activeColors = com.cherry.app.ui.components.CherrySliderColors.STATUS,
        )

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Days", fontFamily = HostGrotesk, fontSize = 11.5.sp, color = p.textMuted)
            Text(
                text = "All",
                fontFamily = HostGrotesk,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = p.accent,
                modifier = Modifier.clickable {
                    val all = (1..meta.totalDays).toList()
                    if (selectedDays.size == all.size) {
                        selectedDays.clear()
                        selectedDays.add(1)
                    } else {
                        selectedDays.clear()
                        selectedDays.addAll(all)
                    }
                },
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            for (d in 1..meta.totalDays) {
                val active = d in selectedDays
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (active) p.accent else p.inputBg)
                        .border(1.dp, if (active) p.accent else p.borderStrong, RoundedCornerShape(7.dp))
                        .clickable {
                            if (active && selectedDays.size > 1) selectedDays.remove(d)
                            else if (!active) selectedDays.add(d)
                        }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = d.toString(),
                        fontFamily = HostGrotesk,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (active) Color.White else p.textSecondary,
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Text("Subtasks", fontFamily = HostGrotesk, fontSize = 11.5.sp, color = p.textMuted)
        Spacer(Modifier.height(6.dp))
        subtasks.forEachIndexed { idx, st ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = if (st.is_completed) "✓" else "○",
                    color = if (st.is_completed) p.positive else p.textMuted,
                    modifier = Modifier.clickable {
                        subtasks[idx] = st.copy(is_completed = !st.is_completed)
                    },
                )
                Text(
                    text = st.title,
                    fontFamily = HostGrotesk,
                    fontSize = 13.sp,
                    color = p.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    Icons.Rounded.Close,
                    "Remove",
                    tint = p.textMuted,
                    modifier = Modifier
                        .size(16.dp)
                        .clickable { subtasks.removeAt(idx) },
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CherryInputField(
                value = newSubtask,
                onValueChange = { newSubtask = it },
                placeholder = "Add subtask...",
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(p.pillBg)
                    .clickable {
                        val t = newSubtask.trim()
                        if (t.isNotEmpty()) {
                            subtasks.add(SubtaskItem(UUID.randomUUID().toString(), t, false))
                            newSubtask = ""
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Add, "Add subtask", tint = p.textPrimary, modifier = Modifier.size(17.dp))
            }
        }

        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (existing != null && onDelete != null) {
                Icon(
                    Icons.Rounded.DeleteOutline,
                    "Delete task",
                    tint = p.accent,
                    modifier = Modifier
                        .size(20.dp)
                        .clickable {
                            onDelete()
                            onDismiss()
                        },
                )
            } else {
                Spacer(Modifier.size(1.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(p.pillBg)
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                ) {
                    Text("Cancel", fontFamily = HostGrotesk, fontSize = 13.sp, color = p.textSecondary)
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (title.isNotBlank()) p.accent else p.pillBg)
                        .clickable(enabled = title.isNotBlank()) {
                            onSave(
                                title.trim(),
                                description.trim(),
                                tier,
                                status,
                                resolvedPid,
                                selectedDays.toList(),
                                subtasks.toList(),
                            )
                            onDismiss()
                        }
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                ) {
                    Text(
                        text = if (existing == null) "Create" else "Save",
                        fontFamily = HostGrotesk,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (title.isNotBlank()) Color.White else p.textMuted,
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

    var selectedRule by remember(rules) { mutableStateOf(rules.firstOrNull()) }
    var violNotes by remember { mutableStateOf("") }
    var showInlineRule by remember { mutableStateOf(false) }
    var newRuleName by remember { mutableStateOf("") }

    val base = baseStr.toDoubleOrNull() ?: 0.0
    val extra = extraStr.toDoubleOrNull() ?: 0.0
    val servings = servingsStr.toDoubleOrNull() ?: 1.0
    val totalJp = ((base + extra) * servings).coerceAtLeast(0.0)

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
            Text(
                text = if (tab == "Junk Points") {
                    "${LocalRatingEngine.stripTrailingZeros(jpUsed)} / ${LocalRatingEngine.stripTrailingZeros(jpLimit)}"
                } else {
                    "$keysRemaining keys"
                },
                fontFamily = HostGrotesk,
                fontSize = 11.5.sp,
                color = p.textMuted,
            )
            Icon(
                Icons.Rounded.Close,
                "Close",
                tint = p.textMuted,
                modifier = Modifier
                    .size(19.dp)
                    .clickable(onClick = onDismiss),
            )
        }

        Spacer(Modifier.height(14.dp))

        if (tab == "Junk Points") {
            CherryInputField(value = food, onValueChange = { food = it }, placeholder = "Food item")
            Spacer(Modifier.height(8.dp))
            CherryInputField(value = jpNotes, onValueChange = { jpNotes = it }, placeholder = "Add note...")
            Spacer(Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Base", fontFamily = HostGrotesk, fontSize = 11.5.sp, color = p.textMuted)
                    Spacer(Modifier.height(4.dp))
                    CherryInputField(
                        value = baseStr,
                        onValueChange = { baseStr = it },
                        placeholder = "5",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text("Extra", fontFamily = HostGrotesk, fontSize = 11.5.sp, color = p.textMuted)
                    Spacer(Modifier.height(4.dp))
                    CherryInputField(
                        value = extraStr,
                        onValueChange = { extraStr = it },
                        placeholder = "0",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text("Servings", fontFamily = HostGrotesk, fontSize = 11.5.sp, color = p.textMuted)
                    Spacer(Modifier.height(4.dp))
                    CherryInputField(
                        value = servingsStr,
                        onValueChange = { servingsStr = it },
                        placeholder = "1",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "(${LocalRatingEngine.stripTrailingZeros(base)} + ${LocalRatingEngine.stripTrailingZeros(extra)}) × ${LocalRatingEngine.stripTrailingZeros(servings)} = ${LocalRatingEngine.stripTrailingZeros(totalJp)} JP",
                    fontFamily = HostGrotesk,
                    fontSize = 12.sp,
                    color = p.textSecondary,
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (food.isNotBlank()) p.accent else p.pillBg)
                        .clickable(enabled = food.isNotBlank() && servings > 0) {
                            onLogJp(food.trim(), base, extra, servings, jpNotes.trim())
                            onDismiss()
                        }
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                ) {
                    Text(
                        "Log",
                        fontFamily = HostGrotesk,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (food.isNotBlank()) Color.White else p.textMuted,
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
                    onSelect = { selectedRule = it },
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "+ Rule",
                    fontFamily = HostGrotesk,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = p.textSecondary,
                    modifier = Modifier.clickable { showInlineRule = !showInlineRule },
                )
            }
            if (showInlineRule) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                            .clip(RoundedCornerShape(8.dp))
                            .background(p.pillBg)
                            .clickable(enabled = newRuleName.isNotBlank()) {
                                onQuickAddRule(newRuleName.trim())
                                newRuleName = ""
                                showInlineRule = false
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Text("Add", fontFamily = HostGrotesk, fontSize = 12.5.sp, color = p.textPrimary)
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
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val canRecord = selectedRule != null
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (canRecord) p.accent else p.pillBg)
                        .clickable(enabled = canRecord) {
                            val r = selectedRule ?: return@clickable
                            onLogViolation(r.ruleId, r.name, violNotes.trim())
                            onDismiss()
                        }
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                ) {
                    Text(
                        "Record",
                        fontFamily = HostGrotesk,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (canRecord) Color.White else p.textMuted,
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
    pendingOutboxCount: Int,
    quarterJpLimit: Double,
    surplusJpLimit: Double,
    soundEnabled: Boolean,
    themeMode: String,
    rules: List<RuleEntity>,
    onDismiss: () -> Unit,
    onSaveServerUrl: (String) -> Unit,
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

    var urlInput by remember(serverUrl) { mutableStateOf(serverUrl) }
    var copiedUrl by remember { mutableStateOf(false) }
    var qLimitStr by remember(quarterJpLimit) { mutableStateOf(LocalRatingEngine.stripTrailingZeros(quarterJpLimit)) }
    var sLimitStr by remember(surplusJpLimit) { mutableStateOf(LocalRatingEngine.stripTrailingZeros(surplusJpLimit)) }
    var ruleInput by remember { mutableStateOf("") }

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
            Text("Settings", fontFamily = HostGrotesk, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = p.textPrimary)
            Icon(Icons.Rounded.Close, "Close", tint = p.textMuted, modifier = Modifier.size(20.dp).clickable(onClick = onDismiss))
        }

        Spacer(Modifier.height(14.dp))
        Text("Sync server", fontFamily = HostGrotesk, fontSize = 11.5.sp, color = p.textMuted)
        Spacer(Modifier.height(6.dp))
        CherryInputField(value = urlInput, onValueChange = { urlInput = it }, placeholder = "https://leopard.tail067772.ts.net:8441")
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (copiedUrl) p.positiveSoft else p.pillBg)
                    .clickable {
                        val cleanUrl = urlInput.trim().ifBlank { "https://leopard.tail067772.ts.net:8441" }
                        clipboard.setText(AnnotatedString(cleanUrl))
                        copiedUrl = true
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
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
                    text = if (copiedUrl) "Copied URL" else "Copy URL",
                    fontFamily = HostGrotesk,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (copiedUrl) p.positive else p.textPrimary,
                )
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(p.pillBg)
                    .clickable {
                        onSaveServerUrl(urlInput)
                        onSyncNow()
                    }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(Icons.Rounded.Sync, null, tint = p.textPrimary, modifier = Modifier.size(14.dp))
                Text("Sync", fontFamily = HostGrotesk, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = p.textPrimary)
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
                fontFamily = HostGrotesk,
                fontSize = 12.sp,
                color = if (syncConnected) p.positive else p.textMuted,
            )
            if (pendingOutboxCount > 0) {
                Text(
                    text = "· $pendingOutboxCount queued",
                    fontFamily = HostGrotesk,
                    fontSize = 11.sp,
                    color = p.warning,
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        Text("JP Limits", fontFamily = HostGrotesk, fontSize = 11.5.sp, color = p.textMuted)
        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Quarter", fontFamily = HostGrotesk, fontSize = 11.sp, color = p.textMuted)
                Spacer(Modifier.height(4.dp))
                CherryInputField(value = qLimitStr, onValueChange = { qLimitStr = it }, placeholder = "50", keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
            Column(Modifier.weight(1f)) {
                Text("Surplus", fontFamily = HostGrotesk, fontSize = 11.sp, color = p.textMuted)
                Spacer(Modifier.height(4.dp))
                CherryInputField(value = sLimitStr, onValueChange = { sLimitStr = it }, placeholder = "20", keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Save limits",
            fontFamily = HostGrotesk,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = p.accent,
            modifier = Modifier.clickable {
                val q = qLimitStr.toDoubleOrNull() ?: 50.0
                val s = sLimitStr.toDoubleOrNull() ?: 20.0
                onSaveJpLimits(q, s)
            },
        )

        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Sound effects", fontFamily = HostGrotesk, fontSize = 13.sp, color = p.textPrimary)
            Switch(
                checked = soundEnabled,
                onCheckedChange = onToggleSound,
                colors = SwitchDefaults.colors(checkedTrackColor = p.accent),
            )
        }

        Spacer(Modifier.height(10.dp))
        Text("Theme", fontFamily = HostGrotesk, fontSize = 11.5.sp, color = p.textMuted)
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

        Spacer(Modifier.height(12.dp))
        Text("Rules", fontFamily = HostGrotesk, fontSize = 11.5.sp, color = p.textMuted)
        Spacer(Modifier.height(6.dp))
        rules.forEach { r ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(r.name, fontFamily = HostGrotesk, fontSize = 13.sp, color = p.textPrimary, modifier = Modifier.weight(1f))
                Icon(Icons.Rounded.Close, "Delete rule", tint = p.textMuted, modifier = Modifier.size(16.dp).clickable { onDeleteRule(r.ruleId) })
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CherryInputField(value = ruleInput, onValueChange = { ruleInput = it }, placeholder = "Add rule...", modifier = Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(p.pillBg)
                    .clickable {
                        if (ruleInput.isNotBlank()) {
                            onAddRule(ruleInput.trim())
                            ruleInput = ""
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Add, "Add rule", tint = p.textPrimary, modifier = Modifier.size(17.dp))
            }
        }

        Spacer(Modifier.height(14.dp))
        Text("Reliability (One UI)", fontFamily = HostGrotesk, fontSize = 11.5.sp, color = p.textMuted)
        Spacer(Modifier.height(6.dp))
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
        Spacer(Modifier.height(6.dp))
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
            .clip(RoundedCornerShape(8.dp))
            .background(p.inputBg)
            .border(1.dp, p.border, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontFamily = HostGrotesk, fontSize = 13.sp, color = p.textPrimary)
        Text(
            text = if (ok) "On" else "Fix",
            fontFamily = HostGrotesk,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (ok) p.positive else p.accent,
        )
    }
}
