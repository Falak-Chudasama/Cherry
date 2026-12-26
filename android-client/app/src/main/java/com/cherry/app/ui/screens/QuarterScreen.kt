package com.cherry.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cherry.app.data.local.JpEntryEntity
import com.cherry.app.data.local.JsonCodecs
import com.cherry.app.data.local.NoteItem
import com.cherry.app.data.local.PeriodEntity
import com.cherry.app.data.local.TaskEntity
import com.cherry.app.data.local.ViolationEntity
import com.cherry.app.domain.CherryCalendar
import com.cherry.app.domain.LocalRatingEngine
import com.cherry.app.ui.components.CherryInputField
import com.cherry.app.ui.components.DaysLeftPill
import com.cherry.app.ui.components.SegmentedPills
import com.cherry.app.ui.components.TierDot
import com.cherry.app.ui.theme.HostGrotesk
import com.cherry.app.ui.theme.LocalCherryPalette
import com.cherry.app.ui.theme.Newsreader
import java.util.UUID

@Composable
fun QuarterScreen(
    periodId: String,
    period: PeriodEntity?,
    tasks: List<TaskEntity>,
    jpEntries: List<JpEntryEntity>,
    violations: List<ViolationEntity>,
    onChangePeriod: (String) -> Unit,
    onAddTaskForPeriod: (String, Int?) -> Unit,
    onEditTask: (TaskEntity) -> Unit,
    onSaveBoard: (String, List<NoteItem>, List<NoteItem>, String) -> Unit,
) {
    val p = LocalCherryPalette.current
    val meta = remember(periodId) { CherryCalendar.parsePeriodMeta(periodId) }
    val today = remember { CherryCalendar.todayLocal() }

    // Default to All Days per user preference
    var selectedDay by remember(periodId) { mutableStateOf<Int?>(null) }
    var statusTab by remember { mutableStateOf("Not started") }

    var noticeInput by remember { mutableStateOf("") }
    var insightInput by remember { mutableStateOf("") }
    var noticeItems by remember(periodId) { mutableStateOf(JsonCodecs.decodeNoteItems(period?.noticeItemsJson)) }
    var insightItems by remember(periodId) { mutableStateOf(JsonCodecs.decodeNoteItems(period?.insightItemsJson)) }
    var summaryText by remember(periodId) { mutableStateOf(period?.summaryNotes.orEmpty()) }

    LaunchedEffect(period?.noticeItemsJson, period?.insightItemsJson, period?.summaryNotes) {
        if (period != null) {
            noticeItems = JsonCodecs.decodeNoteItems(period.noticeItemsJson)
            insightItems = JsonCodecs.decodeNoteItems(period.insightItemsJson)
            summaryText = period.summaryNotes
        }
    }

    val statusDateStr = remember(selectedDay, meta, today) {
        if (selectedDay == null) {
            CherryCalendar.formatDate(today)
        } else {
            CherryCalendar.formatDate(meta.startDate.plusDays((selectedDay!! - 1).toLong()))
        }
    }

    val visibleTasks = remember(tasks, selectedDay, statusTab, meta.totalDays, statusDateStr) {
        tasks.filter { t ->
            LocalRatingEngine.getEffectiveStatus(t, statusDateStr) == statusTab && (
                selectedDay == null || LocalRatingEngine.isScheduledOnDay(t, selectedDay!!, meta.totalDays)
            )
        }.sortedBy { it.orderIndex }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Segmented Period Switcher: ‹ | label · date range | ›
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(p.surface)
                    .border(1.dp, p.borderStrong, RoundedCornerShape(10.dp)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clickable { onChangePeriod(CherryCalendar.getAdjacentPeriodId(periodId, -1)) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.ChevronLeft, "Previous period", tint = p.textSecondary, modifier = Modifier.size(20.dp))
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = meta.label,
                        fontFamily = Newsreader,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Medium,
                        color = p.textPrimary,
                    )
                    Text(
                        text = meta.dateRange,
                        fontFamily = HostGrotesk,
                        fontSize = 11.5.sp,
                        color = p.textMuted,
                    )
                }
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clickable { onChangePeriod(CherryCalendar.getAdjacentPeriodId(periodId, +1)) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.ChevronRight, "Next period", tint = p.textSecondary, modifier = Modifier.size(20.dp))
                }
            }
        }

        // Day Filter Slider (Default: All)
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DayChip("All", selectedDay == null) { selectedDay = null }
                for (d in 1..meta.totalDays) {
                    val date = meta.startDate.plusDays((d - 1).toLong())
                    val isToday = date == today
                    DayChip(
                        label = if (isToday) "D$d •" else "D$d",
                        selected = selectedDay == d,
                        onClick = { selectedDay = d },
                    )
                }
            }
        }

        // Status Tabs + Add future task
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SegmentedPills(
                    options = listOf("Not started", "In progress", "Done"),
                    selected = statusTab,
                    onSelect = { statusTab = it },
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(50))
                        .background(p.accent)
                        .clickable { onAddTaskForPeriod(periodId, selectedDay) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Add, "Add task to period", tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(18.dp))
                }
            }
        }

        if (visibleTasks.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "No tasks in $statusTab",
                        fontFamily = HostGrotesk,
                        fontSize = 13.sp,
                        color = p.textMuted,
                    )
                }
            }
        } else {
            items(visibleTasks, key = { it.taskId }) { task ->
                val daysList = remember(task.scheduledDaysJson) { JsonCodecs.decodeIntList(task.scheduledDaysJson) }
                val effStatus = LocalRatingEngine.getEffectiveStatus(task, statusDateStr)
                val badge = remember(task.tier, effStatus, task.periodId, daysList, task.targetDate, today) {
                    CherryCalendar.getDaysLeftBadge(
                        tier = task.tier,
                        status = effStatus,
                        periodId = task.periodId,
                        scheduledDays = daysList,
                        targetDate = task.targetDate,
                        today = today,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = p.surface,
                    border = BorderStroke(1.dp, p.border),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onEditTask(task) },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                    ) {
                        TierDot(task.tier)
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = task.title,
                                fontFamily = HostGrotesk,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (effStatus == "Done") p.textMuted else p.textPrimary,
                                textDecoration = if (effStatus == "Done") TextDecoration.LineThrough else TextDecoration.None,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = task.tier,
                                    fontFamily = HostGrotesk,
                                    fontSize = 11.sp,
                                    color = p.textMuted,
                                )
                                if (badge != null) DaysLeftPill(badge)
                            }
                        }
                    }
                }
            }
        }

        // Notes / Insights / Summary Board
        item {
            Spacer(Modifier.height(4.dp))
            BoardListCard(
                title = "Notes",
                placeholder = "Add a pinned note...",
                items = noticeItems,
                input = noticeInput,
                onInputChange = { noticeInput = it },
                onAdd = {
                    val text = noticeInput.trim()
                    if (text.isNotEmpty()) {
                        val updated = noticeItems + NoteItem(UUID.randomUUID().toString(), text, JsonCodecs.nowUtcIso())
                        noticeItems = updated
                        noticeInput = ""
                        onSaveBoard(periodId, updated, insightItems, summaryText)
                    }
                },
                onRemove = { id ->
                    val updated = noticeItems.filterNot { it.id == id }
                    noticeItems = updated
                    onSaveBoard(periodId, updated, insightItems, summaryText)
                },
            )
        }

        item {
            BoardListCard(
                title = "Insights",
                placeholder = "Add an observation...",
                items = insightItems,
                input = insightInput,
                onInputChange = { insightInput = it },
                onAdd = {
                    val text = insightInput.trim()
                    if (text.isNotEmpty()) {
                        val updated = insightItems + NoteItem(UUID.randomUUID().toString(), text, JsonCodecs.nowUtcIso())
                        insightItems = updated
                        insightInput = ""
                        onSaveBoard(periodId, noticeItems, updated, summaryText)
                    }
                },
                onRemove = { id ->
                    val updated = insightItems.filterNot { it.id == id }
                    insightItems = updated
                    onSaveBoard(periodId, noticeItems, updated, summaryText)
                },
            )
        }

        item {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = p.surface,
                border = BorderStroke(1.dp, p.border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Summary",
                            fontFamily = HostGrotesk,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = p.textPrimary,
                        )
                        Text(
                            text = "Save",
                            fontFamily = HostGrotesk,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = p.accent,
                            modifier = Modifier.clickable {
                                onSaveBoard(periodId, noticeItems, insightItems, summaryText)
                            },
                        )
                    }
                    CherryInputField(
                        value = summaryText,
                        onValueChange = { summaryText = it },
                        placeholder = "Write period wrap-up...",
                        singleLine = false,
                        minLines = 3,
                    )
                }
            }
        }

        // JP & Violation Logs
        if (jpEntries.isNotEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = p.surface,
                    border = BorderStroke(1.dp, p.border),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("JP Log", fontFamily = HostGrotesk, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.textPrimary)
                        jpEntries.forEach { entry ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "${entry.foodItem} · ${entry.dateStr.takeLast(5)}",
                                    fontFamily = HostGrotesk,
                                    fontSize = 12.5.sp,
                                    color = p.textSecondary,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "+${LocalRatingEngine.stripTrailingZeros(entry.jpValue)}",
                                    fontFamily = HostGrotesk,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (entry.exceededLimit) p.accent else p.info,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (violations.isNotEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = p.surface,
                    border = BorderStroke(1.dp, p.border),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Violations", fontFamily = HostGrotesk, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.textPrimary)
                        violations.forEach { v ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = v.ruleName,
                                    fontFamily = HostGrotesk,
                                    fontSize = 12.5.sp,
                                    color = p.textSecondary,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = if (v.qkSpent > 0) "-1 QK" else "-${LocalRatingEngine.stripTrailingZeros(v.ratingPenalty)}",
                                    fontFamily = HostGrotesk,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = p.accent,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DayChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val p = LocalCherryPalette.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) p.textPrimary else p.surface)
            .border(1.dp, if (selected) p.textPrimary else p.border, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            fontFamily = HostGrotesk,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = if (selected) p.bg else p.textSecondary,
        )
    }
}

@Composable
private fun BoardListCard(
    title: String,
    placeholder: String,
    items: List<NoteItem>,
    input: String,
    onInputChange: (String) -> Unit,
    onAdd: () -> Unit,
    onRemove: (String) -> Unit,
) {
    val p = LocalCherryPalette.current
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = p.surface,
        border = BorderStroke(1.dp, p.border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = title,
                fontFamily = HostGrotesk,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = p.textPrimary,
            )
            items.forEach { n ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("•", color = p.textMuted, fontSize = 13.sp)
                    Text(
                        text = n.text,
                        fontFamily = HostGrotesk,
                        fontSize = 13.sp,
                        color = p.textSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Remove",
                        tint = p.textMuted,
                        modifier = Modifier
                            .size(16.dp)
                            .clickable { onRemove(n.id) },
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CherryInputField(
                    value = input,
                    onValueChange = onInputChange,
                    placeholder = placeholder,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(p.pillBg)
                        .clickable(onClick = onAdd),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Add, "Add", tint = p.textPrimary, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}
