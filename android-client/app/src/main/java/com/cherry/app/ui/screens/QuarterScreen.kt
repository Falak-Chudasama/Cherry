package com.cherry.app.ui.screens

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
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
import com.cherry.app.ui.theme.CherryPalette
import com.cherry.app.ui.theme.LocalCherryPalette
import com.cherry.app.ui.theme.Newsreader
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.math.roundToInt

private val KANBAN_STATUSES = listOf("Not started", "In progress", "Done")

private fun quarterDueUrgency(task: TaskEntity, today: LocalDate): Long {
    if (task.tier.equals("Routine", ignoreCase = true)) return Long.MAX_VALUE
    val days = JsonCodecs.decodeIntList(task.scheduledDaysJson)
    val last = CherryCalendar.getTaskLastDate(task.periodId, days, task.targetDate)
    return ChronoUnit.DAYS.between(today, last)
}

private fun quarterTierColor(tier: String, p: CherryPalette): Color = when (tier.lowercase()) {
    "must do", "must" -> p.tierMust
    "routine" -> p.tierRoutine
    else -> p.tierShould
}

private fun quarterTierShort(tier: String): String = when (tier.lowercase()) {
    "must do", "must" -> "Must"
    "routine" -> "Routine"
    else -> "Should"
}

private class QuarterDragRefs {
    val columnBounds = HashMap<String, Rect>()
    val cardOriginMap = HashMap<String, Offset>()
    var boardBounds: Rect? = null
}

