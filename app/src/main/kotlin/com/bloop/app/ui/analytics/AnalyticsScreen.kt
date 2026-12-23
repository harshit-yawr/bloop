package com.bloop.app.ui.analytics

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bloop.app.ui.components.BloopCategoryBar
import com.bloop.app.ui.components.CozyCard
import com.bloop.app.ui.components.RollingMetricText
import com.bloop.app.ui.components.staggeredReveal
import com.bloop.app.ui.theme.BloopTheme
import com.bloop.app.ui.theme.FredokaFontFamily
import com.bloop.app.ui.theme.MontserratFontFamily
import com.bloop.core.data.AnalyticsSnapshot
import com.bloop.core.data.BloopDashboardSnapshot
import com.bloop.core.data.BloopSettings
import com.bloop.core.system.BloopSystemHub
import kotlin.math.roundToInt

/**
 * Rich visual analytics dashboard with smooth cubic Bézier line charts, vertical gradient
 * faded areas under every curve, animated draw-in reveals, dashed goal lines, and touch scrubbing.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AnalyticsContent(
    hub: BloopSystemHub,
    settings: BloopSettings,
    snapshot: BloopDashboardSnapshot,
    modifier: Modifier = Modifier
) {
    val pal = BloopTheme.palette
    var rangeIndex by remember { mutableIntStateOf(0) } // 0=7D, 1=14D, 2=30D
    val days = when (rangeIndex) { 1 -> 14; 2 -> 30; else -> 7 }

    val analytics: AnalyticsSnapshot = remember(days, snapshot.todayWaterGlasses, snapshot.todayFocusMinutes, snapshot.todayNotifStats, snapshot.recentMoods.size) {
        hub.repository.buildAnalytics(days)
    }

    val focusLabels = remember(analytics.focusByDay) { analytics.focusByDay.keys.map { it.takeLast(2) } }
    val focusValues = remember(analytics.focusByDay) { analytics.focusByDay.values.map { it.toFloat() } }

    val waterLabels = remember(analytics.waterByDay) { analytics.waterByDay.keys.map { it.takeLast(2) } }
    val waterValues = remember(analytics.waterByDay) { analytics.waterByDay.values.map { it.toFloat() } }

    val notifLabels = remember(analytics.notifByDay) { analytics.notifByDay.keys.map { it.takeLast(2) } }
    val notifReceived = remember(analytics.notifByDay) { analytics.notifByDay.values.map { it.totalReceived.toFloat() } }
    val notifBlocked = remember(analytics.notifByDay) { analytics.notifByDay.values.map { it.blocked.toFloat() } }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Range selector: 7D / 14D / 30D
        BloopCategoryBar(
            labels = listOf("7 Days", "14 Days", "30 Days"),
            selectedIndex = rangeIndex,
            onSelect = { rangeIndex = it }
        )

        // 2x2 Summary KPI Bento Grid
        Row(Modifier.fillMaxWidth().staggeredReveal(0, days), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AnalyticsKpiCard("Focus Total", "${analytics.totalFocusMinutes}m", "avg ${analytics.avgFocusPerDay}m / day", pal.mint, Modifier.weight(1f))
            AnalyticsKpiCard("Hydration", "${analytics.totalWaterGlasses}", "avg ${"%.1f".format(analytics.avgWaterPerDay)} / day", pal.sky, Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth().staggeredReveal(1, days), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AnalyticsKpiCard("Notifications", "${analytics.totalNotifications}", "${analytics.totalBlocked} blocked", pal.accentViolet, Modifier.weight(1f))
            AnalyticsKpiCard("Streak", "${snapshot.focusStreakDays}d", if (analytics.bestDayKey.isNotEmpty()) "best ${analytics.bestDayKey.takeLast(5)}" else "${snapshot.flowers.size} blooms", pal.amber, Modifier.weight(1f))
        }

        // 1. Focus Minutes — Mint Smooth Line + Gradient Fade Area
        CozyCard(Modifier.staggeredReveal(2, days)) {
            ChartHeader(
                title = "Focus Momentum",
                subtitle = "Completed minutes per day · tap or drag graph",
                badge = "${analytics.totalFocusMinutes}m",
                accent = pal.mint
            )
            Spacer(Modifier.height(10.dp))
            SmoothAreaLineChart(
                labels = focusLabels,
                primarySeries = ChartSeries("Focus", focusValues, pal.mint),
                unit = "m",
                animKey = "focus_$days"
            )
        }

        // 2. Hydration Trend — Sky Blue Smooth Line + Faded Area + Dashed Daily Goal
        CozyCard(Modifier.staggeredReveal(3, days)) {
            ChartHeader(
                title = "Hydration Wave",
                subtitle = "Glasses logged daily · dashed goal = ${settings.water.dailyGoalGlasses}",
                badge = "${analytics.totalWaterGlasses} gl",
                accent = pal.sky
            )
            Spacer(Modifier.height(10.dp))
            SmoothAreaLineChart(
                labels = waterLabels,
                primarySeries = ChartSeries("Water", waterValues, pal.sky),
                goalValue = settings.water.dailyGoalGlasses.toFloat(),
                unit = " gl",
                animKey = "water_$days"
            )
        }

        // 3. Notifications Handled vs Blocked — Dual Gradient Curves!
        CozyCard(Modifier.staggeredReveal(4, days)) {
            ChartHeader(
                title = "Notification Flow",
                subtitle = "Local-only counts (zero message text stored)",
                badge = "${analytics.totalNotifications} in",
                accent = pal.accentViolet
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                LegendDot("Handled", pal.accentViolet)
                LegendDot("Blocked", pal.amber)
            }
            Spacer(Modifier.height(10.dp))
            SmoothAreaLineChart(
                labels = notifLabels,
                primarySeries = ChartSeries("Handled", notifReceived, pal.accentViolet),
                secondarySeries = ChartSeries("Blocked", notifBlocked, pal.amber),
                unit = "",
                animKey = "notif_$days"
            )
            Spacer(Modifier.height(12.dp))
            val chatsSum = analytics.notifByDay.values.sumOf { it.chats }
            val mailSum = analytics.notifByDay.values.sumOf { it.emails }
            val otpSum = analytics.notifByDay.values.sumOf { it.otps }
            val alertSum = analytics.notifByDay.values.sumOf { it.alerts }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BreakdownChip("Chats", chatsSum, pal.sky)
                BreakdownChip("Gmail", mailSum, pal.amber)
                BreakdownChip("OTP", otpSum, pal.mint)
                BreakdownChip("Alerts", alertSum, pal.accentViolet)
                BreakdownChip("Blocked", analytics.totalBlocked, pal.coral)
            }
        }

        // 4. Mood Balance Proportional Distribution
        CozyCard(Modifier.staggeredReveal(5, days)) {
            Text("Mood Balance", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
            Spacer(Modifier.height(4.dp))
            if (analytics.moodCounts.isEmpty()) {
                Text("Log a mood in the Mood tab to see your emotional trend.", fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted)
            } else {
                val totalMoods = analytics.moodCounts.values.sum().coerceAtLeast(1)
                val moodColor: (String) -> Color = { id ->
                    when (id) {
                        "happy" -> pal.mint
                        "cozy" -> pal.amber
                        "focused" -> pal.accentViolet
                        "tired" -> pal.sky
                        "stressed" -> pal.coral
                        else -> pal.inkMuted
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier.fillMaxWidth().height(16.dp).clip(RoundedCornerShape(8.dp)),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    analytics.moodCounts.forEach { (id, count) ->
                        Box(
                            Modifier
                                .weight(count.toFloat() / totalMoods)
                                .fillMaxHeight()
                                .background(moodColor(id))
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    analytics.moodCounts.forEach { (id, count) ->
                        val pct = (count * 100f / totalMoods).roundToInt()
                        LegendDot("${id.replaceFirstChar { it.uppercase() }} $pct%", moodColor(id))
                    }
                }
            }
        }
    }
}

data class ChartSeries(
    val label: String,
    val values: List<Float>,
    val color: Color
)

/**
 * Custom zero-dependency smooth cubic Bézier area line chart with vertical faded gradient fill,
 * dashed gridlines, animated draw-in reveal, optional goal line, and interactive scrubbing tooltip.
 */
