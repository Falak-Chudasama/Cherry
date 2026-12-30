package com.cherry.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.cherry.app.R
import com.cherry.app.data.local.RatingEventEntity
import com.cherry.app.domain.DaysLeftBadge
import com.cherry.app.domain.HudFeedbackEvent
import com.cherry.app.domain.Tier
import com.cherry.app.ui.theme.DarkCanvas
import com.cherry.app.ui.theme.HostGrotesk
import com.cherry.app.ui.theme.LocalCherryPalette
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

fun tierPngRes(tier: Tier): Int = when (tier) {
    Tier.PROFESSIONAL -> R.drawable.tier_professional
    Tier.HARDENED -> R.drawable.tier_hardened
    Tier.VIOLENT -> R.drawable.tier_violent
    Tier.PSYCHO -> R.drawable.tier_psycho
}

fun tierGifRes(tier: Tier): Int = when (tier) {
    Tier.PROFESSIONAL -> R.raw.gif_professional
    Tier.HARDENED -> R.raw.gif_hardened
    Tier.VIOLENT -> R.raw.gif_violent
    Tier.PSYCHO -> R.raw.gif_psycho
}

@Composable
fun TierDot(
    tier: String,
    size: Dp = 6.dp,
    modifier: Modifier = Modifier,
) {
    val label = when (tier.lowercase()) {
        "routine" -> "Routine"
        "must do", "must" -> "Must Do"
        else -> "Should Do"
    }
    val color = when (tier.lowercase()) {
        "routine" -> Color(0xFF9333EA)
        "must do", "must" -> Color(0xFFDC2626)
        else -> Color(0xFFF97316)
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(color)
            .semantics { contentDescription = label },
    )
}

@Composable
fun CherryInputField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    minLines: Int = 1,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    textStyle: TextStyle? = null,
) {
    val p = LocalCherryPalette.current
    val resolvedStyle = textStyle ?: TextStyle(
        fontFamily = HostGrotesk,
        fontSize = 13.5.sp,
        fontWeight = FontWeight.Normal,
        color = p.textPrimary,
    )
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        singleLine = singleLine,
        minLines = minLines,
        keyboardOptions = keyboardOptions,
        textStyle = resolvedStyle,
        cursorBrush = SolidColor(p.accent),
        decorationBox = { inner ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(p.inputBg)
                    .border(1.dp, p.border, RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = resolvedStyle.copy(color = p.textMuted),
                    )
                }
                inner()
            }
        },
    )
}

@Composable
fun <T> CherryDropdown(
    label: String,
    selectedLabel: String,
    items: List<T>,
    itemLabel: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalCherryPalette.current
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 44.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(p.inputBg)
                .border(1.dp, p.border, RoundedCornerShape(10.dp))
                .clickable { expanded = true }
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = selectedLabel.ifBlank { label },
                color = if (selectedLabel.isBlank()) p.textMuted else p.textPrimary,
                fontFamily = HostGrotesk,
                fontSize = 13.5.sp,
                modifier = Modifier.weight(1f),
                maxLines = 1,
            )
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                tint = p.textMuted,
                modifier = Modifier.size(18.dp),
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier
                .background(p.surfaceElevated)
                .border(1.dp, p.borderStrong, RoundedCornerShape(8.dp)),
        ) {
            if (items.isEmpty()) {
                DropdownMenuItem(
                    text = {
                        Text(
                            "No options",
                            color = p.textMuted,
                            fontFamily = HostGrotesk,
                            fontSize = 13.sp,
                        )
                    },
                    onClick = { expanded = false },
                )
            } else {
                items.forEach { item ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                itemLabel(item),
                                color = p.textPrimary,
                                fontFamily = HostGrotesk,
                                fontSize = 13.5.sp,
                            )
                        },
                        onClick = {
                            expanded = false
                            onSelect(item)
                        },
                    )
                }
            }
        }
    }
}

