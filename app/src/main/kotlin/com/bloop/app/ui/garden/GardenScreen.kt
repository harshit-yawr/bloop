package com.bloop.app.ui.garden

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bloop.app.ui.analytics.AnalyticsContent
import com.bloop.app.ui.components.AnimatedWaterCup
import com.bloop.app.ui.components.BloopCategoryBar
import com.bloop.app.ui.components.BloopPillChip
import com.bloop.app.ui.components.CozyCard
import com.bloop.app.ui.components.RollingMetricText
import com.bloop.app.ui.components.bounceClick
import com.bloop.app.ui.components.staggeredReveal
import com.bloop.app.ui.theme.BloopTheme
import com.bloop.app.ui.theme.FredokaFontFamily
import com.bloop.app.ui.theme.MontserratFontFamily
import com.bloop.core.data.BloopDashboardSnapshot
import com.bloop.core.data.BloopSettings
import com.bloop.core.system.BloopSystemHub
import com.bloop.sprites.GardenFlowerKind
import com.bloop.sprites.PixelSpritePainter

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GardenScreen(
    hub: BloopSystemHub,
    settings: BloopSettings,
    snapshot: BloopDashboardSnapshot,
    initialCategory: Int = 0,
    modifier: Modifier = Modifier
) {
    val pal = BloopTheme.palette
    val spritePainter = remember { PixelSpritePainter() }
    var category by remember(initialCategory) { mutableIntStateOf(initialCategory) } // 0=Stats, 1=Blooms, 2=Water, 3=Mood, 4=Notes
    var noteText by remember { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp)
            .padding(top = 12.dp, bottom = 108.dp)
    ) {
        Text("Stats & Garden", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 28.sp, color = pal.inkPrimary)
        Text("Smooth trend graphs, blooms, hydration, mood log, and notes.", fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkMuted)
        Spacer(Modifier.height(14.dp))

        BloopCategoryBar(
            labels = listOf("Stats", "Blooms", "Water", "Mood", "Notes"),
            selectedIndex = category,
            onSelect = { category = it }
        )
        Spacer(Modifier.height(14.dp))

        AnimatedContent(
            targetState = category,
            transitionSpec = {
                val dir = if (targetState >= initialState) 1 else -1
                (fadeIn() + slideInHorizontally(spring(dampingRatio = 0.72f, stiffness = 340f)) { it / 12 * dir }) togetherWith
                    (fadeOut() + slideOutHorizontally { -it / 14 * dir })
            },
            label = "gardenCategory"
        ) { cat ->
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (cat) {
                    0 -> AnalyticsContent(hub = hub, settings = settings, snapshot = snapshot)
                    1 -> {
                        CozyCard(Modifier.staggeredReveal(0, cat)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                RollingMetricText("${snapshot.flowers.size} blooms", pal.inkPrimary, fontSizeSp = 22)
                                Text("${snapshot.focusStreakDays}d streak", color = pal.mint, fontFamily = MontserratFontFamily, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                            Spacer(Modifier.height(10.dp))
                            if (snapshot.flowers.isEmpty()) {
                                Text("Finish a focus session on Day or the island to plant your very first pixel bloom!", fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkMuted)
                            } else {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    snapshot.flowers.take(24).forEachIndexed { idx, fl ->
                                        val kind = GardenFlowerKind.byId(fl.flowerKindId)
                                        val bmp = remember(kind) { hub.spriteCache.getStatic(kind.drawableRes) }
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            modifier = Modifier.staggeredReveal(idx.coerceAtMost(8), cat)
                                        ) {
                                            Canvas(Modifier.size(48.dp)) {
                                                drawIntoCanvas { c ->
                                                    spritePainter.drawStatic(c.nativeCanvas, bmp, android.graphics.RectF(0f, 0f, size.width, size.height))
                                                }
                                            }
                                            Text("${fl.focusMinutes}m", fontFamily = MontserratFontFamily, fontSize = 10.sp, color = pal.inkMuted)
                                        }
                                    }
                                }
                            }
                        }

                        // Flower Almanac Legend Card
                        val countsByKind = remember(snapshot.flowers) {
                            snapshot.flowers.groupingBy { it.flowerKindId }.eachCount()
                        }
                        val almanacRows = remember {
                            listOf(
                                GardenFlowerKind.SPROUT to "<5m",
                                GardenFlowerKind.DAISY to "5m+",
                                GardenFlowerKind.TULIP to "15m+",
                                GardenFlowerKind.LAVENDER to "20m+",
                                GardenFlowerKind.SUNFLOWER to "25m+",
                                GardenFlowerKind.SAKURA to "40m+",
                                GardenFlowerKind.MOONFLOWER to "50m+"
                            )
                        }
                        CozyCard(Modifier.staggeredReveal(1, cat)) {
                            Text("Flower Almanac", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
                            Text("Longer focus sessions unlock rarer blooms in your garden.", fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted)
                            Spacer(Modifier.height(10.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                almanacRows.forEach { (kind, req) ->
                                    val count = countsByKind[kind.id] ?: 0
                                    val bmp = remember(kind) { hub.spriteCache.getStatic(kind.drawableRes) }
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier
                                            .width(72.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(if (count > 0) pal.mint.copy(alpha = if (pal.isDark) 0.14f else 0.12f) else pal.elevated)
                                            .padding(vertical = 8.dp, horizontal = 4.dp)
                                            .graphicsLayer { alpha = if (count > 0) 1f else 0.55f }
                                    ) {
                                        Canvas(Modifier.size(34.dp)) {
                                            drawIntoCanvas { c ->
                                                spritePainter.drawStatic(c.nativeCanvas, bmp, android.graphics.RectF(0f, 0f, size.width, size.height))
                                            }
                                        }
                                        Spacer(Modifier.height(3.dp))
                                        Text(kind.label, fontFamily = MontserratFontFamily, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold, color = pal.inkPrimary, maxLines = 1)
                                        Text(
                                            if (count > 0) "$req · ×$count" else req,
                                            fontFamily = MontserratFontFamily,
                                            fontSize = 9.sp,
                                            color = if (count > 0) pal.mint else pal.inkMuted
                                        )
                                    }
                                }
                            }
                        }
                    }

                    2 -> {
                        CozyCard(Modifier.staggeredReveal(0, cat)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                AnimatedWaterCup(snapshot.todayWaterGlasses, settings.water.dailyGoalGlasses)
                                Spacer(Modifier.width(16.dp))
                                Column {
                                    Text("7-Day Hydration", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = pal.inkPrimary)
                                    Text("Goal: ${settings.water.dailyGoalGlasses} glasses per day", fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkMuted)
                                }
                            }
                            Spacer(Modifier.height(14.dp))
                            val goal = settings.water.dailyGoalGlasses.coerceAtLeast(1)
                            Row(
                                Modifier.fillMaxWidth().height(104.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.Bottom
                            ) {
                                snapshot.weeklyWater.entries.forEach { (day, count) ->
                                    val targetFrac = (count.toFloat() / goal).coerceIn(0.10f, 1f)
                                    val animFrac by animateFloatAsState(
                                        targetValue = targetFrac,
                                        animationSpec = spring(dampingRatio = 0.56f, stiffness = 200f),
                                        label = "barGrow"
                                    )
                                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                                        Text("$count", fontFamily = MontserratFontFamily, fontSize = 10.sp, color = pal.inkMuted)
                                        Spacer(Modifier.height(4.dp))
                                        Box(
                                            Modifier
                                                .width(24.dp)
                                                .height((66f * animFrac).dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(if (count >= goal) pal.mint else pal.sky)
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        Text(day.takeLast(2), fontFamily = MontserratFontFamily, fontSize = 10.sp, color = pal.inkMuted)
                                    }
                                }
                            }
                        }
                    }

                    3 -> {
                        CozyCard(Modifier.staggeredReveal(0, cat)) {
                            Text("How are you feeling?", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = pal.inkPrimary)
                            Spacer(Modifier.height(10.dp))
                            val moods = listOf("happy" to "Happy", "cozy" to "Cozy", "focused" to "Focused", "tired" to "Tired", "stressed" to "Stressed")
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                moods.forEach { (id, label) ->
                                    BloopPillChip(label, settings.moodToday == id) {
                                        hub.repository.logMood(id)
                                    }
                                }
                            }
                        }
                        if (snapshot.recentMoods.isNotEmpty()) {
                            CozyCard(Modifier.staggeredReveal(1, cat)) {
                                Text("Recent Mood History", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
                                Spacer(Modifier.height(8.dp))
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    snapshot.recentMoods.take(12).forEach { entry ->
                                        val tint = when (entry.moodId) {
                                            "happy" -> pal.mint
                                            "cozy" -> pal.amber
                                            "focused" -> pal.accentViolet
                                            "tired" -> pal.sky
                                            "stressed" -> pal.coral
                                            else -> pal.inkMuted
                                        }
                                        val label = entry.moodId.replaceFirstChar { it.uppercase() }
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(tint.copy(alpha = if (pal.isDark) 0.16f else 0.12f))
                                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                        ) {
                                            Text(label, fontFamily = MontserratFontFamily, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = tint)
                                            Text(entry.dayKey.takeLast(5), fontFamily = MontserratFontFamily, fontSize = 9.sp, color = pal.inkMuted)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        CozyCard(Modifier.staggeredReveal(0, cat)) {
                            Text("Quick Notes (${snapshot.quickNotes.size})", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = pal.inkPrimary)
                            Spacer(Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = noteText, onValueChange = { noteText = it },
                                    placeholder = { Text("Capture a thought...", fontSize = 12.sp) },
                                    singleLine = true, shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                Button(onClick = {
                                    hub.repository.addQuickNote(noteText)
                                    noteText = ""
                                }, shape = RoundedCornerShape(16.dp)) { Text("Save") }
                            }
                            Spacer(Modifier.height(10.dp))
                            snapshot.quickNotes.take(12).forEach { note ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 3.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(pal.elevated)
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = note.done,
                                        onCheckedChange = { done -> hub.repository.toggleQuickNote(note.id, done) }
                                    )
                                    Text(
                                        note.text, modifier = Modifier.weight(1f),
                                        fontFamily = MontserratFontFamily, fontSize = 12.5.sp,
                                        color = if (note.done) pal.inkMuted else pal.inkPrimary
                                    )
                                    Text(
                                        "×", color = pal.coral, fontSize = 18.sp,
                                        modifier = Modifier.bounceClick(0.85f) { hub.repository.deleteQuickNote(note.id) }.padding(horizontal = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
