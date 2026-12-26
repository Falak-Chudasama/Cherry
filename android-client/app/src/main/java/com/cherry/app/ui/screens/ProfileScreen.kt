package com.cherry.app.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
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
import com.cherry.app.ui.components.tierGifRes
import com.cherry.app.ui.theme.HostGrotesk
import com.cherry.app.ui.theme.LocalCherryPalette
import com.cherry.app.ui.theme.Newsreader
import java.time.LocalDate
import kotlin.math.abs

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
    val tierColor = if (p.isDark) curTier.darkColor else curTier.lightTextColor
    val currentPct = profile?.currentPercent ?: 60.0
    val peakPct = profile?.peakPercent ?: 60.0
    val peakTier = Tier.fromLabel(profile?.peakTier)
    val currentYear = remember { CherryCalendar.todayLocal().year.coerceAtLeast(2026) }

    // Daily net gain/loss map (excluding period-close transitions)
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

    val chartPoints = remember(closedPeriods, currentPct) {
        val pts = closedPeriods
            .filter { it.startDate.take(4).toIntOrNull()?.let { y -> y in 2026..currentYear } == true }
            .mapNotNull { it.endPercent }
        if (pts.isEmpty()) listOf(60.0, currentPct) else pts + currentPct
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Hero Tier Card
        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = p.surface,
                border = BorderStroke(1.dp, p.borderStrong),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 22.dp, horizontal = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .size(92.dp)
                            .border(2.dp, tierColor.copy(alpha = 0.72f), CircleShape)
                            .clip(CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(tierGifRes(curTier))
                                .build(),
                            contentDescription = curTier.label,
                            modifier = Modifier.size(72.dp),
                            contentScale = ContentScale.Fit,
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = curTier.label,
                        fontFamily = Newsreader,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Medium,
                        color = tierColor,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "${LocalRatingEngine.stripTrailingZeros(currentPct)}%",
                        fontFamily = HostGrotesk,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = p.textPrimary,
                    )
                    Spacer(Modifier.height(12.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(50))
                            .background(p.surfaceElevated),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth((currentPct / 100.0).toFloat().coerceIn(0f, 1f))
                                .height(6.dp)
                                .clip(RoundedCornerShape(50))
                                .background(tierColor),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Peak · ${peakTier.label} ${LocalRatingEngine.stripTrailingZeros(peakPct)}%",
                        fontFamily = HostGrotesk,
                        fontSize = 12.sp,
                        color = p.textMuted,
                    )
                }
            }
        }

        // Clean % Line Chart (no 0-100 gradient, 2026..currentYear only)
        item {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = p.surface,
                border = BorderStroke(1.dp, p.border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Progression · $currentYear",
                        fontFamily = HostGrotesk,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = p.textPrimary,
                    )
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp),
                    ) {
                        val w = size.width
                        val h = size.height
                        val pad = 12.dp.toPx()
                        val minV = 0.0
                        val maxV = 100.0
                        val count = chartPoints.size.coerceAtLeast(2)

                        // Subtle horizontal guide lines
                        listOf(30.0, 60.0, 80.0).forEach { band ->
                            val y = (h - pad) - ((band - minV) / (maxV - minV)).toFloat() * (h - pad * 2)
                            drawLine(
                                color = p.border,
                                start = Offset(0f, y),
                                end = Offset(w, y),
                                strokeWidth = 1.dp.toPx(),
                            )
                        }

                        val path = Path()
                        val coords = chartPoints.mapIndexed { idx, v ->
                            val x = pad + (idx.toFloat() / (count - 1)) * (w - pad * 2)
                            val y = (h - pad) - ((v - minV) / (maxV - minV)).toFloat().coerceIn(0f, 1f) * (h - pad * 2)
                            Offset(x, y)
                        }
                        coords.forEachIndexed { idx, pt ->
                            if (idx == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
                        }
                        drawPath(
                            path = path,
                            color = p.textSecondary,
                            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                        )
                        coords.forEachIndexed { idx, pt ->
                            drawCircle(
                                color = if (idx == coords.lastIndex) tierColor else p.textPrimary,
                                radius = if (idx == coords.lastIndex) 4.dp.toPx() else 2.5.dp.toPx(),
                                center = pt,
                            )
                        }
                    }
                }
            }
        }

        // Daily Net Gain/Loss Heatmap (diverging red <-> gray <-> green)
        item {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = p.surface,
                border = BorderStroke(1.dp, p.border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Daily net · $currentYear",
                            fontFamily = HostGrotesk,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = p.textPrimary,
                        )
                        selectedHeatmapDate?.let { ds ->
                            val dVal = dailyNetMap[ds] ?: 0.0
                            val sign = if (dVal > 0) "+" else ""
                            Text(
                                text = "${ds.takeLast(5)} · $sign${LocalRatingEngine.stripTrailingZeros(dVal)}",
                                fontFamily = HostGrotesk,
                                fontSize = 11.5.sp,
                                color = when {
                                    dVal > 0 -> p.positive
                                    dVal < 0 -> p.accent
                                    else -> p.textMuted
                                },
                            )
                        }
                    }

                    val start = LocalDate.of(currentYear, 1, 1)
                    val today = CherryCalendar.todayLocal()
                    val end = if (today.year == currentYear) today else LocalDate.of(currentYear, 12, 31)
                    val weeks = remember(start, end) {
                        val cols = mutableListOf<List<LocalDate>>()
                        var d = start
                        var col = mutableListOf<LocalDate>()
                        while (!d.isAfter(end)) {
                            col.add(d)
                            if (col.size == 7) {
                                cols.add(col)
                                col = mutableListOf()
                            }
                            d = d.plusDays(1)
                        }
                        if (col.isNotEmpty()) cols.add(col)
                        cols
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        weeks.forEach { col ->
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                col.forEach { day ->
                                    val ds = CherryCalendar.formatDate(day)
                                    val net = dailyNetMap[ds]
                                    val hasData = net != null || ds in settledDates
                                    val color = when {
                                        !hasData -> p.surfaceElevated
                                        (net ?: 0.0) > 0.01 -> {
                                            val alpha = (0.30f + (abs(net ?: 0.0).toFloat() / 6f).coerceAtMost(0.65f))
                                            p.positive.copy(alpha = alpha)
                                        }
                                        (net ?: 0.0) < -0.01 -> {
                                            val alpha = (0.30f + (abs(net ?: 0.0).toFloat() / 6f).coerceAtMost(0.65f))
                                            p.accent.copy(alpha = alpha)
                                        }
                                        else -> Color(0xFF52525B).copy(alpha = 0.5f)
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(11.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(color)
                                            .clickable { selectedHeatmapDate = ds },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Activity Ledger
        if (recentEvents.isNotEmpty()) {
            item {
                Text(
                    text = "Activity",
                    fontFamily = HostGrotesk,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = p.textSecondary,
                )
            }
            items(recentEvents.take(25), key = { it.eventId }) { ev ->
                Surface(
                    shape = RoundedCornerShape(9.dp),
                    color = p.surface,
                    border = BorderStroke(1.dp, p.border),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = ev.description,
                                fontFamily = HostGrotesk,
                                fontSize = 12.5.sp,
                                color = p.textPrimary,
                                maxLines = 1,
                            )
                            Text(
                                text = ev.dateStr,
                                fontFamily = HostGrotesk,
                                fontSize = 11.sp,
                                color = p.textMuted,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        val sign = if (ev.delta >= 0) "+" else ""
                        Text(
                            text = "$sign${LocalRatingEngine.stripTrailingZeros(ev.delta)}",
                            fontFamily = HostGrotesk,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (ev.delta >= 0) p.positive else p.accent,
                        )
                    }
                }
            }
        }
    }
}
