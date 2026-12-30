package com.cherry.app.ui.overlay

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cherry.app.CherryApp
import com.cherry.app.domain.CherryCalendar
import com.cherry.app.reminders.ReminderParser
import com.cherry.app.reminders.TaskAlarmStore
import com.cherry.app.ui.components.CherryDropdown
import com.cherry.app.ui.components.CherryInputField
import com.cherry.app.ui.components.ReminderHighlightField
import com.cherry.app.ui.components.SegmentedPills
import com.cherry.app.ui.theme.CherryTheme
import com.cherry.app.ui.theme.HostGrotesk
import com.cherry.app.ui.theme.LocalCherryPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

/**
 * Translucent floating overlay card launched by Quick Settings tiles and Home widgets.
 * NO SYSTEM_ALERT_WINDOW needed — floats cleanly right above the Samsung keyboard.
 */
class QuickAddOverlayActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mode = intent?.getStringExtra(EXTRA_MODE) ?: "task"
        val graph = (application as CherryApp).graph

        setContent {
            val systemDark = isSystemInDarkTheme()
            val themeMode by graph.prefs.themeMode.collectAsState()
            val isDark = when (themeMode) {
                com.cherry.app.data.local.PreferencesStore.THEME_DARK -> true
                com.cherry.app.data.local.PreferencesStore.THEME_LIGHT -> false
                else -> systemDark
            }
            CherryTheme(darkTheme = isDark, updateSystemBars = false) {
                OverlayContent(
                    initialMode = mode,
                    graph = graph,
                    onDone = { msg ->
                        if (msg != null) Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                        finish()
                    },
                )
            }
        }
    }

    companion object {
        const val EXTRA_MODE = "cherry_overlay_mode" // task | reminder | jp | violation
    }
}