@Composable
fun MetricPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    dotColor: Color? = null,
    isAlert: Boolean = false,
    showBorder: Boolean = true,
    onClick: (() -> Unit)? = null,
    tint: Color? = null,
    bgTint: Color? = null,
) {
    val p = LocalCherryPalette.current
    val resolvedBg = bgTint ?: when {
        isAlert -> p.accentSoft
        !showBorder -> p.surface
        else -> p.pillBg
    }
    val resolvedValueColor = tint ?: if (isAlert) p.accent else p.textPrimary
    val resolvedLabelColor = tint ?: if (isAlert) p.accent else p.textSecondary
    val resolvedBorder = when {
        isAlert -> null
        showBorder -> BorderStroke(1.dp, p.border)
        else -> null
    }
    val resolvedDotColor = dotColor ?: if (isAlert) p.accent else null

    val visualPill: @Composable () -> Unit = {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = resolvedBg,
            border = resolvedBorder,
            shadowElevation = 0.dp,
        ) {
            Row(
                modifier = Modifier
                    .defaultMinSize(minHeight = 28.dp)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (resolvedDotColor != null) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(resolvedDotColor),
                        )
                    }
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = resolvedLabelColor,
                        maxLines = 1,
                    )
                }
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = resolvedValueColor,
                    maxLines = 1,
                )
            }
        }
    }

    if (onClick != null) {
        // Expand invisible hit target to 40dp while keeping the visual pill compact at ~28dp.
        Box(
            modifier = modifier
                .heightIn(min = 40.dp)
                .clip(MaterialTheme.shapes.extraLarge)
                .clickable(role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            visualPill()
        }
    } else {
        Box(
            modifier = modifier.heightIn(min = 40.dp),
            contentAlignment = Alignment.Center,
        ) {
            visualPill()
        }
    }
}

@Composable
fun DaysLeftPill(badge: DaysLeftBadge) {
    val p = LocalCherryPalette.current
    val fg = if (badge.isUrgent) p.accent else p.textSecondary
    val bg = if (badge.isUrgent) p.accentSoft else p.pillBg
    Box(
        modifier = Modifier
            .clip(MaterialTheme.shapes.extraLarge)
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(
            text = badge.label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontFeatureSettings = "tnum",
            ),
            color = fg,
            maxLines = 1,
        )
    }
}

enum class CherryButtonVariant {
    PRIMARY,
    SECONDARY,
    GHOST,
    DESTRUCTIVE,
}

@Composable
fun CherryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: CherryButtonVariant = CherryButtonVariant.SECONDARY,
    enabled: Boolean = true,
) {
    val p = LocalCherryPalette.current
    val bg = when (variant) {
        CherryButtonVariant.PRIMARY -> p.accent
        CherryButtonVariant.SECONDARY -> p.inputBg
        CherryButtonVariant.GHOST -> Color.Transparent
        CherryButtonVariant.DESTRUCTIVE -> p.accentSoft
    }
    val fg = when (variant) {
        CherryButtonVariant.PRIMARY -> p.onAccent
        CherryButtonVariant.SECONDARY -> p.textPrimary
        CherryButtonVariant.GHOST -> p.textSecondary
        CherryButtonVariant.DESTRUCTIVE -> p.accent
    }
    val borderColor = when (variant) {
        CherryButtonVariant.SECONDARY -> p.border
        else -> Color.Transparent
    }
    val alpha = if (enabled) 1f else 0.45f

    Box(
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(50))
            .background(bg.copy(alpha = bg.alpha * alpha))
            .then(
                if (borderColor != Color.Transparent) {
                    Modifier.border(1.dp, borderColor, RoundedCornerShape(50))
                } else {
                    Modifier
                }
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontFamily = HostGrotesk,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = fg.copy(alpha = fg.alpha * alpha),
            maxLines = 1,
        )
    }
}

