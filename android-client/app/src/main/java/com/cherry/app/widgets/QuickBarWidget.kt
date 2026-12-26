package com.cherry.app.widgets

import android.content.Context
import android.content.Intent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.cherry.app.ui.overlay.QuickAddOverlayActivity

class QuickBarWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        fun overlayIntent(mode: String) = Intent(context, QuickAddOverlayActivity::class.java).apply {
            putExtra(QuickAddOverlayActivity.EXTRA_MODE, mode)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }

        val bg = ColorProvider(Color(0xFF1A1A18))
        val pill = ColorProvider(Color(0xFF252522))
        val accent = ColorProvider(Color(0xFFFF5252))
        val text = ColorProvider(Color(0xFFF4F3EF))

        provideContent {
            GlanceTheme {
                Row(
                    modifier = GlanceModifier
                        .fillMaxSize()
                        .cornerRadius(16.dp)
                        .background(bg)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    QuickChip("Task", accent, ColorProvider(Color.White), overlayIntent("task"), GlanceModifier.defaultWeight())
                    Spacer(GlanceModifier.width(6.dp))
                    QuickChip("Remind", pill, text, overlayIntent("reminder"), GlanceModifier.defaultWeight())
                    Spacer(GlanceModifier.width(6.dp))
                    QuickChip("JP", pill, text, overlayIntent("jp"), GlanceModifier.defaultWeight())
                    Spacer(GlanceModifier.width(6.dp))
                    QuickChip("Viol", pill, text, overlayIntent("violation"), GlanceModifier.defaultWeight())
                }
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun QuickChip(
    label: String,
    bg: ColorProvider,
    fg: ColorProvider,
    intent: Intent,
    modifier: GlanceModifier,
) {
    Box(
        modifier = modifier
            .cornerRadius(10.dp)
            .background(bg)
            .clickable(actionStartActivity(intent))
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = TextStyle(color = fg, fontSize = 12.sp, fontWeight = FontWeight.Medium),
        )
    }
}

class QuickBarWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = QuickBarWidget()
}
