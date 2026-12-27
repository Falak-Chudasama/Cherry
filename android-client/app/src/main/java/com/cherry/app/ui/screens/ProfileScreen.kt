package com.cherry.app.ui.screens

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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
import com.cherry.app.ui.theme.CherryPalette
import com.cherry.app.ui.theme.LocalCherryPalette
import com.cherry.app.ui.theme.Newsreader
import java.time.LocalDate
import kotlin.math.abs

private fun Modifier.profileCard(p: CherryPalette, shape: Shape): Modifier = this
    .shadow(
        elevation = if (p.isDark) 0.dp else 4.dp,
        shape = shape,
        ambientColor = p.ambientShadow,
        spotColor = p.spotShadow,
        clip = false,
    )
    .background(p.surface, shape)
    .border(if (p.isDark) 1.dp else 0.5.dp, p.cardRim, shape)

@Composable
fun ProfileScreen(
    profile: ProfileEntity?,
    closedPeriods: List<PeriodEntity>,
    recentEvents: List<RatingEventEntity>,
    yearEvents: List<RatingEventEntity>,
    yearSnapshots: List<DailySnapshotEntity>,
) {
    val p = LocalCherryPalette.current
    val context = LocalContext.current
    val curTier = Tier.fromLabel(profile?.currentTier)
    val realTierColor = curTier.darkColor
    val tierTextColor = if (p.isDark) curTier.darkColor else curTier.lightTextColor
    val currentPct = profile?.currentPercent ?: 60.0
    val peakPct = profile?.peakPercent ?: 60.0
    val peakTier = Tier.fromLabel(profile?.peakTier)
    val currentYear = remember { CherryCalendar.todayLocal().year.coerceAtLeast(2026) }
    val currentPeriodId = remember { CherryCalendar.getPeriodForDay(CherryCalendar.todayLocal()).second }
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
    var graphMode by remember { mutableStateOf("Quarters") }

    data class ChartPoint(val label: String, val pct: Double, val tier: Tier)

    val monthShort = remember {
        listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    }
    val chartSeries = remember(closedPeriods, currentPct, curTier, graphMode, currentYear) {
        val base = if (graphMode == "Quarters") {
            closedPeriods
                .filter { it.startDate.take(4).toIntOrNull()?.let { y -> y in 2026..currentYear } == true && it.endPercent != null }
                .map { pRow ->
                    val meta = CherryCalendar.parsePeriodMeta(pRow.periodId)
                    val shortLbl = if (meta.type == "SURPLUS") "Surp" else meta.type
                    val pct = pRow.endPercent ?: 60.0
                    ChartPoint(shortLbl, pct, Tier.forPercent(pct))
                }
        } else {
            closedPeriods
                .filter { it.startDate.take(4).toIntOrNull()?.let { y -> y in 2026..currentYear } == true && it.endPercent != null }
                .groupBy { it.periodId.take(7) }
                .toSortedMap()
                .map { (seasonId, rows) ->
                    val mIdx = (seasonId.takeLast(2).toIntOrNull() ?: 1).coerceIn(1, 12) - 1
                    val pct = rows.last().endPercent ?: 60.0
                    ChartPoint(monthShort[mIdx], pct, Tier.forPercent(pct))
                }
        }
        val currentPt = ChartPoint("Now", currentPct, curTier)
        if (base.isEmpty()) {
            listOf(ChartPoint("Start", 60.0, Tier.SOLDIER), currentPt)
        } else {
            base + currentPt
        }
    }

    fun chartColorForTier(t: Tier): Color = when {
        p.isDark -> t.darkColor
        t == Tier.PROFESSIONAL -> Tier.PROFESSIONAL.lightTextColor
        t == Tier.SOLDIER -> Color(0xFFFF9B35)
        else -> t.darkColor
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Hero Tier Card (Airbnb 20.dp soft-shadow card)
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .profileCard(p, cardShape)
                    .padding(vertical = 24.dp, horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(92.dp)
                        .background(p.inputBg, CircleShape)
                        .border(1.5.dp, realTierColor, CircleShape)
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
                        .background(p.inputBg),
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

        // Progression Line Chart Card (Quarters / Seasons toggle + real tier-colored line)
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .profileCard(p, cardShape)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Progression · $currentYear",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = p.textPrimary,
                    )
                    Text(
                        text = "${LocalRatingEngine.stripTrailingZeros(currentPct)}% · ${curTier.label}",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = tierTextColor,
                    )
                }

                SegmentedPills(
                    options = listOf("Quarters", "Seasons"),
                    selected = graphMode,
                    onSelect = { graphMode = it },
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(p.inputBg)
                        .padding(horizontal = 12.dp, vertical = 14.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(132.dp),
                        ) {
                            val w = size.width
                            val h = size.height
                            val padX = 10.dp.toPx()
                            val padY = 12.dp.toPx()
                            val count = chartSeries.size.coerceAtLeast(2)
                            val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)

                            listOf(
                                80.0 to chartColorForTier(Tier.PROFESSIONAL),
                                60.0 to chartColorForTier(Tier.SOLDIER),
                                30.0 to chartColorForTier(Tier.RECKLESS),
                            ).forEach { (band, col) ->
                                val y = (h - padY) - (band / 100.0).toFloat() * (h - padY * 2)
                                drawLine(
                                    color = col.copy(alpha = 0.42f),
                                    start = Offset(padX, y),
                                    end = Offset(w - padX, y),
                                    strokeWidth = 1.dp.toPx(),
                                    pathEffect = dash,
                                )
                            }

                            val coords = chartSeries.mapIndexed { idx, pt ->
                                val x = padX + (idx.toFloat() / (count - 1)) * (w - padX * 2)
                                val y = (h - padY) - (pt.pct / 100.0).toFloat().coerceIn(0f, 1f) * (h - padY * 2)
                                Offset(x, y) to chartColorForTier(pt.tier)
                            }
                            for (i in 0 until coords.lastIndex) {
                                val (p1, _) = coords[i]
                                val (p2, col2) = coords[i + 1]
                                drawLine(
                                    color = col2,
                                    start = p1,
                                    end = p2,
                                    strokeWidth = 2.8.dp.toPx(),
                                    cap = StrokeCap.Round,
                                )
                            }
                            coords.forEachIndexed { idx, (pt, col) ->
                                drawCircle(
                                    color = p.inputBg,
                                    radius = (if (idx == coords.lastIndex) 6.5.dp else 5.dp).toPx(),
                                    center = pt,
                                )
                                drawCircle(
                                    color = col,
                                    radius = (if (idx == coords.lastIndex) 4.8.dp else 3.6.dp).toPx(),
                                    center = pt,
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            if (chartSeries.size <= 7) {
                                chartSeries.forEach { pt ->
                                    Text(
                                        text = pt.label,
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                        color = p.textMuted,
                                    )
                                }
                            } else {
                                Text(chartSeries.first().label, style = MaterialTheme.typography.labelMedium, color = p.textMuted)
                                Text(chartSeries.last().label, style = MaterialTheme.typography.labelMedium, color = p.textMuted)
                            }
                        }
                    }
                }
            }
        }

        // Discipline Heatmap Card (borderless recessed well)
        item {
            val monthNames = remember {
                listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
            }
            val startMonth = if (currentYear == 2026) 12 else 1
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
                    .profileCard(p, cardShape)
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
                        .background(p.inputBg)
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
                        .profileCard(p, cardShape)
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
                        .profileCard(p, cardShape),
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
