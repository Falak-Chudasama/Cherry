package com.cherry.app.ui.components

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.cherry.app.R
import com.cherry.app.data.local.RatingEventEntity
import com.cherry.app.domain.DaysLeftBadge
import com.cherry.app.domain.HudFeedbackEvent
import com.cherry.app.domain.Tier
import com.cherry.app.ui.theme.HostGrotesk
import com.cherry.app.ui.theme.LocalCherryPalette
import com.cherry.app.ui.theme.Newsreader
import kotlin.math.abs

fun tierPngRes(tier: Tier): Int = when (tier) {
    Tier.PROFESSIONAL -> R.drawable.tier_professional
    Tier.SOLDIER -> R.drawable.tier_soldier
    Tier.RECKLESS -> R.drawable.tier_reckless
    Tier.ROGUE -> R.drawable.tier_rogue
}

fun tierGifRes(tier: Tier): Int = when (tier) {
    Tier.PROFESSIONAL -> R.raw.gif_professional
    Tier.SOLDIER -> R.raw.gif_soldier
    Tier.RECKLESS -> R.raw.gif_reckless
    Tier.ROGUE -> R.raw.gif_rogue
}

@Composable
fun TierDot(tier: String, size: Dp = 7.dp) {
    val color = when (tier.lowercase()) {
        "routine" -> Color(0xFF60A5FA)
        "must do", "must" -> Color(0xFFFF5252)
        else -> Color(0xFFA3A096)
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(color)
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
        fontSize = 14.sp,
        fontWeight = FontWeight.Normal,
        color = p.textPrimary,
    )
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = singleLine,
        minLines = minLines,
        keyboardOptions = keyboardOptions,
        textStyle = resolvedStyle,
        cursorBrush = SolidColor(p.accent),
        decorationBox = { inner ->
            Box(
                modifier = modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(p.inputBg)
                    .border(1.dp, p.borderStrong, RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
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
                .clip(RoundedCornerShape(8.dp))
                .background(p.inputBg)
                .border(1.dp, p.borderStrong, RoundedCornerShape(8.dp))
                .clickable { expanded = true }
                .padding(horizontal = 12.dp, vertical = 10.dp),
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
    tint: Color,
    bgTint: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = bgTint,
        border = BorderStroke(1.dp, tint.copy(alpha = 0.24f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                text = label,
                fontFamily = HostGrotesk,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = tint.copy(alpha = 0.85f),
                maxLines = 1,
            )
            Text(
                text = value,
                fontFamily = HostGrotesk,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = tint,
                maxLines = 1,
            )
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
            .clip(RoundedCornerShape(50))
            .background(bg)
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(
            text = badge.label,
            fontFamily = HostGrotesk,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Medium,
            color = fg,
        )
    }
}

@Composable
fun SegmentedPills(
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalCherryPalette.current
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(p.surfaceElevated)
            .border(1.dp, p.border, RoundedCornerShape(50))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEach { opt ->
            val active = opt == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(50))
                    .background(if (active) p.bg else Color.Transparent)
                    .clickable { onSelect(opt) }
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = opt,
                    fontFamily = HostGrotesk,
                    fontSize = 12.5.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (active) p.textPrimary else p.textMuted,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
fun TierAvatar(
    tier: Tier,
    size: Dp,
    showRing: Boolean = false,
) {
    val p = LocalCherryPalette.current
    val ringColor = if (p.isDark) tier.darkColor else tier.lightTextColor
    Box(
        modifier = Modifier
            .size(size)
            .then(
                if (showRing) {
                    Modifier.border(2.dp, ringColor.copy(alpha = 0.7f), CircleShape)
                } else {
                    Modifier
                }
            )
            .clip(CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(tierPngRes(tier)),
            contentDescription = tier.label,
            modifier = Modifier.size(if (showRing) size - 4.dp else size),
            contentScale = ContentScale.Fit,
        )
    }
}

/**
 * Floating Temperament HUD overlay — appears right-middle with animated tier GIF + clean
 * thin Host Grotesk delta (no background, no circle, no percentage sign).
 */
@Composable
fun TemperamentHudOverlay(
    event: HudFeedbackEvent?,
    modifier: Modifier = Modifier,
) {
    val p = LocalCherryPalette.current
    val context = LocalContext.current

    AnimatedVisibility(
        visible = event != null,
        modifier = modifier,
        enter = fadeIn(tween(260)) + slideInVertically(tween(260)) { 18 },
        exit = fadeOut(tween(260)) + slideOutVertically(tween(260)) { 18 },
    ) {
        if (event != null) {
            val tierColor = if (p.isDark) event.displayTier.darkColor else event.displayTier.lightTextColor
            val sign = if (event.isGain) "+" else "-"
            val formattedDelta = "$sign${"%.2f".format(abs(event.delta)).trimEnd('0').trimEnd('.')}"

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(tierGifRes(event.displayTier))
                        .build(),
                    contentDescription = event.displayTier.label,
                    modifier = Modifier.size(64.dp),
                    contentScale = ContentScale.Fit,
                )
                Text(
                    text = formattedDelta,
                    fontFamily = HostGrotesk,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium,
                    color = tierColor,
                    letterSpacing = (-0.2).sp,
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

    Surface(
        modifier = modifier.fillMaxWidth(0.76f),
        shape = RoundedCornerShape(12.dp),
        color = p.surface,
        border = BorderStroke(1.dp, p.borderStrong),
        shadowElevation = 6.dp,
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Overnight update",
                    fontFamily = Newsreader,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = p.textPrimary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (gain > 0) {
                        Text(
                            "+${"%.1f".format(gain)}",
                            fontFamily = HostGrotesk,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = p.positive,
                        )
                    }
                    if (loss < 0) {
                        Text(
                            "%.1f".format(loss),
                            fontFamily = HostGrotesk,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = p.accent,
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            events.take(4).forEach { ev ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = ev.description,
                        fontFamily = HostGrotesk,
                        fontSize = 12.sp,
                        color = p.textSecondary,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = (if (ev.delta >= 0) "+" else "") + "%.1f".format(ev.delta),
                        fontFamily = HostGrotesk,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (ev.delta >= 0) p.positive else p.accent,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .align(Alignment.End)
                    .clip(RoundedCornerShape(8.dp))
                    .background(p.pillBg)
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    "Got it",
                    fontFamily = HostGrotesk,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = p.textPrimary,
                )
            }
        }
    }
}
