package com.cherry.app.ui.components

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cherry.app.reminders.ParsedReminder
import com.cherry.app.ui.theme.HostGrotesk
import com.cherry.app.ui.theme.LocalCherryPalette

private class SpanHighlightTransformation(
    private val spans: List<IntRange>,
    private val highlightColor: Color,
    private val highlightBg: Color,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        if (spans.isEmpty()) return TransformedText(text, OffsetMapping.Identity)
        val out = buildAnnotatedString {
            append(text.text)
            spans.forEach { range ->
                val start = range.first.coerceIn(0, text.length)
                val endExclusive = (range.last + 1).coerceIn(0, text.length)
                if (start < endExclusive) {
                    addStyle(
                        SpanStyle(
                            color = highlightColor,
                            background = highlightBg,
                            fontWeight = FontWeight.Medium,
                        ),
                        start,
                        endExclusive,
                    )
                }
            }
        }
        return TransformedText(out, OffsetMapping.Identity)
    }
}

/**
 * Todoist-inspired smart reminder field: highlights detected date/time phrases inline
 * in #FF5252 and shows a live 12-hour AM/PM preview chip before submit.
 */
@Composable
fun ReminderHighlightField(
    value: String,
    onValueChange: (String) -> Unit,
    parsed: ParsedReminder,
    dismissedMatch: Boolean,
    onDismissMatch: () -> Unit,
    onChipClick: () -> Unit,
    onSubmit: () -> Unit,
    placeholder: String = "Remind me to call Raj tomorrow at 11am",
    focusRequester: FocusRequester? = null,
    overrideChipLabel: String? = null,
    modifier: Modifier = Modifier,
) {
    val p = LocalCherryPalette.current
    val activeSpans = if (dismissedMatch || overrideChipLabel != null) emptyList() else parsed.highlightSpans
    val transformation = remember(activeSpans, p.accent, p.accentSoft) {
        SpanHighlightTransformation(activeSpans, p.accent, p.accentSoft)
    }

    val chipLabel = overrideChipLabel ?: if (!dismissedMatch) parsed.displayLabel else null

    Column(modifier = modifier.fillMaxWidth()) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = false,
            maxLines = 3,
            textStyle = TextStyle(
                fontFamily = HostGrotesk,
                fontSize = 15.sp,
                fontWeight = FontWeight.Normal,
                color = p.textPrimary,
                lineHeight = 22.sp,
            ),
            cursorBrush = SolidColor(p.accent),
            visualTransformation = transformation,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { onSubmit() }),
            modifier = Modifier
                .fillMaxWidth()
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier),
            decorationBox = { inner ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(p.inputBg)
                        .border(1.dp, p.borderStrong, RoundedCornerShape(10.dp))
                        .padding(horizontal = 13.dp, vertical = 12.dp),
                ) {
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            fontFamily = HostGrotesk,
                            fontSize = 14.5.sp,
                            color = p.textMuted,
                        )
                    }
                    inner()
                }
            },
        )

        AnimatedVisibility(visible = chipLabel != null) {
            Column {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(p.accentSoft)
                        .border(1.dp, p.accent.copy(alpha = 0.28f), RoundedCornerShape(50))
                        .clickable(onClick = onChipClick)
                        .padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Alarm,
                        contentDescription = null,
                        tint = p.accent,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = chipLabel.orEmpty(),
                        fontFamily = HostGrotesk,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = p.accent,
                    )
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(RoundedCornerShape(50))
                            .clickable(onClick = onDismissMatch),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear detected time",
                            tint = p.accent.copy(alpha = 0.85f),
                            modifier = Modifier.size(12.dp),
                        )
                    }
                }
            }
        }
    }
}