@Composable
fun SegmentedPills(
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    activeColors: Map<String, Color> = emptyMap(),
) {
    if (options.isEmpty()) return

    val p = LocalCherryPalette.current
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val defaultActiveBg = if (p.isDark) Color(0xFFF4F3EF) else Color(0xFF171715)
    val defaultActiveFg = if (p.isDark) Color(0xFF121211) else Color.White

    val count = options.size
    val maxIdx = (count - 1).coerceAtLeast(0).toFloat()
    val selectedIndex = options.indexOf(selected).coerceAtLeast(0)

    val springSpec = remember {
        spring<Float>(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.82f)
    }

    var trackWidthPx by remember { mutableFloatStateOf(0f) }
    var trackHeightPx by remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }
    var lastHapticIdx by remember { mutableIntStateOf(selectedIndex) }
    val indicatorPos = remember { Animatable(selectedIndex.toFloat()) }

    val currentOptions by rememberUpdatedState(options)
    val currentSelectedIndex by rememberUpdatedState(selectedIndex)
    val currentOnSelect by rememberUpdatedState(onSelect)

    LaunchedEffect(selectedIndex, count) {
        if (!isDragging) {
            val target = selectedIndex.toFloat().coerceIn(0f, maxIdx)
            indicatorPos.animateTo(target, springSpec)
            lastHapticIdx = selectedIndex
        }
    }

    val gapPx = with(density) { 2.dp.toPx() }
    val segWidthPx = if (trackWidthPx > 0f) {
        ((trackWidthPx - gapPx * (count - 1)) / count).coerceAtLeast(1f)
    } else {
        0f
    }
    val stridePx = segWidthPx + gapPx

    fun activeBgFor(idx: Int): Color {
        val opt = options[idx.coerceIn(0, options.lastIndex)]
        return activeColors[opt] ?: defaultActiveBg
    }

    fun activeFgFor(idx: Int): Color {
        val opt = options[idx.coerceIn(0, options.lastIndex)]
        // Keep white label text on orange Should / Should Do active pill in both themes
        if (opt == "Should" || opt == "Should Do") return Color.White
        val bg = activeColors[opt] ?: return defaultActiveFg
        val bgLum = bg.luminance()
        val contrastWhite = 1.05f / (bgLum + 0.05f)
        val contrastDark = (bgLum + 0.05f) / (DarkCanvas.luminance() + 0.05f)
        return if (contrastDark > contrastWhite) DarkCanvas else Color.White
    }

    val pos = indicatorPos.value.coerceIn(0f, maxIdx)
    val lowIdx = floor(pos).toInt().coerceIn(0, options.lastIndex)
    val highIdx = ceil(pos).toInt().coerceIn(0, options.lastIndex)
    val frac = (pos - lowIdx).coerceIn(0f, 1f)
    val pillBg = lerp(activeBgFor(lowIdx), activeBgFor(highIdx), frac)

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(p.surfaceElevated)
            .border(1.dp, p.border, RoundedCornerShape(50))
            .padding(3.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged {
                    trackWidthPx = it.width.toFloat()
                    trackHeightPx = it.height.toFloat()
                }
                .pointerInput(count) {
                    if (count <= 1) return@pointerInput
                    var anchorWithinPillPx = 0f
                    var grabbedPill = false
                    var dragOriginX = 0f
                    var dragAccumX = 0f
                    var dragPosFloat = 0f

                    detectHorizontalDragGestures(
                        onDragStart = { startOffset ->
                            val w = size.width.toFloat()
                            val segW = ((w - gapPx * (count - 1)) / count).coerceAtLeast(1f)
                            val stride = segW + gapPx
                            val pillLeft = indicatorPos.value * stride
                            grabbedPill = startOffset.x in pillLeft..(pillLeft + segW)
                            anchorWithinPillPx = if (grabbedPill) startOffset.x - pillLeft else segW / 2f
                            dragOriginX = startOffset.x
                            dragAccumX = 0f
                            dragPosFloat = indicatorPos.value.coerceIn(0f, (count - 1).toFloat())
                            lastHapticIdx = dragPosFloat.roundToInt().coerceIn(0, count - 1)
                            isDragging = true
                            if (!grabbedPill) {
                                val nextPos = ((startOffset.x - anchorWithinPillPx) / stride)
                                    .coerceIn(0f, (count - 1).toFloat())
                                dragPosFloat = nextPos
                                scope.launch { indicatorPos.snapTo(nextPos) }
                                val crossed = nextPos.roundToInt().coerceIn(0, count - 1)
                                if (crossed != lastHapticIdx) {
                                    lastHapticIdx = crossed
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val w = size.width.toFloat()
                            val segW = ((w - gapPx * (count - 1)) / count).coerceAtLeast(1f)
                            val stride = segW + gapPx
                            dragAccumX += dragAmount
                            val targetLeft = (dragOriginX + dragAccumX) - anchorWithinPillPx
                            val nextPos = (targetLeft / stride).coerceIn(0f, (count - 1).toFloat())
                            dragPosFloat = nextPos
                            scope.launch { indicatorPos.snapTo(nextPos) }
                            val crossed = nextPos.roundToInt().coerceIn(0, count - 1)
                            if (crossed != lastHapticIdx) {
                                lastHapticIdx = crossed
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        },
                        onDragEnd = {
                            val target = dragPosFloat.roundToInt().coerceIn(0, count - 1)
                            isDragging = false
                            scope.launch { indicatorPos.animateTo(target.toFloat(), springSpec) }
                            if (target != currentSelectedIndex) {
                                currentOnSelect(currentOptions[target])
                            }
                        },
                        onDragCancel = {
                            isDragging = false
                            scope.launch {
                                indicatorPos.animateTo(currentSelectedIndex.toFloat(), springSpec)
                            }
                        },
                    )
                },
        ) {
            // Single sliding active pill following finger with spring snap
            if (segWidthPx > 0f && trackHeightPx > 0f) {
                Box(
                    modifier = Modifier
                        .offset { IntOffset((pos * stridePx).roundToInt(), 0) }
                        .width(with(density) { segWidthPx.toDp() })
                        .height(with(density) { trackHeightPx.toDp() })
                        .clip(RoundedCornerShape(50))
                        .background(pillBg),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                options.forEachIndexed { idx, opt ->
                    val proximity = (1f - abs(idx - pos)).coerceIn(0f, 1f)
                    val fg = lerp(p.textMuted, activeFgFor(idx), proximity)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(50))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {
                                if (idx != selectedIndex) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                onSelect(opt)
                            }
                            .padding(vertical = 7.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = opt,
                            fontFamily = HostGrotesk,
                            fontSize = 12.5.sp,
                            fontWeight = if (proximity > 0.5f) FontWeight.SemiBold else FontWeight.Medium,
                            color = fg,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

object CherrySliderColors {
    fun tierFilter(isDark: Boolean): Map<String, Color> = if (isDark) {
        mapOf(
            "All" to Color(0xFFF4F3EF),
            "Routine" to Color(0xFFA855F7),   // Vivid Purple
            "Must" to Color(0xFFFF2E2E),      // True Pure Red (distinct from coral accent)
            "Must Do" to Color(0xFFFF2E2E),
            "Should" to Color(0xFFFB923C),    // Vivid Orange
            "Should Do" to Color(0xFFFB923C),
        )
    } else {
        mapOf(
            "All" to Color(0xFF222222),
            "Routine" to Color(0xFF9333EA),   // Vivid Purple
            "Must" to Color(0xFFDC2626),      // True Deep Red (distinct from coral accent)
            "Must Do" to Color(0xFFDC2626),
            "Should" to Color(0xFFF97316),    // Proper Vivid Orange
            "Should Do" to Color(0xFFF97316),
        )
    }

    fun status(isDark: Boolean): Map<String, Color> = if (isDark) {
        mapOf(
            "Not started" to Color(0xFF9CA3AF), // Gray
            "In progress" to Color(0xFFFACC15), // Yellow
            "Done" to Color(0xFF4ADE80),        // Green
        )
    } else {
        mapOf(
            "Not started" to Color(0xFF52525B), // Gray
            "In progress" to Color(0xFFEAB308), // Bright Yellow
            "Done" to Color(0xFF22C55E),        // Vivid Green
        )
    }

    val TIER_FILTER: Map<String, Color> = tierFilter(isDark = false)
    val STATUS: Map<String, Color> = status(isDark = false)
}

@Composable
fun TierAvatar(
    tier: Tier,
    size: Dp,
    showRing: Boolean = true,
) {
    val ringColor = tier.darkColor // Real locked tier color in both modes
    val innerSize = if (showRing) size * 0.72f else size * 0.84f
    Box(
        modifier = Modifier
            .size(size)
            .then(
                if (showRing) {
                    Modifier.border(1.5.dp, ringColor, CircleShape)
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(tierPngRes(tier)),
            contentDescription = tier.label,
            modifier = Modifier
                .size(innerSize)
                .offset(y = 0.5.dp),
            contentScale = ContentScale.Fit,
        )
    }
}

/**
 * Middle-right floating Temperament HUD matching real webapp TemperamentHud.tsx:
 * inline Host Grotesk delta on the LEFT (with subtle halo) + compact 32dp GIF on the RIGHT,
 * no background, no circle, no percentage sign.
 */
@Composable
fun TemperamentHudOverlay(
    event: HudFeedbackEvent?,
    modifier: Modifier = Modifier,
) {
    val p = LocalCherryPalette.current
    val context = LocalContext.current
    val slideOffsetPx = with(LocalDensity.current) { 14.dp.roundToPx() }
    val enterEasing = remember { CubicBezierEasing(0.22f, 1f, 0.36f, 1f) }
    val exitEasing = remember { CubicBezierEasing(0.4f, 0f, 1f, 1f) }
    // Keep last non-null event alive during exit animation so fade-out + slide-down plays smoothly
    var lastEvent by remember { mutableStateOf(event) }
    if (event != null) lastEvent = event

    AnimatedVisibility(
        visible = event != null,
        modifier = modifier,
        enter = fadeIn(tween(450, easing = enterEasing)) +
            slideInVertically(tween(450, easing = enterEasing)) { slideOffsetPx },
        exit = fadeOut(tween(480, easing = exitEasing)) +
            slideOutVertically(tween(480, easing = exitEasing)) { slideOffsetPx },
    ) {
        val shown = event ?: lastEvent
        if (shown != null) {
            val tierColor = if (p.isDark) shown.displayTier.darkColor else shown.displayTier.lightTextColor
            val haloColor = if (p.isDark) Color(0xE6121211) else Color(0xF2FFFFFF)
            val sign = if (shown.isGain) "+" else "-"
            val formattedDelta = "$sign${"%.2f".format(abs(shown.delta)).trimEnd('0').trimEnd('.')}"

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = formattedDelta,
                    style = TextStyle(
                        fontFamily = HostGrotesk,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = tierColor,
                        shadow = Shadow(
                            color = haloColor,
                            offset = Offset.Zero,
                            blurRadius = 6f,
                        ),
                    ),
                )
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(tierGifRes(shown.displayTier))
                        .build(),
                    contentDescription = shown.displayTier.label,
                    modifier = Modifier.size(32.dp),
                    contentScale = ContentScale.Fit,
                )
            }
        }
    }
}

/**
 * Morning settlement notification card (left-side popup).
 */
@Composable
fun MorningSettlementCard(
    events: List<RatingEventEntity>,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalCherryPalette.current
    if (events.isEmpty()) return
    val gain = events.filter { it.delta > 0 }.sumOf { it.delta }
    val loss = events.filter { it.delta < 0 }.sumOf { it.delta }

    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier = modifier
            .fillMaxWidth(0.84f)
            .shadow(
                elevation = if (p.isDark) 4.dp else 12.dp,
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
            ),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Overnight update",
                    style = MaterialTheme.typography.titleMedium,
                    color = p.textPrimary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (gain > 0) {
                        Text(
                            "+${com.cherry.app.domain.LocalRatingEngine.stripTrailingZeros(gain)}",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = p.positive,
                        )
                    }
                    if (loss < 0) {
                        Text(
                            com.cherry.app.domain.LocalRatingEngine.stripTrailingZeros(loss),
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = p.accent,
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            events.take(4).forEachIndexed { idx, ev ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = ev.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = p.textSecondary,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = (if (ev.delta >= 0) "+" else "") + com.cherry.app.domain.LocalRatingEngine.stripTrailingZeros(ev.delta),
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = if (ev.delta >= 0) p.positive else p.accent,
                    )
                }
                if (idx < events.take(4).lastIndex) {
                    HorizontalDivider(thickness = 1.dp, color = p.border)
                }
            }
            Spacer(Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .align(Alignment.End)
                    .heightIn(min = 38.dp)
                    .clip(RoundedCornerShape(50))
                    .background(p.selectedChipRing)
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = 18.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "Got it",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (p.isDark) Color(0xFF121211) else Color.White,
                )
            }
        }
    }
}