private fun Modifier.quarterCard(p: CherryPalette, shape: Shape, lightElev: Float = 4f): Modifier = this
    .shadow(
        elevation = if (p.isDark) 0.dp else lightElev.dp,
        shape = shape,
        ambientColor = p.ambientShadow,
        spotColor = p.spotShadow,
        clip = false,
    )
    .background(p.surface, shape)
    .border(if (p.isDark) 1.dp else 0.5.dp, p.cardRim, shape)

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
    onDraggingChange: (Boolean) -> Unit = {},
) {
    val p = LocalCherryPalette.current
    val density = LocalDensity.current
    val meta = remember(periodId) { CherryCalendar.parsePeriodMeta(periodId) }
    val today = remember { CherryCalendar.todayLocal() }
    val isCurrentPeriod = remember(periodId, today) {
        CherryCalendar.getPeriodForDay(today).second == periodId
    }
    val todayDayNum = remember(today) { CherryCalendar.getDayNumberInPeriod(today) }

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

    // Sort tasks by due-date urgency ascending with precomputed map (zero O(N log N) JSON decoding).
    val urgencyById = remember(tasks, today) {
        HashMap<String, Long>(tasks.size).apply {
            tasks.forEach { put(it.taskId, quarterDueUrgency(it, today)) }
        }
    }
    val filteredTasks = remember(tasks, urgencyById, selectedDay, meta.totalDays) {
        tasks.filter { t ->
            selectedDay == null || LocalRatingEngine.isScheduledOnDay(t, selectedDay!!, meta.totalDays)
        }.sortedWith(
            compareBy<TaskEntity> { urgencyById[it.taskId] ?: Long.MAX_VALUE }
                .thenBy { it.orderIndex }
        )
    }

    val boardScrollState = rememberScrollState()
    val dragRefs = remember { QuarterDragRefs() }
    var draggingTask by remember { mutableStateOf<TaskEntity?>(null) }
    var dragFingerRoot by remember { mutableStateOf(Offset.Zero) }
    var hoveredColumn by remember { mutableStateOf<String?>(null) }
    var edgeAutoScrollVelocity by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(draggingTask != null) {
        onDraggingChange(draggingTask != null)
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
        hoveredColumn = dragRefs.columnBounds.entries.firstOrNull { (_, rect) ->
            fingerRoot.x >= rect.left && fingerRoot.x <= rect.right
        }?.key

        val b = dragRefs.boardBounds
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

    val cardShape = RoundedCornerShape(20.dp)

    Box(modifier = Modifier.fillMaxSize().background(p.bg)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            userScrollEnabled = draggingTask == null,
            contentPadding = PaddingValues(top = 12.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Soft-shadow Period Switcher
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .quarterCard(p = p, shape = cardShape, lightElev = 4f)
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .clickable { onChangePeriod(CherryCalendar.getAdjacentPeriodId(periodId, -1)) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.ChevronLeft, "Previous period", tint = p.textSecondary, modifier = Modifier.size(20.dp))
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = meta.label,
                            fontFamily = Newsreader,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.4).sp,
                            color = p.textPrimary,
                        )
                        Text(
                            text = meta.dateRange,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFeatureSettings = "tnum",
                            ),
                            color = p.textMuted,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .clickable { onChangePeriod(CherryCalendar.getAdjacentPeriodId(periodId, +1)) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.ChevronRight, "Next period", tint = p.textSecondary, modifier = Modifier.size(20.dp))
                    }
                }
            }

            // Floating Day Filter Chips + circular + button
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DayChip(
                            label = "All",
                            selected = selectedDay == null,
                            isToday = false,
                            onClick = { selectedDay = null },
                        )
                        for (d in 1..meta.totalDays) {
                            DayChip(
                                label = "D$d",
                                selected = selectedDay == d,
                                isToday = isCurrentPeriod && d == todayDayNum,
                                onClick = { selectedDay = d },
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .shadow(
                                elevation = if (p.isDark) 0.dp else 6.dp,
                                shape = CircleShape,
                                ambientColor = p.accent.copy(alpha = 0.25f),
                                spotColor = p.accent.copy(alpha = 0.30f),
                                clip = false,
                            )
                            .clip(CircleShape)
                            .background(p.accent)
                            .clickable { onAddTaskForPeriod(periodId, selectedDay) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Add, "Add task to period", tint = p.onAccent, modifier = Modifier.size(20.dp))
                    }
                }
            }

            // Horizontal 3-Column Kanban Board (Airbnb 20.dp cards, borderless flat inner rows)
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { dragRefs.boardBounds = it.boundsInRoot() }
                        .horizontalScroll(boardScrollState, enabled = draggingTask == null)
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    KANBAN_STATUSES.forEach { colStatus ->
                        val colTasks = filteredTasks.filter {
                            LocalRatingEngine.getEffectiveStatus(it, statusDateStr) == colStatus
                        }
                        val isTarget = draggingTask != null && hoveredColumn == colStatus
                        val colAccent = when (colStatus) {
                            "Done" -> p.positive
                            "In progress" -> p.telemetryJp
                            else -> p.textMuted
                        }
                        val colIcon = when (colStatus) {
                            "Done" -> Icons.Rounded.CheckCircleOutline
                            "In progress" -> Icons.Rounded.Schedule
                            else -> Icons.Rounded.RadioButtonUnchecked
                        }

                        Column(
                            modifier = Modifier
                                .width(276.dp)
                                .heightIn(min = 220.dp)
                                .shadow(
                                    elevation = if (p.isDark) 0.dp else 4.dp,
                                    shape = cardShape,
                                    ambientColor = p.ambientShadow,
                                    spotColor = p.spotShadow,
                                    clip = false,
                                )
                                .background(p.surface, cardShape)
                                .border(
                                    width = if (isTarget) 1.5.dp else if (p.isDark) 1.dp else 0.5.dp,
                                    color = if (isTarget) p.accent else p.cardRim,
                                    shape = cardShape,
                                )
                                .onGloballyPositioned { coords ->
                                    dragRefs.columnBounds[colStatus] = coords.boundsInRoot()
                                }
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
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
                                    Icon(colIcon, null, tint = colAccent, modifier = Modifier.size(16.dp))
                                    Text(
                                        text = colStatus,
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        color = p.textPrimary,
                                    )
                                }
                                Text(
                                    text = colTasks.size.toString(),
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = p.textMuted,
                                )
                            }

                            if (colTasks.isEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(84.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (isTarget) p.accentSoft else p.inputBg),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = if (isTarget) "Drop here" else "Empty",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (isTarget) p.accent else p.textMuted,
                                    )
                                }
                            } else {
                                colTasks.forEach { task ->
                                    val effStatus = LocalRatingEngine.getEffectiveStatus(task, statusDateStr)
                                    val isDone = effStatus == "Done"
                                    val isBeingDragged = draggingTask?.taskId == task.taskId

                                    KanbanTaskCard(
                                        task = task,
                                        effectiveStatus = effStatus,
                                        today = today,
                                        modifier = Modifier
                                            .alpha(if (isBeingDragged) 0.28f else if (isDone) 0.60f else 1f)
                                            .onGloballyPositioned { coords ->
                                                dragRefs.cardOriginMap[task.taskId] = coords.localToRoot(Offset.Zero)
                                            }
                                            .pointerInput(task.taskId, isDone) {
                                                if (isDone) return@pointerInput
                                                detectDragGesturesAfterLongPress(
                                                    onDragStart = { startInCard ->
                                                        draggingTask = task
                                                        val origin = dragRefs.cardOriginMap[task.taskId] ?: Offset.Zero
                                                        updateDragTarget(origin + startInCard)
                                                    },
                                                    onDrag = { change, dragAmount ->
                                                        change.consume()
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

            // Notes, Insights, Summary
            item {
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
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .quarterCard(p = p, shape = cardShape, lightElev = 4f)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Summary",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = p.textPrimary,
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(p.iconButtonBg)
                                .clickable { onSaveBoard(periodId, noticeItems, insightItems, summaryText) }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = "Save",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = p.textPrimary,
                            )
                        }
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

            if (jpEntries.isNotEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .quarterCard(p = p, shape = cardShape, lightElev = 4f)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            "JP Log",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = p.telemetryJp,
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                        jpEntries.forEachIndexed { idx, entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "${entry.foodItem} · ${entry.dateStr.takeLast(5)}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                    color = p.textSecondary,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "+${LocalRatingEngine.stripTrailingZeros(entry.jpValue)}",
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = if (entry.exceededLimit) p.accent else p.telemetryJp,
                                )
                            }
                            if (idx < jpEntries.lastIndex) {
                                HorizontalDivider(thickness = 1.dp, color = p.border)
                            }
                        }
                    }
                }
            }

            if (violations.isNotEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .quarterCard(p = p, shape = cardShape, lightElev = 4f)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            "Violations",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = p.telemetryViolations,
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                        violations.forEachIndexed { idx, v ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "${v.ruleName} · ${v.dateStr.takeLast(5)}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                    color = p.textSecondary,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = if (v.qkSpent > 0) "-1 QK" else "-${LocalRatingEngine.stripTrailingZeros(v.ratingPenalty)}",
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = p.telemetryViolations,
                                )
                            }
                            if (idx < violations.lastIndex) {
                                HorizontalDivider(thickness = 1.dp, color = p.border)
                            }
                        }
                    }
                }
            }
        }

        // Drag Ghost
        draggingTask?.let { t ->
            val ghostShape = RoundedCornerShape(14.dp)
            Box(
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
                        scaleX = 1.02f
                        scaleY = 1.02f
                    }
                    .shadow(
                        elevation = if (p.isDark) 4.dp else 12.dp,
                        shape = ghostShape,
                        ambientColor = p.ambientShadow,
                        spotColor = p.spotShadow,
                        clip = false,
                    )
                    .background(p.controlSurface, ghostShape)
                    .border(1.dp, if (p.isDark) p.cardRim else p.borderStrong, ghostShape),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .border(1.5.dp, quarterTierColor(t.tier, p), CircleShape),
                    )
                    Text(
                        text = t.title,
                        style = MaterialTheme.typography.titleSmall,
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
    today: LocalDate,
    modifier: Modifier = Modifier,
) {
    val p = LocalCherryPalette.current
    val isDone = effectiveStatus == "Done"
    val tierColor = quarterTierColor(task.tier, p)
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

    // Flat recessed card inside the elevated Kanban column — zero nested border!
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(p.inputBg)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = task.title,
            style = MaterialTheme.typography.titleSmall,
            color = p.textPrimary,
            textDecoration = if (isDone) TextDecoration.LineThrough else TextDecoration.None,
            maxLines = 2,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = quarterTierShort(task.tier),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                color = if (isDone) p.textMuted else tierColor,
            )
            if (badge != null) DaysLeftPill(badge)
            if (subtasks.isNotEmpty()) {
                Text(
                    text = "$doneSub/${subtasks.size}",
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = p.textMuted,
                )
            }
        }
    }
}

