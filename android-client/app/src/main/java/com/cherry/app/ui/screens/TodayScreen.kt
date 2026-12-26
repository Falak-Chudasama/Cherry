package com.cherry.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cherry.app.data.local.JsonCodecs
import com.cherry.app.data.local.PeriodEntity
import com.cherry.app.data.local.TaskEntity
import com.cherry.app.domain.CherryCalendar
import com.cherry.app.domain.DaysLeftBadge
import com.cherry.app.domain.LocalRatingEngine
import com.cherry.app.ui.components.CherryButton
import com.cherry.app.ui.components.CherryButtonVariant
import com.cherry.app.ui.components.DaysLeftPill
import com.cherry.app.ui.theme.CherryPalette
import com.cherry.app.ui.theme.LocalCherryPalette
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.temporal.ChronoUnit

private fun dueUrgencyDays(task: TaskEntity, today: LocalDate): Long {
    if (task.tier.equals("Routine", ignoreCase = true)) return Long.MAX_VALUE
    val days = JsonCodecs.decodeIntList(task.scheduledDaysJson)
    val last = CherryCalendar.getTaskLastDate(task.periodId, days, task.targetDate)
    return ChronoUnit.DAYS.between(today, last)
}

private fun tierColorFor(tier: String, p: CherryPalette): Color = when (tier.lowercase()) {
    "must do", "must" -> p.tierMust
    "routine" -> p.tierRoutine
    else -> p.tierShould
}

private fun tierShortLabel(tier: String): String = when (tier.lowercase()) {
    "must do", "must" -> "Must"
    "routine" -> "Routine"
    else -> "Should"
}

private val CardShape20 = RoundedCornerShape(20.dp)
private val TopRowShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
private val BottomRowShape = RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp)
private val FlatRowShape = RoundedCornerShape(0.dp)

private class TodayDragRefs {
    var listBounds: Rect? = null
    val itemHeights = HashMap<String, Float>()
    val rowBoundsMap = HashMap<String, Rect>()
}

