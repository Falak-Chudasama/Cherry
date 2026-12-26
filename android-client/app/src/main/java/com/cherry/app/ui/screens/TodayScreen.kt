package com.cherry.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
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
import kotlinx.coroutines.delay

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
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val lazyListState = rememberLazyListState()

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
        if (tierFilter == "All") {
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
            byTier.filter { LocalRatingEngine.getEffectiveStatus(it, todayStr) == statusTab }
                .sortedBy { it.orderIndex }
        }
    }

    // Drag-and-drop reorder state (grouped strictly within same effective status, never into Done)
    var workingOrder by remember { mutableStateOf(filteredTasks) }
    var pendingOrderIds by remember { mutableStateOf<List<String>?>(null) }
    var draggingTaskId by remember { mutableStateOf<String?>(null) }
    var draggingStatus by remember { mutableStateOf<String?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var didOrderChange by remember { mutableStateOf(false) }
    var listBounds by remember { mutableStateOf<Rect?>(null) }
    var edgeAutoScrollVelocity by remember { mutableFloatStateOf(0f) }
    val itemHeights = remember { mutableStateMapOf<String, Float>() }
    val rowBoundsMap = remember { mutableStateMapOf<String, Rect>() }

    LaunchedEffect(filteredTasks, draggingTaskId) {
        if (draggingTaskId == null) {
            val filteredIds = filteredTasks.map { it.taskId }
            val pending = pendingOrderIds
            if (pending == null || filteredIds == pending || filteredIds.toSet() != pending.toSet()) {
                workingOrder = filteredTasks
                pendingOrderIds = null
            }
        }
    }

    val itemGapPx = with(density) { 12.dp.toPx() }
    val edgeZonePx = with(density) { 56.dp.toPx() }
    val maxScrollStepPx = with(density) { 6.dp.toPx() }

    val currentWorkingOrder by rememberUpdatedState(workingOrder)
    val currentTodayTasks by rememberUpdatedState(todayTasks)
    val currentTierFilter by rememberUpdatedState(tierFilter)
    val currentOnReorder by rememberUpdatedState(onReorderTasks)

    fun trySwapActiveItem() {
        val activeId = draggingTaskId ?: return
        val activeStatus = draggingStatus ?: return
        val list = workingOrder
        val currentIdx = list.indexOfFirst { it.taskId == activeId }
        if (currentIdx == -1) return
        val draggedHeight = itemHeights[activeId] ?: return

        // Move DOWN within same status group
        val nextIdx = currentIdx + 1
        if (nextIdx < list.size &&
            LocalRatingEngine.getEffectiveStatus(list[nextIdx], todayStr) == activeStatus
        ) {
            val nextHeight = itemHeights[list[nextIdx].taskId] ?: draggedHeight
            val threshold = (draggedHeight + nextHeight) / 2f + itemGapPx
            if (dragOffsetY > threshold) {
                val mutable = list.toMutableList()
                val tmp = mutable[nextIdx]
                mutable[nextIdx] = mutable[currentIdx]
                mutable[currentIdx] = tmp
                workingOrder = mutable
                dragOffsetY -= (nextHeight + itemGapPx)
                didOrderChange = true
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                return
            }
        }

        // Move UP within same status group
        val prevIdx = currentIdx - 1
        if (prevIdx >= 0 &&
            LocalRatingEngine.getEffectiveStatus(list[prevIdx], todayStr) == activeStatus
        ) {
            val prevHeight = itemHeights[list[prevIdx].taskId] ?: draggedHeight
            val threshold = (draggedHeight + prevHeight) / 2f + itemGapPx
            if (dragOffsetY < -threshold) {
                val mutable = list.toMutableList()
                val tmp = mutable[prevIdx]
                mutable[prevIdx] = mutable[currentIdx]
                mutable[currentIdx] = tmp
                workingOrder = mutable
                dragOffsetY += (prevHeight + itemGapPx)
                didOrderChange = true
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        }
    }

    fun updateEdgeScroll(fingerRootY: Float) {
        val b = listBounds
        edgeAutoScrollVelocity = if (b == null) {
            0f
        } else {
            when {
                fingerRootY > b.bottom - edgeZonePx -> {
                    val ratio = ((fingerRootY - (b.bottom - edgeZonePx)) / edgeZonePx).coerceIn(0.25f, 1f)
                    maxScrollStepPx * ratio
                }
                fingerRootY < b.top + edgeZonePx -> {
                    val ratio = (((b.top + edgeZonePx) - fingerRootY) / edgeZonePx).coerceIn(0.25f, 1f)
                    -maxScrollStepPx * ratio
                }
                else -> 0f
            }
        }
    }

    LaunchedEffect(draggingTaskId != null) {
        while (draggingTaskId != null) {
            val vel = edgeAutoScrollVelocity
            if (vel != 0f) {
                val consumed = lazyListState.scrollBy(vel)
                if (consumed != 0f) {
                    dragOffsetY += consumed
                    trySwapActiveItem()
                }
            }
            delay(16L)
        }
        edgeAutoScrollVelocity = 0f
    }

    fun finishDrag() {
        val changed = didOrderChange
        val subsetIds = currentWorkingOrder.map { it.taskId }
        draggingTaskId = null
        draggingStatus = null
        dragOffsetY = 0f
        didOrderChange = false
        edgeAutoScrollVelocity = 0f
        if (changed) {
            pendingOrderIds = subsetIds
            val finalIds = if (currentTierFilter == "All") {
                subsetIds
            } else {
                val subsetSet = subsetIds.toSet()
                val fullGrouped = currentTodayTasks.sortedWith(
                    compareBy<TaskEntity> {
                        when (LocalRatingEngine.getEffectiveStatus(it, todayStr)) {
                            "In progress" -> 0
                            "Not started" -> 1
                            else -> 2
                        }
                    }.thenBy { it.orderIndex }
                )
                val iter = subsetIds.iterator()
                fullGrouped.map { t ->
                    if (t.taskId in subsetSet && iter.hasNext()) iter.next() else t.taskId
                }
            }
            currentOnReorder(finalIds)
        }
    }

    val statusGroupCounts = remember(workingOrder, todayStr) {
        workingOrder.groupingBy { LocalRatingEngine.getEffectiveStatus(it, todayStr) }.eachCount()
    }

    LazyColumn(
        state = lazyListState,
        userScrollEnabled = draggingTaskId == null,
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
            .onGloballyPositioned { listBounds = it.boundsInRoot() },
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Date Header
        item(key = "header") {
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
            item(key = "notes") {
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
        item(key = "metrics") {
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
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = emeraldBg,
                    border = BorderStroke(1.dp, emeraldBorder),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(Icons.Rounded.Key, null, tint = emeraldFg, modifier = Modifier.size(12.dp))
                        Text("Quarter keys", fontFamily = HostGrotesk, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = emeraldFg.copy(alpha = 0.85f))
                        Text("$keysRemaining / $keysInitial", fontFamily = HostGrotesk, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = emeraldFg)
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
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(Icons.Rounded.Restaurant, null, tint = fg, modifier = Modifier.size(12.dp))
                        Text("JP Log", fontFamily = HostGrotesk, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = fg.copy(alpha = 0.85f))
                        Text("${LocalRatingEngine.stripTrailingZeros(jpUsed)} / ${LocalRatingEngine.stripTrailingZeros(jpLimit)}", fontFamily = HostGrotesk, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = fg)
                    }
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = roseBg,
                    border = BorderStroke(1.dp, roseBorder),
                    modifier = Modifier.clickable(onClick = onOpenViolation),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(Icons.Rounded.WarningAmber, null, tint = roseFg, modifier = Modifier.size(12.dp))
                        Text("Violations", fontFamily = HostGrotesk, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = roseFg.copy(alpha = 0.85f))
                        Text(violationsCount.toString(), fontFamily = HostGrotesk, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = roseFg)
                    }
                }
            }
        }

        // Color-accurate Draggable Tier Filter Pills
        item(key = "filters") {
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

        if (workingOrder.isEmpty()) {
            item(key = "empty") {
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
            items(workingOrder, key = { it.taskId }) { task ->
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
                val isDragging = draggingTaskId == task.taskId
                val canDrag = !isDone && (statusGroupCounts[effStatus] ?: 0) > 1
                val dragModifier = if (!isDragging) Modifier.animateItem() else Modifier

                val currentEffStatus by rememberUpdatedState(effStatus)
                val currentCanDrag by rememberUpdatedState(canDrag)

                TodayTaskRow(
                    task = task,
                    effectiveStatus = effStatus,
                    badge = badge,
                    isLockedShould = isLockedShould,
                    isAllMode = tierFilter == "All",
                    isDragging = isDragging,
                    dragOffsetY = if (isDragging) dragOffsetY else 0f,
                    modifier = dragModifier
                        .zIndex(if (isDragging) 10f else 0f)
                        .onSizeChanged { itemHeights[task.taskId] = it.height.toFloat() }
                        .onGloballyPositioned { rowBoundsMap[task.taskId] = it.boundsInRoot() }
                        .pointerInput(task.taskId) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { localOffset ->
                                    if (!currentCanDrag) return@detectDragGesturesAfterLongPress
                                    draggingTaskId = task.taskId
                                    draggingStatus = currentEffStatus
                                    dragOffsetY = 0f
                                    didOrderChange = false
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    val rowTop = rowBoundsMap[task.taskId]?.top ?: 0f
                                    updateEdgeScroll(rowTop + localOffset.y)
                                },
                                onDrag = { change, dragAmount ->
                                    if (draggingTaskId != task.taskId) return@detectDragGesturesAfterLongPress
                                    change.consume()
                                    dragOffsetY += dragAmount.y
                                    trySwapActiveItem()
                                    val rowTop = rowBoundsMap[task.taskId]?.top ?: 0f
                                    updateEdgeScroll(rowTop + change.position.y)
                                },
                                onDragEnd = {
                                    if (draggingTaskId == task.taskId) finishDrag()
                                },
                                onDragCancel = {
                                    if (draggingTaskId == task.taskId) finishDrag()
                                },
                            )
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
    isDragging: Boolean,
    dragOffsetY: Float,
    modifier: Modifier = Modifier,
    onPrimaryAction: () -> Unit,
    onClick: () -> Unit,
) {
    val p = LocalCherryPalette.current
    val isDone = effectiveStatus == "Done"
    val subtasks = remember(task.subtasksJson) { JsonCodecs.decodeSubtasks(task.subtasksJson) }
    val doneSub = subtasks.count { it.is_completed }
    val liftElevation by animateDpAsState(if (isDragging) 10.dp else 0.dp, tween(140), label = "dragElev")

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (isDragging) p.surfaceElevated else p.surface,
        border = BorderStroke(
            if (isDragging) 1.5.dp else 1.dp,
            when {
                isDragging -> p.accent
                effectiveStatus == "In progress" -> p.accent.copy(alpha = 0.25f)
                else -> p.border
            },
        ),
        shadowElevation = liftElevation,
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                translationY = dragOffsetY
                scaleX = if (isDragging) 1.02f else 1f
                scaleY = if (isDragging) 1.02f else 1f
            }
            .clickable(enabled = !isDragging, onClick = onClick),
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
                    .clickable(enabled = !isDone && !isLockedShould && !isDragging, onClick = onPrimaryAction),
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
        }
    }
}
