package com.cherry.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.cherry.app.data.local.DailySnapshotEntity
import com.cherry.app.data.local.PeriodEntity
import com.cherry.app.data.local.ProfileEntity
import com.cherry.app.data.local.RatingEventEntity
import com.cherry.app.domain.CherryCalendar
import com.cherry.app.domain.LocalRatingEngine
import com.cherry.app.domain.RatingConstants
import com.cherry.app.domain.Tier
import com.cherry.app.ui.components.SegmentedPills
import com.cherry.app.ui.components.tierGifRes
import com.cherry.app.ui.components.tierPngRes
import com.cherry.app.ui.theme.CherryPalette
import com.cherry.app.ui.theme.LocalCherryPalette
import com.cherry.app.ui.theme.Newsreader
import com.cherry.app.ui.theme.TierPageTint
import com.cherry.app.ui.theme.tierPageTint
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

private const val MIN_PROGRESS_YEAR = 2026

private data class ProgressPoint(
    val id: String,
    val label: String,
    val tooltipLabel: String,
    val year: Int,
    val avgPct: Double,
    val endPct: Double,
    val avgTier: Tier,
    val endTier: Tier,
    val daysCount: Int,
    val isLive: Boolean,
)

private fun Modifier.profileCard(
    p: CherryPalette,
    tint: TierPageTint,
    shape: Shape,
): Modifier = this
    .shadow(
        elevation = if (p.isDark) 0.dp else 4.dp,
        shape = shape,
        ambientColor = p.ambientShadow,
        spotColor = p.spotShadow,
        clip = false,
    )
    .background(tint.surface, shape)
    .border(if (p.isDark) 1.dp else 0.5.dp, tint.rim, shape)