private fun Modifier.airbnbCardSurface(
    p: CherryPalette,
    shape: Shape,
    lightElevationDp: Float = 4f,
): Modifier = this
    .shadow(
        elevation = if (p.isDark) 0.dp else lightElevationDp.dp,
        shape = shape,
        ambientColor = p.ambientShadow,
        spotColor = p.spotShadow,
        clip = false,
    )
    .background(p.surface, shape)
    .border(
        width = if (p.isDark) 1.dp else 0.5.dp,
        color = p.cardRim,
        shape = shape,
    )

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
    onAddTask: (() -> Unit)? = null,
    onShowMessage: ((String) -> Unit)? = null,
) {
    val p = LocalCherryPalette.current
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val lazyListState = rememberLazyListState()

    // Keep date fresh across midnight without showing a day-ending timer.
    var today by remember { mutableStateOf(CherryCalendar.todayLocal()) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                today = CherryCalendar.todayLocal()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L)
            val freshToday = CherryCalendar.todayLocal()
            if (freshToday != today) today = freshToday
        }
    }

    val todayStr = remember(today) { CherryCalendar.formatDate(today) }
    val (_, currentPid) = remember(today) { CherryCalendar.getPeriodForDay(today) }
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

    // Avoid flashing wrong key counts before Room emits or during Surplus periods.
    val keysDisplay = remember(period) {
        if (period == null) "—" else "${period.remainingKeys}/${period.initialKeys}"
    }
    val jpLimit = period?.jpLimit ?: 50.0
    val jpOver = jpUsed > jpLimit
    val jpRatio = if (jpLimit > 0.0) (jpUsed / jpLimit).toFloat().coerceIn(0f, 1f) else 0f

    val urgencyById = remember(todayTasks, today) {
        HashMap<String, Long>(todayTasks.size).apply {
            todayTasks.forEach { put(it.taskId, dueUrgencyDays(it, today)) }
        }
    }

    val filteredTasks = remember(todayTasks, urgencyById, tierFilter, statusTab, todayStr) {
        val byTier = when (tierFilter) {
            "Routine" -> todayTasks.filter { it.tier.equals("Routine", ignoreCase = true) }
            "Must" -> todayTasks.filter { it.tier.equals("Must Do", ignoreCase = true) }
            "Should" -> todayTasks.filter { it.tier.equals("Should Do", ignoreCase = true) }
            else -> todayTasks
        }
        if (tierFilter == "All") {
            byTier.sortedWith(
                compareBy<TaskEntity> {
                    when (LocalRatingEngine.getEffectiveStatus(it, todayStr)) {
                        "In progress" -> 0
                        "Not started" -> 1
                        else -> 2
                    }
                }.thenBy { urgencyById[it.taskId] ?: Long.MAX_VALUE }
                    .thenBy { it.orderIndex }
            )
        } else {
            byTier.filter { LocalRatingEngine.getEffectiveStatus(it, todayStr) == statusTab }
                .sortedWith(
                    compareBy<TaskEntity> { urgencyById[it.taskId] ?: Long.MAX_VALUE }
                        .thenBy { it.orderIndex }
                )
        }
    }

    // Plain non-observable geometry refs eliminate recomposition storms while scrolling.
    var workingOrder by remember { mutableStateOf(filteredTasks) }
    var pendingOrderIds by remember { mutableStateOf<List<String>?>(null) }
    var draggingTaskId by remember { mutableStateOf<String?>(null) }
    var draggingStatus by remember { mutableStateOf<String?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var didOrderChange by remember { mutableStateOf(false) }
    val dragRefs = remember { TodayDragRefs() }
    var edgeAutoScrollVelocity by remember { mutableFloatStateOf(0f) }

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

    // Rows inside the unified Level 1 card are separated by a 1dp inset HorizontalDivider.
    val itemGapPx = with(density) { 1.dp.toPx() }
    val edgeZonePx = with(density) { 56.dp.toPx() }
    val maxScrollStepPx = with(density) { 6.dp.toPx() }

    val currentWorkingOrder by rememberUpdatedState(workingOrder)
    val currentTodayTasks by rememberUpdatedState(todayTasks)
    val currentTierFilter by rememberUpdatedState(tierFilter)
    val currentTodayStr by rememberUpdatedState(todayStr)
    val currentOnReorder by rememberUpdatedState(onReorderTasks)

    fun dispatchOrder(subsetIds: List<String>) {
        pendingOrderIds = subsetIds
        val finalIds = if (currentTierFilter == "All") {
            subsetIds
        } else {
            val subsetSet = subsetIds.toSet()
            val fullGrouped = currentTodayTasks.sortedWith(
                compareBy<TaskEntity> {
                    when (LocalRatingEngine.getEffectiveStatus(it, currentTodayStr)) {
                        "In progress" -> 0
                        "Not started" -> 1
                        else -> 2
                    }
                }.thenBy { dueUrgencyDays(it, today) }
                    .thenBy { it.orderIndex }
            )
            val iter = subsetIds.iterator()
            fullGrouped.map { t ->
                if (t.taskId in subsetSet && iter.hasNext()) iter.next() else t.taskId
            }
        }
        currentOnReorder(finalIds)
    }

    fun trySwapActiveItem() {
        val activeId = draggingTaskId ?: return
        val activeStatus = draggingStatus ?: return
        val list = workingOrder
        val currentIdx = list.indexOfFirst { it.taskId == activeId }
        if (currentIdx == -1) return
        val draggedHeight = dragRefs.itemHeights[activeId] ?: return

        val nextIdx = currentIdx + 1
        if (nextIdx < list.size &&
            LocalRatingEngine.getEffectiveStatus(list[nextIdx], currentTodayStr) == activeStatus
        ) {
            val nextHeight = dragRefs.itemHeights[list[nextIdx].taskId] ?: draggedHeight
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

        val prevIdx = currentIdx - 1
        if (prevIdx >= 0 &&
            LocalRatingEngine.getEffectiveStatus(list[prevIdx], currentTodayStr) == activeStatus
        ) {
            val prevHeight = dragRefs.itemHeights[list[prevIdx].taskId] ?: draggedHeight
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

    fun moveTaskByAccessibility(taskId: String, direction: Int): Boolean {
        val list = currentWorkingOrder
        val idx = list.indexOfFirst { it.taskId == taskId }
        if (idx == -1) return false
        val targetIdx = idx + direction
        if (targetIdx !in list.indices) return false
        val status = LocalRatingEngine.getEffectiveStatus(list[idx], currentTodayStr)
        if (status == "Done" || LocalRatingEngine.getEffectiveStatus(list[targetIdx], currentTodayStr) != status) {
            return false
        }
        val mutable = list.toMutableList()
        val tmp = mutable[targetIdx]
        mutable[targetIdx] = mutable[idx]
        mutable[idx] = tmp
        workingOrder = mutable
        dispatchOrder(mutable.map { it.taskId })
        return true
    }

    fun updateEdgeScroll(fingerRootY: Float) {
        val b = dragRefs.listBounds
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
            dispatchOrder(subsetIds)
        }
    }

    val statusCounts = remember(workingOrder, todayStr) {
        workingOrder.groupingBy { LocalRatingEngine.getEffectiveStatus(it, todayStr) }.eachCount()
    }

    val cardShape = CardShape20

    LazyColumn(
        state = lazyListState,
        userScrollEnabled = draggingTaskId == null,
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
            .onGloballyPositioned { dragRefs.listBounds = it.boundsInRoot() },
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // 1. Clean Date Header (no day-ending timer or progress bar)
        item(key = "header") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = CherryCalendar.formatHeaderDate(today),
                    style = MaterialTheme.typography.displaySmall.copy(
                        fontSize = 26.sp,
                        letterSpacing = (-0.65).sp,
                    ),
                    color = p.textPrimary,
                )
                Text(
                    text = "${meta.label} · Day $dayNum",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFeatureSettings = "tnum",
                    ),
                    color = p.textMuted,
                )
            }
        }

        // 2. Color-Coded Accessible Telemetry Bar (Emerald / Amber / Rose)
        item(key = "telemetry") {
            val jpAccent = if (jpOver) p.accent else p.telemetryJp
            val jpWellBg = if (jpOver) p.accentSoft else p.telemetryJpBg
            val violCellBg = if (violationsCount > 0) p.telemetryViolationsActiveBg else Color.Transparent
            val violWellBg = if (violationsCount > 0) p.telemetryViolationsActiveBg else p.telemetryViolationsBg

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .airbnbCardSurface(p = p, shape = cardShape, lightElevationDp = 4f),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(cardShape)
                        .height(IntrinsicSize.Min),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TelemetryCell(
                        icon = Icons.Rounded.Key,
                        iconTint = p.telemetryKeys,
                        iconWellBg = p.telemetryKeysBg,
                        label = "QUARTER KEYS",
                        value = keysDisplay,
                        valueColor = p.telemetryKeys,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .fillMaxHeight()
                            .padding(vertical = 12.dp)
                            .background(p.border),
                    )
                    TelemetryCell(
                        icon = Icons.Rounded.Restaurant,
                        iconTint = jpAccent,
                        iconWellBg = jpWellBg,
                        label = "JP LOG",
                        value = "${LocalRatingEngine.stripTrailingZeros(jpUsed)}/${LocalRatingEngine.stripTrailingZeros(jpLimit)}",
                        valueColor = jpAccent,
                        progressFraction = jpRatio,
                        progressColor = jpAccent,
                        progressTrackColor = jpWellBg,
                        onClick = onOpenJp,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .fillMaxHeight()
                            .padding(vertical = 12.dp)
                            .background(p.border),
                    )
                    TelemetryCell(
                        icon = Icons.Rounded.WarningAmber,
                        iconTint = p.telemetryViolations,
                        iconWellBg = violWellBg,
                        label = "VIOLATIONS",
                        value = violationsCount.toString(),
                        valueColor = p.telemetryViolations,
                        cellBg = violCellBg,
                        onClick = onOpenViolation,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // 3. Recessed Editorial Notes Well (unchanged)
        if (noticeItems.isNotEmpty()) {
            item(key = "notes") {
                val visibleNotes = noticeItems.take(3)
                val overflowCount = (noticeItems.size - visibleNotes.size).coerceAtLeast(0)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(cardShape)
                        .background(p.inputBg)
                        .clickable(role = Role.Button, onClick = onEditNotes),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .padding(end = 16.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(start = 16.dp, top = 14.dp, bottom = 14.dp)
                                .width(2.dp)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(2.dp))
                                .background(p.textMuted.copy(alpha = 0.4f)),
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 12.dp, top = 12.dp, bottom = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PushPin,
                                        contentDescription = null,
                                        tint = p.textSecondary,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = "Notes",
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        color = p.textSecondary,
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Rounded.ChevronRight,
                                    contentDescription = "Edit notes in Quarter",
                                    tint = p.textMuted,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            visibleNotes.forEach { n ->
                                Text(
                                    text = n.text,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 13.sp,
                                        lineHeight = 18.sp,
                                    ),
                                    color = p.textPrimary,
                                    maxLines = 2,
                                )
                            }
                            if (overflowCount > 0) {
                                Text(
                                    text = "+$overflowCount more",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = p.textMuted,
                                )
                            }
                        }
                    }
                }
            }
        }

        // 4. Color-Coded Floating Filter Chips (All neutral, Routine blue, Must red, Should green)
        item(key = "filters") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FloatingFilterChips(
                    options = listOf("All", "Routine", "Must", "Should"),
                    selected = tierFilter,
                    onSelect = { tierFilter = it },
                    colorCoded = true,
                )
                AnimatedVisibility(visible = tierFilter != "All") {
                    FloatingFilterChips(
                        options = listOf("Not started", "In progress", "Done"),
                        selected = statusTab,
                        onSelect = { statusTab = it },
                        colorCoded = false,
                    )
                }
            }
        }

        // 5. Simplified Single Soft-Shadow Task Card (no group headers, bare round checkboxes)
        if (workingOrder.isEmpty()) {
            item(key = "empty") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = if (tierFilter == "All") "No tasks scheduled today" else "Nothing in $statusTab",
                        style = MaterialTheme.typography.bodyMedium,
                        color = p.textMuted,
                    )
                    if (tierFilter != "All") {
                        CherryButton(
                            text = "Show all",
                            onClick = { tierFilter = "All" },
                            variant = CherryButtonVariant.SECONDARY,
                        )
                    } else if (onAddTask != null) {
                        CherryButton(
                            text = "Add task",
                            onClick = onAddTask,
                            variant = CherryButtonVariant.SECONDARY,
                        )
                    }
                }
            }
        } else {
            item(key = "tasks_card") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .airbnbCardSurface(p = p, shape = cardShape, lightElevationDp = 4f),
                ) {
                    workingOrder.forEachIndexed { idx, task ->
                        key(task.taskId) {
                        val isFirst = idx == 0
                        val isLast = idx == workingOrder.lastIndex
                        val effStatus = LocalRatingEngine.getEffectiveStatus(task, todayStr)
                        val isDone = effStatus == "Done"
                        val isLockedShould = openMustsExist &&
                            task.tier.equals("Should Do", ignoreCase = true) &&
                            !isDone
                        val canDrag = !isDone && (statusCounts[effStatus] ?: 0) > 1
                        val prevSameStatus = idx > 0 &&
                            LocalRatingEngine.getEffectiveStatus(workingOrder[idx - 1], todayStr) == effStatus
                        val nextSameStatus = idx < workingOrder.lastIndex &&
                            LocalRatingEngine.getEffectiveStatus(workingOrder[idx + 1], todayStr) == effStatus

                        val daysList = remember(task.scheduledDaysJson) {
                            JsonCodecs.decodeIntList(task.scheduledDaysJson)
                        }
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
                        val currentEffStatus by rememberUpdatedState(effStatus)
                        val currentCanDrag by rememberUpdatedState(canDrag)

                        val a11yActions = remember(task.taskId, prevSameStatus, nextSameStatus, canDrag) {
                            if (!canDrag) {
                                emptyList()
                            } else {
                                buildList {
                                    if (prevSameStatus) {
                                        add(
                                            CustomAccessibilityAction("Move up") {
                                                moveTaskByAccessibility(task.taskId, -1)
                                            }
                                        )
                                    }
                                    if (nextSameStatus) {
                                        add(
                                            CustomAccessibilityAction("Move down") {
                                                moveTaskByAccessibility(task.taskId, 1)
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        val rowClipShape = when {
                            isDragging -> cardShape
                            isFirst && isLast -> cardShape
                            isFirst -> TopRowShape
                            isLast -> BottomRowShape
                            else -> FlatRowShape
                        }

                        TodayTaskRow(
                            task = task,
                            effectiveStatus = effStatus,
                            badge = badge,
                            isLockedShould = isLockedShould,
                            isAllMode = tierFilter == "All",
                            canDrag = canDrag,
                            isDragging = isDragging,
                            dragOffsetY = if (isDragging) dragOffsetY else 0f,
                            rowShape = rowClipShape,
                            customA11yActions = a11yActions,
                            modifier = Modifier
                                .zIndex(if (isDragging) 10f else 0f)
                                .onSizeChanged { dragRefs.itemHeights[task.taskId] = it.height.toFloat() }
                                .onGloballyPositioned { dragRefs.rowBoundsMap[task.taskId] = it.boundsInRoot() }
                                .pointerInput(task.taskId) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = { localOffset ->
                                            if (!currentCanDrag) return@detectDragGesturesAfterLongPress
                                            draggingTaskId = task.taskId
                                            draggingStatus = currentEffStatus
                                            dragOffsetY = 0f
                                            didOrderChange = false
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            val rowTop = dragRefs.rowBoundsMap[task.taskId]?.top ?: 0f
                                            updateEdgeScroll(rowTop + localOffset.y)
                                        },
                                        onDrag = { change, dragAmount ->
                                            if (draggingTaskId != task.taskId) return@detectDragGesturesAfterLongPress
                                            change.consume()
                                            dragOffsetY += dragAmount.y
                                            trySwapActiveItem()
                                            val rowTop = dragRefs.rowBoundsMap[task.taskId]?.top ?: 0f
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
                                if (isLockedShould) {
                                    onShowMessage?.invoke("Complete open Must Do tasks to unlock")
                                    return@TodayTaskRow
                                }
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

                        if (!isLast) {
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
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FloatingFilterChips(
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    colorCoded: Boolean,
    modifier: Modifier = Modifier,
) {
    val p = LocalCherryPalette.current
    val chipShape = MaterialTheme.shapes.extraLarge

    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { option ->
            val isSelected = option == selected
            val tierAccent = if (colorCoded) {
                when (option) {
                    "Routine" -> p.tierRoutine
                    "Must" -> p.tierMust
                    "Should" -> p.tierShould
                    else -> null
                }
            } else {
                null
            }
            val tierActiveText = if (colorCoded) {
                when (option) {
                    "Routine" -> p.tierRoutine
                    "Must" -> p.tierMustActiveText
                    "Should" -> p.tierShouldActiveText
                    else -> p.textPrimary
                }
            } else {
                p.textPrimary
            }

            val bg = when {
                isSelected && tierAccent != null -> tierAccent.copy(alpha = if (p.isDark) 0.14f else 0.10f)
                isSelected && option == "All" -> p.selectedChipRing // neutral charcoal active (#222222 / #F4F3EF)
                isSelected -> p.chipSelectedBg
                else -> p.surface
            }
            val fg = when {
                isSelected && tierAccent != null -> tierActiveText
                isSelected && option == "All" -> if (p.isDark) Color(0xFF121211) else Color.White
                isSelected -> p.textPrimary
                tierAccent != null -> tierAccent
                else -> p.textSecondary
            }
            val borderWidth = when {
                isSelected && tierAccent != null -> 1.5.dp
                isSelected -> if (option == "All") 0.dp else 1.5.dp
                p.isDark -> 1.dp
                else -> 0.5.dp
            }
            val borderColor = when {
                isSelected && tierAccent != null -> tierAccent
                isSelected && option == "All" -> Color.Transparent
                isSelected -> p.selectedChipRing
                else -> p.cardRim
            }
            val elevation = if (!isSelected && !p.isDark) 2.5.dp else 0.dp

            Box(
                modifier = Modifier
                    .shadow(
                        elevation = elevation,
                        shape = chipShape,
                        ambientColor = p.ambientShadow,
                        spotColor = p.spotShadow,
                        clip = false,
                    )
                    .background(bg, chipShape)
                    .then(
                        if (borderWidth > 0.dp) Modifier.border(borderWidth, borderColor, chipShape)
                        else Modifier
                    )
                    .clip(chipShape)
                    .heightIn(min = 38.dp)
                    .selectable(
                        selected = isSelected,
                        role = Role.Tab,
                        onClick = { onSelect(option) },
                    )
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (tierAccent != null) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(tierAccent),
                        )
                    }
                    Text(
                        text = option,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 13.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = fg,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun TelemetryCell(
    icon: ImageVector,
    iconTint: Color,
    iconWellBg: Color,
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
    cellBg: Color = Color.Transparent,
    progressFraction: Float? = null,
    progressColor: Color = Color.Transparent,
    progressTrackColor: Color = Color.Transparent,
    onClick: (() -> Unit)? = null,
) {
    val p = LocalCherryPalette.current
    val clickableModifier = if (onClick != null) {
        Modifier.clickable(role = Role.Button, onClick = onClick)
    } else {
        Modifier
    }
    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(cellBg)
            .heightIn(min = 76.dp)
            .then(clickableModifier)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.Top),
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(iconWellBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(14.dp),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    letterSpacing = 0.45.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = p.textMuted,
                maxLines = 1,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 15.5.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                ),
                color = valueColor,
                maxLines = 1,
            )
            if (progressFraction != null) {
                Box(
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(50))
                        .background(progressTrackColor),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progressFraction)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(50))
                            .background(progressColor),
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusTagPill(
    status: String,
    p: CherryPalette,
) {
    when (status) {
        "In progress" -> {
            Row(
                modifier = Modifier
                    .height(22.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(p.statusInProgressBg)
                    .padding(horizontal = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(p.statusInProgressText),
                )
                Text(
                    text = "In progress",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 11.sp,
                        lineHeight = 12.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = p.statusInProgressText,
                    maxLines = 1,
                )
            }
        }
        "Done" -> {
            Row(
                modifier = Modifier
                    .height(22.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(p.statusDoneBg)
                    .padding(horizontal = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = p.statusDoneText,
                    modifier = Modifier.size(11.dp),
                )
                Text(
                    text = "Done",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 11.sp,
                        lineHeight = 12.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = p.statusDoneText,
                    maxLines = 1,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TodayTaskRow(
    task: TaskEntity,
    effectiveStatus: String,
    badge: DaysLeftBadge?,
    isLockedShould: Boolean,
    isAllMode: Boolean,
    canDrag: Boolean,
    isDragging: Boolean,
    dragOffsetY: Float,
    rowShape: Shape,
    customA11yActions: List<CustomAccessibilityAction>,
    modifier: Modifier = Modifier,
    onPrimaryAction: () -> Unit,
    onClick: () -> Unit,
) {
    val p = LocalCherryPalette.current
    val density = LocalDensity.current
    val isDone = effectiveStatus == "Done"
    val isInProgress = effectiveStatus == "In progress"
    val tierColor = tierColorFor(task.tier, p)
    val subtasks = remember(task.subtasksJson) { JsonCodecs.decodeSubtasks(task.subtasksJson) }
    val doneSub = subtasks.count { it.is_completed }
    val targetLift = if (p.isDark) 3.dp else 6.dp
    val liftElevation by animateDpAsState(if (isDragging) targetLift else 0.dp, tween(140), label = "dragElev")

    val hasMeta = isAllMode || badge != null || subtasks.isNotEmpty()

    val checkboxDescription = when {
        isDone -> "${task.title}, completed"
        isLockedShould -> "${task.title}, locked until Must Do tasks are completed"
        isAllMode -> "Mark ${task.title} done"
        effectiveStatus == "Not started" -> "Start ${task.title}"
        else -> "Mark ${task.title} done"
    }
    val checkboxState = when {
        isDone -> "Done"
        isLockedShould -> "Locked"
        isInProgress -> "In progress"
        else -> "Not started"
    }

    val rowBg = if (isDragging) p.controlSurface else Color.Transparent

    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                translationY = dragOffsetY
                shadowElevation = with(density) { liftElevation.toPx() }
                ambientShadowColor = p.ambientShadow
                spotShadowColor = p.spotShadow
                shape = rowShape
                clip = false
                alpha = if (isDone) 0.60f else 1f
            }
            .background(rowBg, rowShape)
            .then(
                if (isDragging) {
                    Modifier.border(
                        width = if (p.isDark) 1.dp else 0.5.dp,
                        color = if (p.isDark) p.cardRim else p.borderStrong,
                        shape = rowShape,
                    )
                } else {
                    Modifier
                }
            )
            .clip(rowShape)
            .semantics {
                if (customA11yActions.isNotEmpty()) {
                    customActions = customA11yActions
                }
            }
            .clickable(enabled = !isDragging, onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 58.dp)
                .padding(start = 6.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Bare 21dp round checkbox centered inside its 48dp invisible touch target.
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .semantics {
                        role = Role.Checkbox
                        contentDescription = checkboxDescription
                        stateDescription = checkboxState
                    }
                    .clickable(enabled = !isDone && !isDragging, onClick = onPrimaryAction),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(21.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                isDone -> p.positiveSoft
                                isLockedShould -> p.tierShould.copy(alpha = 0.08f)
                                isInProgress -> tierColor.copy(alpha = 0.12f)
                                else -> Color.Transparent
                            }
                        )
                        .border(
                            width = 1.6.dp,
                            color = when {
                                isDone -> p.positive
                                isLockedShould -> p.tierShould.copy(alpha = 0.7f)
                                else -> tierColor
                            },
                            shape = CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        isDone -> Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = p.positive,
                            modifier = Modifier.size(13.dp),
                        )
                        isLockedShould -> Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = p.tierShould,
                            modifier = Modifier.size(11.dp),
                        )
                        isInProgress -> Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(tierColor),
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 2.dp, top = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = p.textPrimary,
                    textDecoration = if (isDone) TextDecoration.LineThrough else TextDecoration.None,
                    maxLines = 2,
                )
                if (hasMeta) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (isAllMode) {
                            Text(
                                text = tierShortLabel(task.tier),
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = if (isDone) p.textMuted else tierColor,
                                modifier = Modifier.align(Alignment.CenterVertically),
                                maxLines = 1,
                            )
                        }
                        if (badge != null) {
                            Box(modifier = Modifier.align(Alignment.CenterVertically)) {
                                DaysLeftPill(badge)
                            }
                        }
                        if (subtasks.isNotEmpty()) {
                            Text(
                                text = "$doneSub/${subtasks.size}",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFeatureSettings = "tnum",
                                ),
                                color = p.textMuted,
                                modifier = Modifier.align(Alignment.CenterVertically),
                            )
                        }
                    }
                }
            }

            if (isInProgress || isDone) {
                Box(modifier = Modifier.padding(start = 8.dp)) {
                    StatusTagPill(status = effectiveStatus, p = p)
                }
            }

            if (canDrag) {
                Icon(
                    imageVector = Icons.Rounded.DragHandle,
                    contentDescription = "Reorder",
                    tint = p.textMuted.copy(alpha = 0.55f),
                    modifier = Modifier
                        .padding(start = 8.dp)
                        .size(16.dp),
                )
            }
        }
    }
}
