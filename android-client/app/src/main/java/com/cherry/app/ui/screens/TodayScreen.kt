package com.cherry.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.WarningAmber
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cherry.app.data.local.JsonCodecs
import com.cherry.app.data.local.PeriodEntity
import com.cherry.app.data.local.TaskEntity
import com.cherry.app.domain.CherryCalendar
import com.cherry.app.domain.LocalRatingEngine
import com.cherry.app.ui.components.DaysLeftPill
import com.cherry.app.ui.components.MetricPill
import com.cherry.app.ui.components.SegmentedPills
import com.cherry.app.ui.components.TierDot
import com.cherry.app.ui.theme.HostGrotesk
import com.cherry.app.ui.theme.LocalCherryPalette
import com.cherry.app.ui.theme.Newsreader

@Composable
fun TodayScreen(
    period: PeriodEntity?,
    periodTasks: List<TaskEntity>,
    jpUsed: Double,
    violationsCount: Int,
    onSetTaskStatus: (TaskEntity, String) -> Unit,
    onEditTask: (TaskEntity) -> Unit,
    onReorderTasks: (List<String>) -> Unit,
    onOpenJp: () -> Unit,
    onOpenViolation: () -> Unit,
    onEditNotes: () -> Unit,
) {
    val p = LocalCherryPalette.current
    val today = remember { CherryCalendar.todayLocal() }
    val todayStr = remember(today) { CherryCalendar.formatDate(today) }
    val (_, currentPid) = remember { CherryCalendar.getPeriodForDay(today) }
    val meta = remember(currentPid) { CherryCalendar.parsePeriodMeta(currentPid) }
    val dayNum = remember(today) { CherryCalendar.getDayNumberInPeriod(today) }

    var tierFilter by remember { mutableStateOf("All") }
    var statusTab by remember { mutableStateOf("Not started") }

    val todayTasks = remember(periodTasks, dayNum, meta.totalDays) {
        periodTasks.filter { LocalRatingEngine.isScheduledOnDay(it, dayNum, meta.totalDays) }
    }

    val openMustsExist = remember(todayTasks) {
        todayTasks.any { it.tier.equals("Must Do", ignoreCase = true) && it.status != "Done" }
    }

    val noticeItems = remember(period?.noticeItemsJson) {
        JsonCodecs.decodeNoteItems(period?.noticeItemsJson)
    }

    val keysRemaining = period?.remainingKeys ?: 3
    val keysInitial = period?.initialKeys ?: 3
    val jpLimit = period?.jpLimit ?: 50.0
    val jpOver = jpUsed > jpLimit

    val filteredTasks = remember(todayTasks, tierFilter, statusTab, todayStr) {
        val byTier = when (tierFilter) {
            "Routine" -> todayTasks.filter { it.tier.equals("Routine", ignoreCase = true) }
            "Must" -> todayTasks.filter { it.tier.equals("Must Do", ignoreCase = true) }
            "Should" -> todayTasks.filter { it.tier.equals("Should Do", ignoreCase = true) }
            else -> todayTasks
        }
        val list = if (tierFilter == "All") {
            // In All view, group In progress -> Not started -> Done (sorted within group by orderIndex)
            byTier.sortedWith(
                compareBy<TaskEntity> {
                    when (LocalRatingEngine.getEffectiveStatus(it, todayStr)) {
                        "In progress" -> 0
                        "Not started" -> 1
                        else -> 2
                    }
                }.thenBy { it.orderIndex }
            )
        } else {
            byTier.filter { LocalRatingEngine.getEffectiveStatus(it, todayStr) == statusTab }.sortedBy { it.orderIndex }
        }
        list
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Date Header
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = CherryCalendar.formatHeaderDate(today),
                    fontFamily = Newsreader,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Medium,
                    color = p.textPrimary,
                )
                Text(
                    text = "${meta.label} · Day $dayNum of ${meta.totalDays}",
                    fontFamily = HostGrotesk,
                    fontSize = 12.5.sp,
                    color = p.textMuted,
                )
            }
        }

        // Pinned Notes Card (only visible when notes exist)
        if (noticeItems.isNotEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = p.surface,
                    border = BorderStroke(1.dp, p.borderStrong),
                    modifier = Modifier
                        .widthIn(max = 380.dp)
                        .clickable(onClick = onEditNotes),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PushPin,
                                contentDescription = null,
                                tint = p.accent,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = "Notes",
                                fontFamily = HostGrotesk,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = p.textSecondary,
                            )
                        }
                        noticeItems.forEach { n ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("•", color = p.textMuted, fontSize = 13.sp)
                                Text(
                                    text = n.text,
                                    fontFamily = HostGrotesk,
                                    fontSize = 13.sp,
                                    color = p.textPrimary,
                                    lineHeight = 18.sp,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Q Keys, JP Log, Violations — subtle distinct pills
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MetricPill(
                    label = "Q Keys",
                    value = "$keysRemaining / $keysInitial",
                    tint = if (keysRemaining == 0) p.accent else p.warning,
                    bgTint = if (keysRemaining == 0) p.accentSoft else p.warningSoft,
                    modifier = Modifier.clickable(onClick = onOpenViolation),
                )
                MetricPill(
                    label = "JP Log",
                    value = "${LocalRatingEngine.stripTrailingZeros(jpUsed)} / ${LocalRatingEngine.stripTrailingZeros(jpLimit)}",
                    tint = if (jpOver) p.accent else p.info,
                    bgTint = if (jpOver) p.accentSoft else p.infoSoft,
                    modifier = Modifier.clickable(onClick = onOpenJp),
                )
                MetricPill(
                    label = "Violations",
                    value = violationsCount.toString(),
                    tint = if (violationsCount > 0) p.accent else p.textSecondary,
                    bgTint = if (violationsCount > 0) p.accentSoft else p.pillBg,
                    modifier = Modifier.clickable(onClick = onOpenViolation),
                )
            }
        }

        // Quick Log Chips (slim monochrome)
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = p.surface,
                    border = BorderStroke(1.dp, p.border),
                    modifier = Modifier.clickable(onClick = onOpenJp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(Icons.Rounded.Restaurant, null, tint = p.textSecondary, modifier = Modifier.size(14.dp))
                        Text("Log JP", fontFamily = HostGrotesk, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = p.textSecondary)
                    }
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = p.surface,
                    border = BorderStroke(1.dp, p.border),
                    modifier = Modifier.clickable(onClick = onOpenViolation),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(Icons.Rounded.WarningAmber, null, tint = p.textSecondary, modifier = Modifier.size(14.dp))
                        Text("Violation", fontFamily = HostGrotesk, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = p.textSecondary)
                    }
                }
            }
        }

        // Tier Filter Pills
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SegmentedPills(
                    options = listOf("All", "Routine", "Must", "Should"),
                    selected = tierFilter,
                    onSelect = { tierFilter = it },
                )
                AnimatedVisibility(visible = tierFilter != "All") {
                    SegmentedPills(
                        options = listOf("Not started", "In progress", "Done"),
                        selected = statusTab,
                        onSelect = { statusTab = it },
                    )
                }
            }
        }

        if (filteredTasks.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 36.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (tierFilter == "All") "No tasks scheduled today" else "Nothing in $statusTab",
                        fontFamily = HostGrotesk,
                        fontSize = 13.5.sp,
                        color = p.textMuted,
                    )
                }
            }
        } else {
            itemsIndexed(filteredTasks, key = { _, t -> t.taskId }) { idx, task ->
                val effStatus = LocalRatingEngine.getEffectiveStatus(task, todayStr)
                val isDone = effStatus == "Done"
                val isLockedShould = openMustsExist &&
                    task.tier.equals("Should Do", ignoreCase = true) &&
                    !isDone
                val daysList = remember(task.scheduledDaysJson) { JsonCodecs.decodeIntList(task.scheduledDaysJson) }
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
                val canReorder = tierFilter == "All" && effStatus == "Not started"
                val sameGroupPrev = canReorder && idx > 0 && LocalRatingEngine.getEffectiveStatus(filteredTasks[idx - 1], todayStr) == "Not started"
                val sameGroupNext = canReorder && idx < filteredTasks.lastIndex && LocalRatingEngine.getEffectiveStatus(filteredTasks[idx + 1], todayStr) == "Not started"

                TodayTaskRow(
                    task = task,
                    effectiveStatus = effStatus,
                    badge = badge,
                    isLockedShould = isLockedShould,
                    isAllMode = tierFilter == "All",
                    showMoveUp = sameGroupPrev,
                    showMoveDown = sameGroupNext,
                    onMoveUp = {
                        val mutable = filteredTasks.map { it.taskId }.toMutableList()
                        val tmp = mutable[idx - 1]
                        mutable[idx - 1] = mutable[idx]
                        mutable[idx] = tmp
                        onReorderTasks(mutable)
                    },
                    onMoveDown = {
                        val mutable = filteredTasks.map { it.taskId }.toMutableList()
                        val tmp = mutable[idx + 1]
                        mutable[idx + 1] = mutable[idx]
                        mutable[idx] = tmp
                        onReorderTasks(mutable)
                    },
                    onPrimaryAction = {
                        if (isDone) return@TodayTaskRow
                        if (tierFilter == "All") {
                            onSetTaskStatus(task, "Done")
                        } else {
                            val next = when (effStatus) {
                                "Not started" -> "In progress"
                                "In progress" -> "Done"
                                else -> "Done"
                            }
                            onSetTaskStatus(task, next)
                        }
                    },
                    onClick = { onEditTask(task) },
                )
            }
        }
    }
}

