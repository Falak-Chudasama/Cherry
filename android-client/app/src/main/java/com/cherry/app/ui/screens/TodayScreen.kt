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
import androidx.compose.material.icons.rounded.Key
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
import com.cherry.app.ui.components.CherrySliderColors
import com.cherry.app.ui.components.DaysLeftPill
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
                    text = "${meta.label} · Day $dayNum",
                    fontFamily = HostGrotesk,
                    fontSize = 12.5.sp,
                    color = p.textMuted,
                )
            }
        }

        // Pinned Notes Card (full width end-to-end, hidden when empty)
        if (noticeItems.isNotEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = p.surface,
                    border = BorderStroke(1.dp, p.borderStrong),
                    modifier = Modifier
                        .fillMaxWidth()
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

        // Quarter keys, JP Log, Violations — exact webapp styling (emerald / amber / rose)
        item {
            val emeraldFg = if (p.isDark) Color(0xFF6EE7B7) else Color(0xFF059669)
            val emeraldBg = if (p.isDark) Color(0x1A10B981) else Color(0xB3ECFDF5)
            val emeraldBorder = if (p.isDark) Color(0x3310B981) else Color(0xB3A7F3D0)

            val amberFg = if (p.isDark) Color(0xFFFCD34D) else Color(0xFFD97706)
            val amberBg = if (p.isDark) Color(0x1AF59E0B) else Color(0xBFFFBEB)
            val amberBorder = if (p.isDark) Color(0x33F59E0B) else Color(0xB3FDE68A)

            val roseFg = if (p.isDark) Color(0xFFFDA4AF) else Color(0xFFE11D48)
            val roseBg = if (p.isDark) Color(0x1AF43F5E) else Color(0xB3FFF1F2)
            val roseBorder = if (p.isDark) Color(0x33F43F5E) else Color(0xCCFECDD3)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = emeraldBg,
                    border = BorderStroke(1.dp, emeraldBorder),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(Icons.Rounded.Key, null, tint = emeraldFg, modifier = Modifier.size(13.dp))
                        Text("Quarter keys", fontFamily = HostGrotesk, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = emeraldFg.copy(alpha = 0.85f))
                        Text("$keysRemaining / $keysInitial", fontFamily = HostGrotesk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = emeraldFg)
                    }
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (jpOver) roseBg else amberBg,
                    border = BorderStroke(1.dp, if (jpOver) roseBorder else amberBorder),
                    modifier = Modifier.clickable(onClick = onOpenJp),
                ) {
                    val fg = if (jpOver) roseFg else amberFg
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(Icons.Rounded.Restaurant, null, tint = fg, modifier = Modifier.size(13.dp))
                        Text("JP Log", fontFamily = HostGrotesk, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = fg.copy(alpha = 0.85f))
                        Text("${LocalRatingEngine.stripTrailingZeros(jpUsed)} / ${LocalRatingEngine.stripTrailingZeros(jpLimit)}", fontFamily = HostGrotesk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = fg)
                    }
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = roseBg,
                    border = BorderStroke(1.dp, roseBorder),
                    modifier = Modifier.clickable(onClick = onOpenViolation),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(Icons.Rounded.WarningAmber, null, tint = roseFg, modifier = Modifier.size(13.dp))
                        Text("Violations", fontFamily = HostGrotesk, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = roseFg.copy(alpha = 0.85f))
                        Text(violationsCount.toString(), fontFamily = HostGrotesk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = roseFg)
                    }
                }
            }
        }

        // Color-accurate Tier Filter Pills
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SegmentedPills(
                    options = listOf("All", "Routine", "Must", "Should"),
                    selected = tierFilter,
                    onSelect = { tierFilter = it },
                    activeColors = CherrySliderColors.TIER_FILTER,
                )
                AnimatedVisibility(visible = tierFilter != "All") {
                    SegmentedPills(
                        options = listOf("Not started", "In progress", "Done"),
                        selected = statusTab,
                        onSelect = { statusTab = it },
                        activeColors = CherrySliderColors.STATUS,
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