@Composable
fun SmoothAreaLineChart(
    labels: List<String>,
    primarySeries: ChartSeries,
    secondarySeries: ChartSeries? = null,
    goalValue: Float? = null,
    unit: String = "",
    animKey: Any = Unit,
    modifier: Modifier = Modifier
) {
    val pal = BloopTheme.palette
    val reveal = remember(animKey) { Animatable(0f) }
    var selectedIdx by remember(animKey) { mutableStateOf<Int?>(null) }

    LaunchedEffect(animKey) {
        reveal.snapTo(0f)
        reveal.animateTo(1f, tween(durationMillis = 780, easing = FastOutSlowInEasing))
    }

    val count = primarySeries.values.size
    if (count == 0) return

    val maxRaw = maxOf(
        primarySeries.values.maxOrNull() ?: 0f,
        secondarySeries?.values?.maxOrNull() ?: 0f,
        goalValue ?: 0f,
        4f
    )
    val maxY = maxRaw * 1.18f

    Column(modifier = modifier.fillMaxWidth()) {
        // Floating live tooltip row when scrubbing a data point
        val activeIdx = selectedIdx?.coerceIn(0, count - 1)
        if (activeIdx != null) {
            val lbl = labels.getOrElse(activeIdx) { "" }
            val v1 = primarySeries.values.getOrElse(activeIdx) { 0f }
            val v2 = secondarySeries?.values?.getOrElse(activeIdx) { 0f } ?: 0f
            Row(
                Modifier
                    .padding(bottom = 6.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(pal.elevated)
                    .border(1.dp, primarySeries.color.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Day $lbl", fontFamily = MontserratFontFamily, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = pal.inkPrimary)
                Text("${primarySeries.label}: ${formatChartNum(v1)}$unit", fontFamily = MontserratFontFamily, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = primarySeries.color)
                if (secondarySeries != null) {
                    Text("${secondarySeries.label}: ${formatChartNum(v2)}$unit", fontFamily = MontserratFontFamily, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = secondarySeries.color)
                }
            }
        }

        Row(Modifier.fillMaxWidth().height(152.dp), verticalAlignment = Alignment.CenterVertically) {
            // Y-axis mini labels
            Column(
                Modifier.width(28.dp).fillMaxHeight().padding(top = 6.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End
            ) {
                Text(formatChartNum(maxRaw), fontFamily = MontserratFontFamily, fontSize = 9.sp, color = pal.inkMuted)
                Text(formatChartNum(maxRaw * 0.5f), fontFamily = MontserratFontFamily, fontSize = 9.sp, color = pal.inkMuted)
                Text("0", fontFamily = MontserratFontFamily, fontSize = 9.sp, color = pal.inkMuted)
            }
            Spacer(Modifier.width(6.dp))

            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(top = 8.dp, bottom = 18.dp, end = 6.dp)
                    .pointerInput(count) {
                        detectTapGestures { pos ->
                            val idx = if (count <= 1) 0 else ((pos.x / size.width.coerceAtLeast(1)) * (count - 1)).roundToInt().coerceIn(0, count - 1)
                            selectedIdx = if (selectedIdx == idx) null else idx
                        }
                    }
                    .pointerInput(count) {
                        detectHorizontalDragGestures(
                            onDragEnd = {},
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                val idx = if (count <= 1) 0 else ((change.position.x / size.width.coerceAtLeast(1)) * (count - 1)).roundToInt().coerceIn(0, count - 1)
                                selectedIdx = idx
                            }
                        )
                    }
            ) {
                val w = size.width
                val h = size.height
                val stepX = if (count <= 1) w else w / (count - 1)

                // Subtle dashed gridlines
                val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))
                for (g in listOf(0f, 0.5f, 1f)) {
                    val gy = h * g
                    drawLine(
                        color = pal.border.copy(alpha = if (pal.isDark) 0.55f else 0.85f),
                        start = Offset(0f, gy),
                        end = Offset(w, gy),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = if (g < 1f) dash else null
                    )
                }

                // Optional daily goal line
                if (goalValue != null && goalValue > 0f) {
                    val gy = h - (goalValue / maxY).coerceIn(0f, 1f) * h
                    drawLine(
                        color = primarySeries.color.copy(alpha = 0.50f),
                        start = Offset(0f, gy),
                        end = Offset(w, gy),
                        strokeWidth = 1.2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f))
                    )
                }

                fun drawSmoothSeries(series: ChartSeries, fillAlphaTop: Float) {
                    val pts = series.values.mapIndexed { i, v ->
                        val x = if (count == 1) w * 0.5f else i * stepX
                        val y = h - (v / maxY).coerceIn(0f, 1f) * h
                        Offset(x, y)
                    }
                    val linePath = Path()
                    val areaPath = Path()
                    linePath.moveTo(pts.first().x, pts.first().y)
                    areaPath.moveTo(pts.first().x, h)
                    areaPath.lineTo(pts.first().x, pts.first().y)
                    for (i in 1 until pts.size) {
                        val prev = pts[i - 1]
                        val cur = pts[i]
                        val midX = (prev.x + cur.x) * 0.5f
                        linePath.cubicTo(midX, prev.y, midX, cur.y, cur.x, cur.y)
                        areaPath.cubicTo(midX, prev.y, midX, cur.y, cur.x, cur.y)
                    }
                    areaPath.lineTo(pts.last().x, h)
                    areaPath.close()

                    clipRect(right = w * reveal.value) {
                        // Faded vertical gradient area underneath the line!
                        drawPath(
                            path = areaPath,
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    series.color.copy(alpha = fillAlphaTop),
                                    series.color.copy(alpha = fillAlphaTop * 0.30f),
                                    series.color.copy(alpha = 0.0f)
                                ),
                                startY = 0f,
                                endY = h
                            )
                        )
                        // Soft outer glow stroke
                        drawPath(
                            path = linePath,
                            color = series.color.copy(alpha = 0.25f),
                            style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                        // Crisp primary colored line
                        drawPath(
                            path = linePath,
                            color = series.color,
                            style = Stroke(width = 2.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )

                        // Data dots (sparse when 30 days so chart stays crisp!)
                        val showEvery = when { count <= 10 -> 1; count <= 18 -> 2; else -> 4 }
                        pts.forEachIndexed { idx, pt ->
                            val isSel = selectedIdx == idx
                            if (isSel || idx % showEvery == 0 || idx == pts.lastIndex) {
                                drawCircle(
                                    color = pal.surface,
                                    radius = (if (isSel) 6.5.dp else 4.dp).toPx(),
                                    center = pt
                                )
                                drawCircle(
                                    color = series.color,
                                    radius = (if (isSel) 4.4.dp else 2.6.dp).toPx(),
                                    center = pt
                                )
                            }
                        }
                    }

                    // Active scrubber vertical guide line
                    activeIdx?.let { idx ->
                        val pt = pts[idx]
                        drawLine(
                            color = series.color.copy(alpha = 0.45f),
                            start = Offset(pt.x, 0f),
                            end = Offset(pt.x, h),
                            strokeWidth = 1.dp.toPx()
                        )
                    }
                }

                // Draw secondary curve behind primary for gorgeous layered fade depth
                if (secondarySeries != null) {
                    drawSmoothSeries(secondarySeries, fillAlphaTop = if (pal.isDark) 0.34f else 0.26f)
                }
                drawSmoothSeries(primarySeries, fillAlphaTop = if (pal.isDark) 0.46f else 0.34f)
            }
        }

        // X-axis date labels (evenly sampled so nothing overlaps on 14D / 30D)
        Row(
            Modifier.fillMaxWidth().padding(start = 34.dp, end = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val step = when { count <= 8 -> 1; count <= 16 -> 2; else -> 5 }
            labels.forEachIndexed { i, lbl ->
                if (i == 0 || i == labels.lastIndex || (i % step == 0 && i < labels.lastIndex - 1)) {
                    Text(
                        lbl,
                        fontFamily = MontserratFontFamily,
                        fontSize = 9.5.sp,
                        fontWeight = if (selectedIdx == i) FontWeight.Bold else FontWeight.Medium,
                        color = if (selectedIdx == i) primarySeries.color else pal.inkMuted
                    )
                }
            }
        }
    }
}