@Composable
private fun DayChip(
    label: String,
    selected: Boolean,
    isToday: Boolean,
    onClick: () -> Unit,
) {
    val p = LocalCherryPalette.current
    val chipShape = RoundedCornerShape(50)
    val bg = when {
        selected && isToday -> p.accent
        selected -> p.selectedChipRing
        else -> p.surface
    }
    val fg = when {
        selected && isToday -> p.onAccent
        selected -> if (p.isDark) Color(0xFF121211) else Color.White
        else -> p.textSecondary
    }
    Box(
        modifier = Modifier
            .shadow(
                elevation = if (!selected && !p.isDark) 2.5.dp else 0.dp,
                shape = chipShape,
                ambientColor = p.ambientShadow,
                spotColor = p.spotShadow,
                clip = false,
            )
            .background(bg, chipShape)
            .then(
                if (!selected) Modifier.border(if (p.isDark) 1.dp else 0.5.dp, p.cardRim, chipShape)
                else Modifier
            )
            .clip(chipShape)
            .heightIn(min = 36.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (isToday && !selected) {
                Box(modifier = Modifier.size(5.dp).clip(CircleShape).background(p.accent))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 12.5.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    fontFeatureSettings = "tnum",
                ),
                color = fg,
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
    val cardShape = RoundedCornerShape(20.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .quarterCard(p = p, shape = cardShape, lightElev = 8f)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = p.textPrimary,
        )
        items.forEach { n ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(4.dp)
                        .clip(CircleShape)
                        .background(p.textMuted),
                )
                Text(
                    text = n.text,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp),
                    color = p.textSecondary,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .clickable { onRemove(n.id) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Close, "Remove", tint = p.textMuted, modifier = Modifier.size(16.dp))
                }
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
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(p.iconButtonBg)
                    .clickable(onClick = onAdd),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Add, "Add", tint = p.textPrimary, modifier = Modifier.size(18.dp))
            }
        }
    }
}