@Composable
private fun TodayTaskRow(
    task: TaskEntity,
    effectiveStatus: String,
    badge: com.cherry.app.domain.DaysLeftBadge?,
    isLockedShould: Boolean,
    isAllMode: Boolean,
    showMoveUp: Boolean,
    showMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onPrimaryAction: () -> Unit,
    onClick: () -> Unit,
) {
    val p = LocalCherryPalette.current
    val isDone = effectiveStatus == "Done"
    val subtasks = remember(task.subtasksJson) { JsonCodecs.decodeSubtasks(task.subtasksJson) }
    val doneSub = subtasks.count { it.is_completed }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = p.surface,
        border = BorderStroke(
            1.dp,
            if (effectiveStatus == "In progress") p.accent.copy(alpha = 0.25f) else p.border,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Checkbox / Lock
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            isDone -> p.positiveSoft
                            isLockedShould -> p.pillBg
                            else -> Color.Transparent
                        }
                    )
                    .border(
                        1.4.dp,
                        when {
                            isDone -> p.positive
                            isLockedShould -> p.borderStrong
                            effectiveStatus == "In progress" -> p.accent
                            else -> p.borderStrong
                        },
                        CircleShape,
                    )
                    .clickable(enabled = !isDone && !isLockedShould, onClick = onPrimaryAction),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    isDone -> Icon(Icons.Rounded.Check, null, tint = p.positive, modifier = Modifier.size(14.dp))
                    isLockedShould -> Icon(Icons.Rounded.Lock, null, tint = p.textMuted, modifier = Modifier.size(11.dp))
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TierDot(task.tier)
                    Text(
                        text = task.title,
                        fontFamily = HostGrotesk,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (isDone) p.textMuted else p.textPrimary,
                        textDecoration = if (isDone) TextDecoration.LineThrough else TextDecoration.None,
                        modifier = Modifier.weight(1f, fill = false),
                        maxLines = 2,
                    )
                }
                if (badge != null || subtasks.isNotEmpty() || (!isAllMode && effectiveStatus != "Done") || effectiveStatus == "In progress") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (effectiveStatus == "In progress") {
                            Text(
                                text = "In progress",
                                fontFamily = HostGrotesk,
                                fontSize = 11.sp,
                                color = p.accent,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        if (badge != null) DaysLeftPill(badge)
                        if (subtasks.isNotEmpty()) {
                            Text(
                                text = "$doneSub/${subtasks.size}",
                                fontFamily = HostGrotesk,
                                fontSize = 11.sp,
                                color = p.textMuted,
                            )
                        }
                    }
                }
            }

            if (showMoveUp || showMoveDown) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (showMoveUp) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(p.surfaceElevated)
                                .clickable(onClick = onMoveUp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.ArrowUpward, "Move up", tint = p.textMuted, modifier = Modifier.size(13.dp))
                        }
                    }
                    if (showMoveDown) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(p.surfaceElevated)
                                .clickable(onClick = onMoveDown),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.ArrowDownward, "Move down", tint = p.textMuted, modifier = Modifier.size(13.dp))
                        }
                    }
                }
            }
        }
    }
}