@Composable
fun ProfileScreen(
    profile: ProfileEntity?,
    allPeriods: List<PeriodEntity>,
    allSnapshots: List<DailySnapshotEntity>,
    recentEvents: List<RatingEventEntity>,
    yearEvents: List<RatingEventEntity>,
    yearSnapshots: List<DailySnapshotEntity>,
    currentPeriodId: String = remember { CherryCalendar.getPeriodForDay(CherryCalendar.todayLocal()).second },
    currentYear: Int = remember { CherryCalendar.todayLocal().year.coerceAtLeast(MIN_PROGRESS_YEAR) },
) {
    val p = LocalCherryPalette.current
    val context = LocalContext.current
    val curTier = Tier.fromLabel(profile?.currentTier)
    val realTierColor = curTier.darkColor
    val tierTextColor = if (p.isDark) curTier.darkColor else curTier.lightTextColor
    val tint = remember(curTier, p.isDark) { tierPageTint(curTier, p.isDark) }
    val currentPct = profile?.currentPercent ?: 60.0
    val currentRating = profile?.currentRating ?: 60.0
    val scaleMax = profile?.scaleMax ?: RatingConstants.SCALE_MAX
    val peakPct = profile?.peakPercent ?: 60.0
    val peakTier = Tier.fromLabel(profile?.peakTier)
    val todayStr = remember(currentPeriodId) { CherryCalendar.formatDate(CherryCalendar.todayLocal()) }
    val currentSeasonId = remember(currentPeriodId) { currentPeriodId.take(7) }
    val currentPeriodMeta = remember(currentPeriodId) { CherryCalendar.parsePeriodMeta(currentPeriodId) }
    val cardShape = RoundedCornerShape(20.dp)

    val dailyNetMap = remember(yearEvents) {
        val map = mutableMapOf<String, Double>()
        yearEvents.forEach { ev ->
            if (ev.eventType !in RatingConstants.PERIOD_CLOSE_TYPES) {
                map[ev.dateStr] = RatingConstants.round2((map[ev.dateStr] ?: 0.0) + ev.delta)
            }
        }
        map
    }
    val settledDates = remember(yearSnapshots) { yearSnapshots.map { it.dateStr }.toSet() }
    var selectedHeatmapDate by remember { mutableStateOf<String?>(null) }

    // Progression Chart state (Quarters | Seasons, < Year > + All time)
    var graphMode by remember { mutableStateOf("Quarters") }
    var graphAllTime by remember { mutableStateOf(false) }
    var graphYear by remember(currentYear) { mutableIntStateOf(currentYear.coerceAtLeast(MIN_PROGRESS_YEAR)) }
    var selectedPointIdx by remember { mutableStateOf<Int?>(null) }

    val monthShort = remember {
        listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    }
    val monthFull = remember {
        listOf(
            "January", "February", "March", "April", "May", "June",
            "July", "August", "September", "October", "November", "December",
        )
    }

    val availableYears = remember(allPeriods, allSnapshots, currentYear) {
        val years = mutableSetOf(MIN_PROGRESS_YEAR, currentYear.coerceAtLeast(MIN_PROGRESS_YEAR))
        allPeriods.forEach { row ->
            row.startDate.take(4).toIntOrNull()?.let { years.add(it) }
        }
        allSnapshots.forEach { sn ->
            sn.dateStr.take(4).toIntOrNull()?.let { years.add(it) }
        }
        years.sorted()
    }
    val minGraphYear = availableYears.firstOrNull() ?: MIN_PROGRESS_YEAR
    val maxGraphYear = availableYears.lastOrNull() ?: currentYear.coerceAtLeast(MIN_PROGRESS_YEAR)

    val allQuarterPoints = remember(allPeriods, allSnapshots, currentPeriodId, currentRating, currentPct, curTier, scaleMax, todayStr) {
        val snapsByPeriod = allSnapshots.groupBy { it.periodId }
        val rowsById = allPeriods.associateBy { it.periodId }.toMutableMap()
        if (currentPeriodId !in rowsById) {
            val meta = CherryCalendar.parsePeriodMeta(currentPeriodId)
            rowsById[currentPeriodId] = PeriodEntity(
                periodId = currentPeriodId,
                periodType = meta.type,
                startDate = CherryCalendar.formatDate(meta.startDate),
                endDate = CherryCalendar.formatDate(meta.endDate),
                startRating = currentRating,
            )
        }
        rowsById.values
            .filter { row ->
                row.endPercent != null || !snapsByPeriod[row.periodId].isNullOrEmpty() || row.periodId == currentPeriodId
            }
            .sortedBy { it.startDate }
            .map { row ->
                val meta = CherryCalendar.parsePeriodMeta(row.periodId)
                val rowEndPct = row.endPercent
                val rowEndTier = row.endTier
                val isLive = rowEndPct == null || row.periodId == currentPeriodId
                val pSnaps = snapsByPeriod[row.periodId].orEmpty()
                val samples = pSnaps.map { it.endRating }.toMutableList()
                if (isLive && pSnaps.none { it.dateStr == todayStr }) {
                    samples.add(currentRating)
                }
                val avgRating = if (samples.isNotEmpty()) {
                    samples.average()
                } else {
                    row.endRating ?: row.startRating ?: currentRating
                }
                val avgPct = RatingConstants.computePercent(avgRating, scaleMax)
                val endPct = if (!isLive && rowEndPct != null) rowEndPct else currentPct
                val endTier = if (!isLive && rowEndTier != null) Tier.fromLabel(rowEndTier) else curTier
                val mLbl = monthShort[(meta.month - 1).coerceIn(0, 11)]
                val tShort = if (meta.type == "SURPLUS") "Surp" else meta.type
                val label = "$mLbl $tShort"
                val tipLabel = if (meta.year != currentYear) "$label '${meta.year % 100}" else label
                ProgressPoint(
                    id = row.periodId,
                    label = label,
                    tooltipLabel = tipLabel,
                    year = meta.year,
                    avgPct = avgPct,
                    endPct = endPct,
                    avgTier = Tier.forPercent(avgPct),
                    endTier = endTier,
                    daysCount = samples.size,
                    isLive = isLive,
                )
            }
    }

    val allSeasonPoints = remember(allPeriods, allSnapshots, currentSeasonId, currentRating, currentPct, curTier, scaleMax, todayStr) {
        val snapsBySeason = allSnapshots.groupBy { it.seasonId }
        val periodsBySeason = allPeriods.groupBy { it.periodId.take(7) }
        val seasonIds = (snapsBySeason.keys + periodsBySeason.keys.filter { sid ->
            periodsBySeason[sid].orEmpty().any { it.endPercent != null }
        } + currentSeasonId).filter { it.length >= 7 }.toSortedSet()

        seasonIds.map { sid ->
            val sy = sid.take(4).toIntOrNull() ?: currentYear
            val sm = (sid.takeLast(2).toIntOrNull() ?: 1).coerceIn(1, 12)
            val isLive = sid == currentSeasonId
            val sSnaps = snapsBySeason[sid].orEmpty()
            val samples = sSnaps.map { it.endRating }.toMutableList()
            if (isLive && sSnaps.none { it.dateStr == todayStr }) {
                samples.add(currentRating)
            }
            val closedInSeason = periodsBySeason[sid].orEmpty()
                .filter { it.endPercent != null }
                .sortedBy { it.startDate }
            val lastClosed = closedInSeason.lastOrNull()
            val avgRating = if (samples.isNotEmpty()) {
                samples.average()
            } else {
                lastClosed?.endRating ?: currentRating
            }
            val avgPct = RatingConstants.computePercent(avgRating, scaleMax)
            val endPct = if (!isLive && lastClosed?.endPercent != null) lastClosed.endPercent else currentPct
            val endTier = if (!isLive && lastClosed?.endTier != null) Tier.fromLabel(lastClosed.endTier) else curTier
            val shortLbl = if (isLive || sy != currentYear) {
                "${monthShort[sm - 1]} '${sy % 100}"
            } else {
                monthShort[sm - 1]
            }
            ProgressPoint(
                id = sid,
                label = shortLbl,
                tooltipLabel = "${monthFull[sm - 1]} $sy",
                year = sy,
                avgPct = avgPct,
                endPct = endPct,
                avgTier = Tier.forPercent(avgPct),
                endTier = endTier,
                daysCount = samples.size,
                isLive = isLive,
            )
        }
    }

    val chartSeries = remember(graphMode, graphAllTime, graphYear, allQuarterPoints, allSeasonPoints) {
        val src = if (graphMode == "Quarters") allQuarterPoints else allSeasonPoints
        if (graphAllTime) src else src.filter { it.year == graphYear }
    }

    val clampedSelectedIdx = selectedPointIdx?.takeIf { it in chartSeries.indices }

    fun chartColorForTier(t: Tier): Color = when {
        p.isDark -> t.darkColor
        t == Tier.PROFESSIONAL -> Tier.PROFESSIONAL.lightTextColor
        t == Tier.HARDENED -> Color(0xFFFF9B35)
        else -> t.darkColor
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(tint.pageBg),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Hero Tier Card — real tier GIF inside a thin 1.dp circle (no animations)
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .profileCard(p, tint, cardShape)
                    .padding(vertical = 24.dp, horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(92.dp)
                        .background(tint.well, CircleShape)
                        .border(1.dp, realTierColor, CircleShape)
                        .clip(CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(tierGifRes(curTier))
                            .build(),
                        contentDescription = curTier.label,
                        modifier = Modifier
                            .size(72.dp)
                            .offset(y = 2.dp),
                        contentScale = ContentScale.Fit,
                    )
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = curTier.label,
                    fontFamily = Newsreader,
                    fontSize = 27.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.5).sp,
                    color = tierTextColor,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${LocalRatingEngine.stripTrailingZeros(currentPct)}%",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = p.textPrimary,
                )
                Spacer(Modifier.height(14.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(tint.well),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth((currentPct / 100.0).toFloat().coerceIn(0f, 1f))
                            .height(6.dp)
                            .clip(RoundedCornerShape(50))
                            .background(realTierColor),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Peak · ${peakTier.label} ${LocalRatingEngine.stripTrailingZeros(peakPct)}%",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFeatureSettings = "tnum",
                    ),
                    color = p.textMuted,
                )
            }
        }

        // Progression Line Chart Card (Quarters | Seasons, < Year > + All time, tap/scrub tooltip with tier PNG)
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .profileCard(p, tint, cardShape)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (graphAllTime) "Progression · All time" else "Progression · $graphYear",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = p.textPrimary,
                    )
                    Text(
                        text = if (clampedSelectedIdx == null) "Tap any point" else "${chartSeries.size} pts",
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = p.textMuted,
                    )
                }

                SegmentedPills(
                    options = listOf("Quarters", "Seasons"),
                    selected = graphMode,
                    onSelect = {
                        graphMode = it
                        selectedPointIdx = null
                    },
                )

                // Year switcher + All time pill
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val canPrev = !graphAllTime && graphYear > minGraphYear
                    val canNext = !graphAllTime && graphYear < maxGraphYear
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(tint.well)
                                .clickable(enabled = canPrev || graphAllTime) {
                                    graphAllTime = false
                                    graphYear = if (canPrev) graphYear - 1 else minGraphYear
                                    selectedPointIdx = null
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.ChevronLeft,
                                contentDescription = "Previous year",
                                tint = if (canPrev || graphAllTime) p.textPrimary else p.textMuted.copy(alpha = 0.35f),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Text(
                            text = if (graphAllTime) "All" else "$graphYear",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = p.textPrimary,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(tint.well)
                                .clickable(enabled = canNext) {
                                    graphYear += 1
                                    selectedPointIdx = null
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.ChevronRight,
                                contentDescription = "Next year",
                                tint = if (canNext) p.textPrimary else p.textMuted.copy(alpha = 0.35f),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (graphAllTime) realTierColor.copy(alpha = if (p.isDark) 0.22f else 0.18f) else tint.well)
                            .border(
                                width = 1.dp,
                                color = if (graphAllTime) realTierColor else Color.Transparent,
                                shape = RoundedCornerShape(50),
                            )
                            .clickable {
                                graphAllTime = !graphAllTime
                                selectedPointIdx = null
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = "All time",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (graphAllTime) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = if (graphAllTime) p.textPrimary else p.textMuted,
                        )
                    }
                }

                // Minimal line chart well with crosshair, halo dot & floating pointer tooltip
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(tint.well)
                        .padding(horizontal = 12.dp, vertical = 14.dp),
                ) {
                    if (chartSeries.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(140.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "No ${graphMode.lowercase()} recorded for $graphYear.",
                                style = MaterialTheme.typography.bodySmall,
                                color = p.textMuted,
                            )
                        }
                    } else {
                        val density = LocalDensity.current
                        val chartHeight = 168.dp
                        val padX = 14.dp
                        val padY = 24.dp
                        val rawMin = chartSeries.minOf { it.avgPct }
                        val rawMax = chartSeries.maxOf { it.avgPct }
                        val (yMin, yMax) = remember(rawMin, rawMax) {
                            var lo = (rawMin - 6.0).coerceAtLeast(0.0)
                            var hi = (rawMax + 6.0).coerceAtMost(100.0)
                            if (hi - lo < 20.0) {
                                val mid = (rawMin + rawMax) * 0.5
                                lo = (mid - 10.0).coerceAtLeast(0.0)
                                hi = (lo + 20.0).coerceAtMost(100.0)
                                if (hi - lo < 20.0) lo = (hi - 20.0).coerceAtLeast(0.0)
                            }
                            lo to hi
                        }
                        val ySpan = (yMax - yMin).coerceAtLeast(1.0)

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            BoxWithConstraints(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(chartHeight),
                            ) {
                                val wPx = with(density) { maxWidth.toPx() }
                                val hPx = with(density) { maxHeight.toPx() }
                                val padXPx = with(density) { padX.toPx() }
                                val padYPx = with(density) { padY.toPx() }

                                fun xFor(i: Int): Float =
                                    if (chartSeries.size <= 1) wPx * 0.5f
                                    else padXPx + (i.toFloat() / (chartSeries.size - 1)) * (wPx - padXPx * 2f)

                                fun yFor(pct: Double): Float {
                                    val norm = ((pct - yMin) / ySpan).toFloat().coerceIn(0f, 1f)
                                    return (hPx - padYPx) - norm * (hPx - padYPx * 2f)
                                }

                                fun nearestIndex(touchX: Float): Int {
                                    if (chartSeries.size <= 1) return 0
                                    val usable = (wPx - padXPx * 2f).coerceAtLeast(1f)
                                    val frac = ((touchX - padXPx) / usable).coerceIn(0f, 1f)
                                    return (frac * (chartSeries.size - 1)).roundToInt().coerceIn(0, chartSeries.lastIndex)
                                }

                                val lineColor = chartColorForTier(chartSeries.last().avgTier)

                                Canvas(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .pointerInput(chartSeries, wPx) {
                                            detectTapGestures { offset ->
                                                val idx = nearestIndex(offset.x)
                                                selectedPointIdx = if (selectedPointIdx == idx) null else idx
                                            }
                                        }
                                        .pointerInput(chartSeries, wPx) {
                                            detectHorizontalDragGestures { change, _ ->
                                                change.consume()
                                                selectedPointIdx = nearestIndex(change.position.x)
                                            }
                                        },
                                ) {
                                    val pts = chartSeries.mapIndexed { idx, pt ->
                                        Offset(xFor(idx), yFor(pt.avgPct)) to chartColorForTier(pt.avgTier)
                                    }

                                    // Clean continuous polyline (matches minimal screenshot aesthetic)
                                    if (pts.size >= 2) {
                                        for (i in 0 until pts.lastIndex) {
                                            val (p1, _) = pts[i]
                                            val (p2, col2) = pts[i + 1]
                                            drawLine(
                                                color = col2,
                                                start = p1,
                                                end = p2,
                                                strokeWidth = 2.6.dp.toPx(),
                                                cap = StrokeCap.Round,
                                            )
                                        }
                                    }

                                    // Subtle resting node dots so every point on the graph is visible
                                    pts.forEachIndexed { idx, (pt, col) ->
                                        val isSel = clampedSelectedIdx == idx
                                        if (!isSel) {
                                            drawCircle(
                                                color = tint.well,
                                                radius = 4.2.dp.toPx(),
                                                center = pt,
                                            )
                                            drawCircle(
                                                color = col,
                                                radius = 2.8.dp.toPx(),
                                                center = pt,
                                            )
                                        }
                                    }

                                    // Selected point: vertical hairline crosshair + glowing halo + crisp white dot
                                    clampedSelectedIdx?.let { selIdx ->
                                        val (selPt, selCol) = pts[selIdx]
                                        drawLine(
                                            color = selCol.copy(alpha = 0.50f),
                                            start = Offset(selPt.x, 4.dp.toPx()),
                                            end = Offset(selPt.x, hPx - 4.dp.toPx()),
                                            strokeWidth = 1.dp.toPx(),
                                        )
                                        drawCircle(
                                            color = selCol.copy(alpha = 0.26f),
                                            radius = 13.dp.toPx(),
                                            center = selPt,
                                        )
                                        drawCircle(
                                            color = Color.White,
                                            radius = 5.4.dp.toPx(),
                                            center = selPt,
                                        )
                                        drawCircle(
                                            color = selCol,
                                            radius = 5.4.dp.toPx(),
                                            center = selPt,
                                            style = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Round),
                                        )
                                    } ?: run {
                                        // Highlight latest live dot lightly when nothing is tapped
                                        if (pts.size == 1) {
                                            val (onlyPt, _) = pts.first()
                                            drawCircle(
                                                color = lineColor.copy(alpha = 0.22f),
                                                radius = 12.dp.toPx(),
                                                center = onlyPt,
                                            )
                                            drawCircle(
                                                color = Color.White,
                                                radius = 5.dp.toPx(),
                                                center = onlyPt,
                                            )
                                            drawCircle(
                                                color = lineColor,
                                                radius = 5.dp.toPx(),
                                                center = onlyPt,
                                                style = Stroke(width = 2.dp.toPx()),
                                            )
                                        }
                                    }
                                }

                                // Floating tooltip bubble with triangular pointer anchored to selected point
                                clampedSelectedIdx?.let { selIdx ->
                                    val pt = chartSeries[selIdx]
                                    val dotX = xFor(selIdx)
                                    val dotY = yFor(pt.avgPct)
                                    val tipWidthPx = with(density) { 154.dp.toPx() }
                                    val tipHeightPx = with(density) { 56.dp.toPx() }
                                    val arrowH = with(density) { 7.dp.toPx() }
                                    val showBelow = dotY < hPx * 0.48f
                                    val clampedLeftPx = (dotX - tipWidthPx * 0.5f)
                                        .coerceIn(0f, (wPx - tipWidthPx).coerceAtLeast(0f))
                                    val topPx = if (showBelow) {
                                        (dotY + 13.dp.let { with(density) { it.toPx() } })
                                            .coerceAtMost((hPx - tipHeightPx).coerceAtLeast(0f))
                                    } else {
                                        (dotY - tipHeightPx - 13.dp.let { with(density) { it.toPx() } })
                                            .coerceAtLeast(0f)
                                    }
                                    val pointerXLocal = (dotX - clampedLeftPx).coerceIn(
                                        with(density) { 14.dp.toPx() },
                                        tipWidthPx - with(density) { 14.dp.toPx() },
                                    )
                                    val tipBg = if (p.isDark) Color(0xFF282725) else Color(0xFF1F1E1C)
                                    val tipBorder = chartColorForTier(pt.avgTier).copy(alpha = 0.55f)

                                    Box(
                                        modifier = Modifier
                                            .offset { IntOffset(clampedLeftPx.roundToInt(), topPx.roundToInt()) }
                                            .width(154.dp),
                                    ) {
                                        // Pointer arrow
                                        Canvas(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(if (showBelow) 7.dp else 0.dp)
                                                .align(Alignment.TopStart),
                                        ) {
                                            if (showBelow) {
                                                val path = Path().apply {
                                                    moveTo(pointerXLocal - arrowH * 0.85f, size.height)
                                                    lineTo(pointerXLocal, 0f)
                                                    lineTo(pointerXLocal + arrowH * 0.85f, size.height)
                                                    close()
                                                }
                                                drawPath(path, tipBg)
                                            }
                                        }
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(
                                                    top = if (showBelow) 6.dp else 0.dp,
                                                    bottom = if (!showBelow) 6.dp else 0.dp,
                                                )
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(tipBg)
                                                .border(1.dp, tipBorder, RoundedCornerShape(10.dp))
                                                .padding(horizontal = 9.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Image(
                                                painter = painterResource(tierPngRes(pt.avgTier)),
                                                contentDescription = pt.avgTier.label,
                                                modifier = Modifier
                                                    .size(28.dp)
                                                    .clip(CircleShape),
                                                contentScale = ContentScale.Fit,
                                            )
                                            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                                Text(
                                                    text = if (pt.isLive) "${pt.tooltipLabel} · Live" else pt.tooltipLabel,
                                                    style = MaterialTheme.typography.labelMedium.copy(
                                                        fontWeight = FontWeight.Medium,
                                                        fontFeatureSettings = "tnum",
                                                    ),
                                                    color = Color(0xFFD6D3CD),
                                                    maxLines = 1,
                                                )
                                                Text(
                                                    text = "Avg ${LocalRatingEngine.stripTrailingZeros(pt.avgPct)}%",
                                                    style = MaterialTheme.typography.bodySmall.copy(
                                                        fontWeight = FontWeight.SemiBold,
                                                        fontFeatureSettings = "tnum",
                                                    ),
                                                    color = Color.White,
                                                    maxLines = 1,
                                                )
                                                Text(
                                                    text = "${pt.avgTier.label} · End ${LocalRatingEngine.stripTrailingZeros(pt.endPct)}%",
                                                    style = MaterialTheme.typography.labelMedium.copy(
                                                        fontSize = 10.sp,
                                                        fontFeatureSettings = "tnum",
                                                    ),
                                                    color = pt.avgTier.darkColor,
                                                    maxLines = 1,
                                                )
                                            }
                                        }
                                        if (!showBelow) {
                                            Canvas(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(7.dp)
                                                    .align(Alignment.BottomStart),
                                            ) {
                                                val path = Path().apply {
                                                    moveTo(pointerXLocal - arrowH * 0.85f, 0f)
                                                    lineTo(pointerXLocal, size.height)
                                                    lineTo(pointerXLocal + arrowH * 0.85f, 0f)
                                                    close()
                                                }
                                                drawPath(path, tipBg)
                                            }
                                        }
                                    }
                                }
                            }

                            // Clean minimal X-axis anchors (just like the reference screenshots)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                if (chartSeries.size == 1) {
                                    Spacer(Modifier.width(1.dp))
                                    Text(
                                        text = chartSeries.first().label,
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                        color = p.textMuted,
                                    )
                                    Spacer(Modifier.width(1.dp))
                                } else if (graphAllTime) {
                                    Text(
                                        text = "${chartSeries.first().year}",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                        color = p.textMuted,
                                    )
                                    Text(
                                        text = "${chartSeries.last().year}",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                        color = p.textMuted,
                                    )
                                } else {
                                    Text(
                                        text = chartSeries.first().label,
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                        color = p.textMuted,
                                    )
                                    Text(
                                        text = chartSeries.last().label,
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                        color = p.textMuted,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Discipline Heatmap Card
        item {
            val monthNames = remember {
                listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
            }
            val startMonth = if (currentYear == MIN_PROGRESS_YEAR) 12 else 1
            val seasonMonths = remember(currentYear, startMonth) {
                (startMonth..12).map { m ->
                    val first = LocalDate.of(currentYear, m, 1)
                    val daysInMonth = first.lengthOfMonth()
                    val leadPad = first.dayOfWeek.value % 7
                    val cells = mutableListOf<LocalDate?>()
                    repeat(leadPad) { cells.add(null) }
                    for (d in 1..daysInMonth) cells.add(LocalDate.of(currentYear, m, d))
                    while (cells.size % 7 != 0) cells.add(null)
                    val weeks = cells.chunked(7)
                    Triple(monthNames[m - 1], m, weeks)
                }
            }
            val emptySquare = if (p.isDark) Color(0xFF2B2B28) else Color(0xFFE5E5E1)
            val neutralSquare = if (p.isDark) Color(0xFF3E3E39) else Color(0xFFD1D1CB)
            val settledCount = remember(yearSnapshots) {
                yearSnapshots.count { it.dateStr >= "2026-12-01" }
            }
            val activeCount = remember(yearSnapshots, dailyNetMap) {
                (yearSnapshots.filter { it.appOpened && it.dateStr >= "2026-12-01" }.map { it.dateStr } +
                    dailyNetMap.keys.filter { it >= "2026-12-01" }).toSet().size
            }

            fun netGainColor(netDelta: Double): Color {
                if (abs(netDelta) < 0.005) return neutralSquare
                val intensity = (abs(netDelta) / 5.0).toFloat().coerceIn(0.18f, 1f)
                return if (netDelta > 0) {
                    val base = if (p.isDark) Color(0xFF2D4A36) else Color(0xFFBBF7D0)
                    lerp(base, Color(0xFF22C55E), intensity)
                } else {
                    val base = if (p.isDark) Color(0xFF542B2D) else Color(0xFFFECACA)
                    lerp(base, Color(0xFFEF4444), intensity)
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .profileCard(p, tint, cardShape)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Discipline heatmap",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = p.textPrimary,
                        )
                        Text(
                            text = "$currentYear · $settledCount settled · $activeCount active",
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = p.textMuted,
                        )
                    }
                    selectedHeatmapDate?.let { ds ->
                        val dVal = dailyNetMap[ds] ?: 0.0
                        val sign = if (dVal > 0) "+" else ""
                        Text(
                            text = "${ds.takeLast(5)} · $sign${LocalRatingEngine.stripTrailingZeros(dVal)}",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = when {
                                dVal > 0 -> p.positive
                                dVal < 0 -> p.accent
                                else -> p.textMuted
                            },
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(tint.well)
                        .padding(12.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        seasonMonths.forEach { (monthLabel, _, weeks) ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    weeks.forEach { week ->
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            week.forEach { day ->
                                                if (day == null) {
                                                    Box(modifier = Modifier.size(13.dp))
                                                } else {
                                                    val ds = CherryCalendar.formatDate(day)
                                                    val net = dailyNetMap[ds]
                                                    val hasData = net != null || ds in settledDates
                                                    val cellColor = if (hasData) {
                                                        netGainColor(net ?: 0.0)
                                                    } else {
                                                        emptySquare
                                                    }
                                                    val isSelected = selectedHeatmapDate == ds
                                                    Box(
                                                        modifier = Modifier
                                                            .size(13.dp)
                                                            .clip(RoundedCornerShape(3.dp))
                                                            .background(cellColor)
                                                            .then(
                                                                if (isSelected) {
                                                                    Modifier.border(1.dp, p.textPrimary, RoundedCornerShape(3.dp))
                                                                } else {
                                                                    Modifier
                                                                }
                                                            )
                                                            .clickable { selectedHeatmapDate = ds },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                Text(
                                    text = monthLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = p.textMuted,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Single Unified Activity Ledger Card — current period only, tagged by Quarter day
        item {
            val periodEvents = remember(recentEvents, currentPeriodId) {
                recentEvents.filter { it.periodId == currentPeriodId }
            }
            Text(
                text = "Activity · ${currentPeriodMeta.label}",
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = p.textSecondary,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(8.dp))
            if (periodEvents.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .profileCard(p, tint, cardShape)
                        .padding(vertical = 22.dp, horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "No activity yet this period.",
                        style = MaterialTheme.typography.bodySmall,
                        color = p.textMuted,
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .profileCard(p, tint, cardShape),
                ) {
                    periodEvents.forEachIndexed { idx, ev ->
                        val dayTag = remember(ev.dateStr) {
                            runCatching {
                                val d = CherryCalendar.parseDate(ev.dateStr)
                                "Day ${CherryCalendar.getDayNumberInPeriod(d)}"
                            }.getOrElse { ev.dateStr }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = ev.description,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                                    color = p.textPrimary,
                                    maxLines = 2,
                                )
                                Text(
                                    text = dayTag,
                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                    color = p.textMuted,
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            val sign = if (ev.delta >= 0) "+" else ""
                            Text(
                                text = "$sign${LocalRatingEngine.stripTrailingZeros(ev.delta)}",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = if (ev.delta >= 0) p.positive else p.accent,
                            )
                        }
                        if (idx < periodEvents.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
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