@Composable
private fun AnalyticsKpiCard(
    title: String,
    value: String,
    subtitle: String,
    tint: Color,
    modifier: Modifier = Modifier
) {
    val pal = BloopTheme.palette
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .background(pal.surface)
            .border(1.dp, pal.border, RoundedCornerShape(22.dp))
            .padding(14.dp)
    ) {
        Text(title, fontFamily = MontserratFontFamily, fontSize = 11.sp, color = pal.inkMuted, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        RollingMetricText(valueText = value, color = tint, fontSizeSp = 24)
        Spacer(Modifier.height(2.dp))
        Text(subtitle, fontFamily = MontserratFontFamily, fontSize = 10.sp, color = pal.inkMuted)
    }
}

@Composable
private fun ChartHeader(title: String, subtitle: String, badge: String, accent: Color) {
    val pal = BloopTheme.palette
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Column(Modifier.weight(1f)) {
            Text(title, fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
            Text(subtitle, fontFamily = MontserratFontFamily, fontSize = 10.5.sp, color = pal.inkMuted)
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(accent.copy(alpha = if (pal.isDark) 0.18f else 0.14f))
                .padding(horizontal = 10.dp, vertical = 4.dp)
        ) {
            Text(badge, fontFamily = MontserratFontFamily, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = accent)
        }
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    val pal = BloopTheme.palette
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(label, fontFamily = MontserratFontFamily, fontSize = 10.5.sp, color = pal.inkMuted, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun BreakdownChip(label: String, count: Int, color: Color) {
    val pal = BloopTheme.palette
    Row(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(color.copy(alpha = if (pal.isDark) 0.15f else 0.12f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(color))
        Text("$label $count", fontFamily = MontserratFontFamily, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = color)
    }
}

private fun formatChartNum(v: Float): String =
    if (v >= 100f || v % 1f == 0f) v.roundToInt().toString() else "%.1f".format(v)
