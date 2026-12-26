package com.cherry.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Schedule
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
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
import com.cherry.app.ui.components.TierDot
import com.cherry.app.ui.theme.HostGrotesk
import com.cherry.app.ui.theme.LocalCherryPalette
import com.cherry.app.ui.theme.Newsreader
import kotlinx.coroutines.delay
import java.util.UUID
import kotlin.math.roundToInt

private val KANBAN_STATUSES = listOf("Not started", "In progress", "Done")

@Composable
fun QuarterScreen(
    periodId: String,
    period: PeriodEntity?,
    tasks: List<TaskEntity>,
    jpEntries: List<JpEntryEntity>,
    violations: List<ViolationEntity>,
    onChangePeriod: (String) -> Unit,
    onAddTaskForPeriod: (String, Int?) -> Unit,
    onSetTaskStatus: (TaskEntity, String) -> Unit,
    onEditTask: (TaskEntity) -> Unit,
    onSaveBoard: (String, List<NoteItem>, List<NoteItem>, String) -> Unit,
) {
    val p = LocalCherryPalette.current
    val density = LocalDensity.current
    val meta = remember(periodId) { CherryCalendar.parsePeriodMeta(periodId) }
    val today = remember { CherryCalendar.todayLocal() }
    val isCurrentPeriod = remember(periodId, today) {
        CherryCalendar.getPeriodForDay(today).second == periodId
    }
    val todayDayNum = remember(today) { CherryCalendar.getDayNumberInPeriod(today) }

    // Default to All Days per user preference
    var selectedDay by remember(periodId) { mutableStateOf<Int?>(null) }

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

    val filteredTasks = remember(tasks, selectedDay, meta.totalDays) {
        tasks.filter { t ->
            selectedDay == null || LocalRatingEngine.isScheduledOnDay(t, selectedDay!!, meta.totalDays)
        }.sortedBy { it.orderIndex }
    }

    // Horizontal Kanban drag-and-drop state (with gentle edge auto-scroll)
    val boardScrollState = rememberScrollState()
    val columnBounds = remember { mutableStateMapOf<String, Rect>() }
    var boardBounds by remember { mutableStateOf<Rect?>(null) }
    var draggingTask by remember { mutableStateOf<TaskEntity?>(null) }
    var dragFingerRoot by remember { mutableStateOf(Offset.Zero) }
    var dragOffsetFromOrigin by remember { mutableStateOf(Offset.Zero) }
    var hoveredColumn by remember { mutableStateOf<String?>(null) }
    var edgeAutoScrollVelocity by remember { mutableFloatStateOf(0f) }

    // Gentle auto-scroll loop while long-press dragging near left/right edge
    LaunchedEffect(draggingTask != null) {
        while (draggingTask != null) {
            if (edgeAutoScrollVelocity != 0f) {
                val target = (boardScrollState.value + edgeAutoScrollVelocity.roundToInt())
                    .coerceIn(0, boardScrollState.maxValue)
                if (target != boardScrollState.value) {
                    boardScrollState.scrollTo(target)
                }
            }
            delay(16L)
        }
        edgeAutoScrollVelocity = 0f
    }

    val edgeZonePx = with(density) { 48.dp.toPx() }
    val maxStepPx = with(density) { 5.5.dp.toPx() }

    fun updateDragTarget(fingerRoot: Offset) {
        dragFingerRoot = fingerRoot
        hoveredColumn = columnBounds.entries.firstOrNull { (_, rect) ->
            fingerRoot.x >= rect.left && fingerRoot.x <= rect.right
        }?.key

        val b = boardBounds
        edgeAutoScrollVelocity = if (b == null) {
            0f
        } else {
            when {
                fingerRoot.x > b.right - edgeZonePx -> {
                    val ratio = ((fingerRoot.x - (b.right - edgeZonePx)) / edgeZonePx).coerceIn(0.25f, 1f)
                    maxStepPx * ratio
                }
                fingerRoot.x < b.left + edgeZonePx -> {
                    val ratio = (((b.left + edgeZonePx) - fingerRoot.x) / edgeZonePx).coerceIn(0.25f, 1f)
                    -maxStepPx * ratio
                }
                else -> 0f
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(p.bg)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            userScrollEnabled = draggingTask == null,
            contentPadding = PaddingValues(top = 12.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Segmented Period Switcher: ‹ | label · date range | ›
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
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

            // Color-accurate Day Filter Slider + clean solid + button (no glow)
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DayChip(
                            label = "All",
                            selected = selectedDay == null,
                            activeBg = if (p.isDark) Color(0xFFF5F5F4) else Color(0xFF1C1917),
                            activeFg = if (p.isDark) Color(0xFF141413) else Color.White,
                            onClick = { selectedDay = null },
                        )
                        for (d in 1..meta.totalDays) {
                            val isTodayPill = isCurrentPeriod && d == todayDayNum
                            DayChip(
                                label = "D$d",
                                selected = selectedDay == d,
                                activeBg = if (isTodayPill) Color(0xFFFF5252) else if (p.isDark) Color(0xFFF5F5F4) else Color(0xFF1C1917),
                                activeFg = if (isTodayPill) Color.White else if (p.isDark) Color(0xFF141413) else Color.White,
                                accentDot = isTodayPill && selectedDay != d,
                                onClick = { selectedDay = d },
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(50))
                            .background(p.accent)
                            .clickable { onAddTaskForPeriod(periodId, selectedDay) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Add, "Add task to period", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }
            }

            // True Horizontal 3-Column Kanban Board with Long-Press Drag & Drop
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { boardBounds = it.boundsInRoot() }
                        .horizontalScroll(boardScrollState, enabled = draggingTask == null)
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    KANBAN_STATUSES.forEach { colStatus ->
                        val colTasks = filteredTasks.filter {
                            LocalRatingEngine.getEffectiveStatus(it, statusDateStr) == colStatus
                        }
                        val isTarget = draggingTask != null && hoveredColumn == colStatus
                        val colAccent = when (colStatus) {
                            "Done" -> Color(0xFF10B981)
                            "In progress" -> Color(0xFF0EA5E9)
                            else -> p.textMuted
                        }
                        val colIcon = when (colStatus) {
                            "Done" -> Icons.Rounded.CheckCircleOutline
                            "In progress" -> Icons.Rounded.Schedule
                            else -> Icons.Rounded.RadioButtonUnchecked
                        }

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = p.surface,
                            border = BorderStroke(
                                if (isTarget) 1.5.dp else 1.dp,
                                if (isTarget) p.accent else p.border,
                            ),
                            modifier = Modifier
                                .width(272.dp)
                                .heightIn(min = 240.dp)
                                .onGloballyPositioned { coords ->
                                    columnBounds[colStatus] = coords.boundsInRoot()
                                },
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                // Column Header
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(colIcon, null, tint = colAccent, modifier = Modifier.size(15.dp))
                                        Text(
                                            text = colStatus,
                                            fontFamily = HostGrotesk,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = p.textPrimary,
                                        )
                                    }
                                    Text(
                                        text = colTasks.size.toString(),
                                        fontFamily = HostGrotesk,
                                        fontSize = 11.5.sp,
                                        color = p.textMuted,
                                    )
                                }

                                if (colTasks.isEmpty()) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(92.dp)
                                            .clip(RoundedCornerShape(9.dp))
                                            .border(
                                                1.dp,
                                                if (isTarget) p.accent.copy(alpha = 0.6f) else p.border,
                                                RoundedCornerShape(9.dp),
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = if (isTarget) "Drop here" else "Empty",
                                            fontFamily = HostGrotesk,
                                            fontSize = 12.sp,
                                            color = if (isTarget) p.accent else p.textMuted,
                                        )
                                    }
                                } else {
                                    colTasks.forEach { task ->
                                        val effStatus = LocalRatingEngine.getEffectiveStatus(task, statusDateStr)
                                        val isDone = effStatus == "Done"
                                        val isBeingDragged = draggingTask?.taskId == task.taskId
                                        var cardOriginRoot by remember(task.taskId) { mutableStateOf(Offset.Zero) }

                                        KanbanTaskCard(
                                            task = task,
                                            effectiveStatus = effStatus,
                                            today = today,
                                            modifier = Modifier
                                                .alpha(if (isBeingDragged) 0.28f else 1f)
                                                .onGloballyPositioned { coords ->
                                                    cardOriginRoot = coords.localToRoot(Offset.Zero)
                                                }
                                                .pointerInput(task.taskId, isDone) {
                                                    if (isDone) return@pointerInput
                                                    detectDragGesturesAfterLongPress(
                                                        onDragStart = { startInCard ->
                                                            draggingTask = task
                                                            dragOffsetFromOrigin = Offset.Zero
                                                            updateDragTarget(cardOriginRoot + startInCard)
                                                        },
                                                        onDrag = { change, dragAmount ->
                                                            change.consume()
                                                            dragOffsetFromOrigin += dragAmount
                                                            updateDragTarget(dragFingerRoot + dragAmount)
                                                        },
                                                        onDragEnd = {
                                                            val dropped = draggingTask
                                                            val target = hoveredColumn
                                                            draggingTask = null
                                                            hoveredColumn = null
                                                            edgeAutoScrollVelocity = 0f
                                                            if (dropped != null && target != null && target != colStatus) {
                                                                onSetTaskStatus(dropped, target)
                                                            }
                                                        },
                                                        onDragCancel = {
                                                            draggingTask = null
                                                            hoveredColumn = null
                                                            edgeAutoScrollVelocity = 0f
                                                        },
                                                    )
                                                }
                                                .clickable { onEditTask(task) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Clear breathing room between Kanban and Notes / Insights / Summary
            item {
                Spacer(Modifier.height(14.dp))
                Box(modifier = Modifier.padding(horizontal = 16.dp)) {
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
            }

            item {
                Box(modifier = Modifier.padding(horizontal = 16.dp)) {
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
            }

            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = p.surface,
                    border = BorderStroke(1.dp, p.border),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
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

            if (jpEntries.isNotEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = p.surface,
                        border = BorderStroke(1.dp, p.border),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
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
                                        color = if (entry.exceededLimit) p.accent else p.warning,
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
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

        // Floating dragged card ghost following finger accurately
        draggingTask?.let { t ->
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = p.surfaceElevated,
                border = BorderStroke(1.5.dp, p.accent),
                shadowElevation = 10.dp,
                modifier = Modifier
                    .zIndex(50f)
                    .width(248.dp)
                    .offset {
                        IntOffset(
                            (dragFingerRoot.x - with(density) { 124.dp.toPx() }).roundToInt(),
                            (dragFingerRoot.y - with(density) { 110.dp.toPx() }).roundToInt(),
                        )
                    }
                    .graphicsLayer {
                        scaleX = 1.03f
                        scaleY = 1.03f
                    },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TierDot(t.tier)
                    Text(
                        text = t.title,
                        fontFamily = HostGrotesk,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = p.textPrimary,
                        maxLines = 2,
                    )
                }
            }
        }
    }
}

@Composable
private fun KanbanTaskCard(
    task: TaskEntity,
    effectiveStatus: String,
    today: java.time.LocalDate,
    modifier: Modifier = Modifier,
) {
    val p = LocalCherryPalette.current
    val isDone = effectiveStatus == "Done"
    val daysList = remember(task.scheduledDaysJson) { JsonCodecs.decodeIntList(task.scheduledDaysJson) }
    val badge = remember(task.tier, effectiveStatus, task.periodId, daysList, task.targetDate, today) {
        CherryCalendar.getDaysLeftBadge(
            tier = task.tier,
            status = effectiveStatus,
            periodId = task.periodId,
            scheduledDays = daysList,
            targetDate = task.targetDate,
            today = today,
        )
    }
    val subtasks = remember(task.subtasksJson) { JsonCodecs.decodeSubtasks(task.subtasksJson) }
    val doneSub = subtasks.count { it.is_completed }

    Surface(
        shape = RoundedCornerShape(9.dp),
        color = p.inputBg,
        border = BorderStroke(1.dp, p.borderStrong),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(horizontal = 11.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                TierDot(task.tier)
                Text(
                    text = task.title,
                    fontFamily = HostGrotesk,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (isDone) p.textMuted else p.textPrimary,
                    textDecoration = if (isDone) TextDecoration.LineThrough else TextDecoration.None,
                    maxLines = 2,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (task.tier.equals("Routine", true)) "Routine · Daily" else task.tier,
                    fontFamily = HostGrotesk,
                    fontSize = 11.sp,
                    color = p.textMuted,
                )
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

@Composable
private fun DayChip(
    label: String,
    selected: Boolean,
    activeBg: Color,
    activeFg: Color,
    accentDot: Boolean = false,
    onClick: () -> Unit,
) {
    val p = LocalCherryPalette.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) activeBg else p.surface)
            .border(1.dp, if (selected) activeBg else p.border, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (accentDot) {
                Box(modifier = Modifier.size(5.dp).clip(RoundedCornerShape(50)).background(Color(0xFFFF5252)))
            }
            Text(
                text = label,
                fontFamily = HostGrotesk,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) activeFg else p.textSecondary,
            )
        }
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
