package com.cherry.app.widgets

import android.content.Context
import android.content.Intent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.cherry.app.CherryApp
import com.cherry.app.MainActivity
import com.cherry.app.R
import com.cherry.app.domain.CherryCalendar
import com.cherry.app.domain.LocalRatingEngine
import com.cherry.app.domain.Tier
import com.cherry.app.ui.overlay.QuickAddOverlayActivity

private val TASK_ID_KEY = ActionParameters.Key<String>("task_id")

class CompleteTaskAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val taskId = parameters[TASK_ID_KEY] ?: return
        val graph = (context.applicationContext as? CherryApp)?.graph ?: return
        graph.repository.setTaskStatus(taskId, "Done")
        TodayWidget().updateAll(context)
    }
}

object WidgetUpdater {
    suspend fun refreshAll(context: Context) {
        runCatching {
            val manager = GlanceAppWidgetManager(context)
            if (manager.getGlanceIds(TodayWidget::class.java).isNotEmpty()) {
                TodayWidget().updateAll(context)
            }
            if (manager.getGlanceIds(QuickBarWidget::class.java).isNotEmpty()) {
                QuickBarWidget().updateAll(context)
            }
        }
    }
}

class TodayWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val graph = (context.applicationContext as CherryApp).graph
        val today = CherryCalendar.todayLocal()
        val (_, pid) = CherryCalendar.getPeriodForDay(today)
        val meta = CherryCalendar.parsePeriodMeta(pid)
        val dayNum = CherryCalendar.getDayNumberInPeriod(today)

        val profile = graph.db.profileDao().getProfile()
        val period = graph.db.periodDao().getById(pid)
        val todayStr = CherryCalendar.formatDate(today)
        val tasks = graph.db.taskDao().getByPeriod(pid)
            .filter {
                LocalRatingEngine.getEffectiveStatus(it, todayStr) != "Done" &&
                    LocalRatingEngine.isScheduledOnDay(it, dayNum, meta.totalDays)
            }
            .sortedBy { it.orderIndex }
            .take(4)

        val tier = Tier.fromLabel(profile?.currentTier)
        val pct = LocalRatingEngine.stripTrailingZeros(profile?.currentPercent ?: 60.0)
        val keys = period?.remainingKeys ?: 3

        val addTaskIntent = Intent(context, QuickAddOverlayActivity::class.java).apply {
            putExtra(QuickAddOverlayActivity.EXTRA_MODE, "task")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val openAppIntent = Intent(context, MainActivity::class.java)

        val bg = ColorProvider(Color(0xFF1A1A18))
        val textPrimary = ColorProvider(Color(0xFFF4F3EF))
        val textMuted = ColorProvider(Color(0xFF9A978E))
        val accent = ColorProvider(Color(0xFFFF5252))
        val tierColor = ColorProvider(tier.darkColor)
        val rowBg = ColorProvider(Color(0xFF232320))

        provideContent {
            GlanceTheme {
                Column(
                    modifier = GlanceModifier
                        .fillMaxSize()
                        .cornerRadius(18.dp)
                        .background(bg)
                        .padding(14.dp),
                ) {
                    Row(
                        modifier = GlanceModifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = GlanceModifier.defaultWeight().clickable(actionStartActivity(openAppIntent)),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Image(
                                provider = ImageProvider(R.drawable.cherry_logo_dark),
                                contentDescription = "Cherry",
                                modifier = GlanceModifier.size(18.dp),
                            )
                            Spacer(GlanceModifier.width(6.dp))
                            Text(
                                text = "Cherry",
                                style = TextStyle(color = textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold),
                            )
                            Spacer(GlanceModifier.width(8.dp))
                            Text(
                                text = "$pct% · ${keys}K",
                                style = TextStyle(color = tierColor, fontSize = 12.sp, fontWeight = FontWeight.Medium),
                            )
                        }
                        Box(
                            modifier = GlanceModifier
                                .size(26.dp)
                                .cornerRadius(8.dp)
                                .background(accent)
                                .clickable(actionStartActivity(addTaskIntent)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "+",
                                style = TextStyle(color = ColorProvider(Color.White), fontSize = 16.sp, fontWeight = FontWeight.Bold),
                            )
                        }
                    }

                    Spacer(GlanceModifier.height(10.dp))

                    if (tasks.isEmpty()) {
                        Text(
                            text = "All clear for today",
                            style = TextStyle(color = textMuted, fontSize = 12.5.sp),
                        )
                    } else {
                        tasks.forEach { t ->
                            Row(
                                modifier = GlanceModifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                                    .cornerRadius(8.dp)
                                    .background(rowBg)
                                    .padding(horizontal = 10.dp, vertical = 7.dp)
                                    .clickable(actionRunCallback<CompleteTaskAction>(actionParametersOf(TASK_ID_KEY to t.taskId))),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "○",
                                    style = TextStyle(color = if (t.tier.equals("Must Do", true)) accent else textMuted, fontSize = 13.sp),
                                )
                                Spacer(GlanceModifier.width(8.dp))
                                Text(
                                    text = t.title,
                                    maxLines = 1,
                                    style = TextStyle(color = textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
                                )
                            }
                            Spacer(GlanceModifier.height(3.dp))
                        }
                    }
                }
            }
        }
    }
}

class TodayWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TodayWidget()
}