@Composable
private fun OverlayContent(
    initialMode: String,
    graph: com.cherry.app.CherryGraph,
    onDone: (String?) -> Unit,
) {
    val p = LocalCherryPalette.current
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }

    val rules by graph.db.ruleDao().observeActive().collectAsState(initial = emptyList())
    val today = remember { CherryCalendar.todayLocal() }
    val currentPid = remember { CherryCalendar.getPeriodForDay(today).second }
    val meta = remember(currentPid) { CherryCalendar.parsePeriodMeta(currentPid) }
    val todayDay = remember(today) { CherryCalendar.getDayNumberInPeriod(today) }

    var input by remember { mutableStateOf("") }
    var selectedTier by remember { mutableStateOf("Must Do") }
    var dayMode by remember { mutableStateOf("Today") } // Today | Tomorrow | All

    // Reminder state
    var dismissedMatch by remember { mutableStateOf(false) }
    var manualOverrideMs by remember { mutableStateOf<Long?>(null) }
    val parsed = remember(input) { ReminderParser.parse(input) }
    val manualLabel = remember(manualOverrideMs) { manualOverrideMs?.let { ReminderParser.formatDisplayLabel(it) } }

    // JP / Violation state
    var baseStr by remember { mutableStateOf("5") }
    var servingsStr by remember { mutableStateOf("1") }
    var selectedRule by remember(rules) { mutableStateOf(rules.firstOrNull()) }

    LaunchedEffect(Unit) {
        delay(120)
        runCatching { focusRequester.requestFocus() }
        keyboard?.show()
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

    val submit: () -> Unit = {
        when (initialMode) {
            "reminder" -> {
                if (input.isNotBlank()) {
                    scope.launch {
                        val override = manualOverrideMs ?: if (dismissedMatch) null else parsed.triggerAtMs
                        val saved = graph.repository.createReminderFromInput(input.trim(), override)
                        onDone("Reminder · ${ReminderParser.formatDisplayLabel(saved.triggerAtMs)}")
                    }
                }
            }
            "jp" -> {
                if (input.isNotBlank()) {
                    scope.launch {
                        val b = baseStr.toDoubleOrNull() ?: 5.0
                        val s = servingsStr.toDoubleOrNull() ?: 1.0
                        graph.repository.recordAppOpenToday(syncFirst = false)
                        graph.repository.logJunkPoints(input.trim(), b, 0.0, s)
                        onDone("JP logged")
                    }
                }
            }
            "violation" -> {
                val r = selectedRule
                if (r != null) {
                    scope.launch {
                        graph.repository.recordAppOpenToday(syncFirst = false)
                        graph.repository.logViolation(r.ruleId, r.name, input.trim())
                        onDone("Violation recorded")
                    }
                }
            }
            else -> {
                if (input.isNotBlank()) {
                    scope.launch {
                        graph.repository.recordAppOpenToday(syncFirst = false)
                        val effectiveAlarm = manualOverrideMs ?: if (dismissedMatch) null else parsed.triggerAtMs
                        val taskTitle = if (effectiveAlarm != null && manualOverrideMs == null && !dismissedMatch && parsed.cleanTitle.isNotBlank()) {
                            parsed.cleanTitle
                        } else {
                            input.trim()
                        }
                        val alarmDayInPeriod = effectiveAlarm?.let { ms ->
                            val d = Instant.ofEpochMilli(ms).atZone(ReminderParser.ZONE).toLocalDate()
                            val (_, alarmPid) = CherryCalendar.getPeriodForDay(d)
                            if (alarmPid == currentPid) CherryCalendar.getDayNumberInPeriod(d) else null
                        }
                        val days = when {
                            dayMode == "All" -> (1..meta.totalDays).toList()
                            dayMode == "Tomorrow" -> listOf((todayDay + 1).coerceAtMost(meta.totalDays))
                            alarmDayInPeriod != null -> listOf(alarmDayInPeriod)
                            else -> listOf(todayDay)
                        }
                        val created = graph.repository.createTask(
                            title = taskTitle,
                            tier = selectedTier,
                            periodId = currentPid,
                            scheduledDays = days,
                        )
                        if (effectiveAlarm != null) {
                            TaskAlarmStore.setAndSchedule(context, created.taskId, created.title, effectiveAlarm)
                        }
                        val msg = if (effectiveAlarm != null) {
                            "Task · ${ReminderParser.formatDisplayLabel(effectiveAlarm)}"
                        } else {
                            "Task added"
                        }
                        onDone(msg)
                    }
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.42f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { onDone(null) },
        contentAlignment = Alignment.BottomCenter,
    ) {
        val sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp, bottomStart = 24.dp, bottomEnd = 24.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .navigationBarsPadding()
                .imePadding()
                .shadow(
                    elevation = if (p.isDark) 4.dp else 14.dp,
                    shape = sheetShape,
                    ambientColor = p.ambientShadow,
                    spotColor = p.spotShadow,
                    clip = false,
                )
                .background(p.surface, sheetShape)
                .border(
                    width = if (p.isDark) 1.dp else 0.5.dp,
                    color = p.cardRim,
                    shape = sheetShape,
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { /* absorb clicks */ },
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (initialMode) {
                    "reminder" -> {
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
                            placeholder = "Remind me to...",
                            focusRequester = focusRequester,
                            overrideChipLabel = manualLabel,
                        )
                    }

                    "jp" -> {
                        CherryInputField(
                            value = input,
                            onValueChange = { input = it },
                            placeholder = "Food item",
                            modifier = Modifier.focusRequester(focusRequester),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CherryInputField(
                                value = baseStr,
                                onValueChange = { baseStr = it },
                                placeholder = "Base",
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f),
                            )
                            CherryInputField(
                                value = servingsStr,
                                onValueChange = { servingsStr = it },
                                placeholder = "Servings",
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    "violation" -> {
                        CherryDropdown(
                            label = "Select rule",
                            selectedLabel = selectedRule?.name.orEmpty(),
                            items = rules,
                            itemLabel = { it.name },
                            onSelect = { selectedRule = it },
                        )
                        CherryInputField(
                            value = input,
                            onValueChange = { input = it },
                            placeholder = "Note (optional)...",
                            modifier = Modifier.focusRequester(focusRequester),
                        )
                    }

                    else -> {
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
                            placeholder = "Task name (e.g. Gym 7pm)",
                            focusRequester = focusRequester,
                            overrideChipLabel = manualLabel,
                        )
                    }
                }

                // Bottom Action Strip (Todoist-inspired floating pill row + #FF5252 send button)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (initialMode == "task") {
                        val tierShort = when (selectedTier) {
                            "Routine" -> "Routine"
                            "Should Do" -> "Should"
                            else -> "Must"
                        }
                        SegmentedPills(
                            options = listOf("Routine", "Must", "Should"),
                            selected = tierShort,
                            onSelect = { label ->
                                selectedTier = when (label) {
                                    "Routine" -> "Routine"
                                    "Should" -> "Should Do"
                                    else -> "Must Do"
                                }
                            },
                            modifier = Modifier.weight(1f),
                            activeColors = com.cherry.app.ui.components.CherrySliderColors.tierFilter(p.isDark),
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(p.iconButtonBg)
                                .clickable {
                                    dayMode = when (dayMode) {
                                        "Today" -> "Tomorrow"
                                        "Tomorrow" -> "All"
                                        else -> "Today"
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Text(dayMode, fontFamily = HostGrotesk, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = p.textPrimary)
                        }
                    } else if (initialMode == "reminder") {
                        Text(
                            text = "Pick time",
                            fontFamily = HostGrotesk,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = p.textSecondary,
                            modifier = Modifier
                                .weight(1f)
                                .clickable(onClick = openManualPicker),
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }

                    val canSubmit = if (initialMode == "violation") selectedRule != null else input.isNotBlank()
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (canSubmit) p.accent else p.iconButtonBg)
                            .clickable(enabled = canSubmit, onClick = submit),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = "Save",
                            tint = if (canSubmit) p.onAccent else p.textMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}
