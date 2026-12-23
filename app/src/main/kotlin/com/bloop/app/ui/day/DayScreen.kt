package com.bloop.app.ui.day

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import com.bloop.app.ui.components.AnimatedWaterCup
import com.bloop.app.ui.components.BloopCategoryBar
import com.bloop.app.ui.components.BloopHeroButton
import com.bloop.app.ui.components.BloopPillChip
import com.bloop.app.ui.components.CozyCard
import com.bloop.app.ui.components.RadialDayClockCompose
import com.bloop.app.ui.components.RollingMetricText
import com.bloop.app.ui.components.bounceClick
import com.bloop.app.ui.components.staggeredReveal
import com.bloop.app.ui.theme.BloopTheme
import com.bloop.app.ui.theme.FredokaFontFamily
import com.bloop.app.ui.theme.MontserratFontFamily
import com.bloop.core.data.BloopSettings
import com.bloop.core.system.BloopSystemHub
import com.bloop.core.system.BreathingPhase
import com.bloop.core.system.CompanionBrain
import com.bloop.core.system.DeviceCalendarInfo
import com.bloop.core.system.IslandState
import com.bloop.sprites.CoatPalette
import com.bloop.sprites.HatAccessory

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DayScreen(
    hub: BloopSystemHub,
    settings: BloopSettings,
    state: IslandState,
    hasCalendarPerm: Boolean,
    onRequestCalendar: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pal = BloopTheme.palette
    var category by remember { mutableIntStateOf(0) } // 0=Schedule, 1=Focus, 2=Habits, 3=Water, 4=Sleep
    val calendars = remember(hasCalendarPerm) { hub.calendarReader.listCalendars() }
    val coat = remember(settings.coatId) { CoatPalette.byId(settings.coatId) }
    val hat = remember(settings.hatId) { HatAccessory.byId(settings.hatId) }
    val mascotState = CompanionBrain.resolveMascotState(state, settings)
    val snapshot = hub.repository.snapshot.collectAsState().value

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp)
            .padding(top = 12.dp, bottom = 108.dp)
    ) {
        Text("Follow My Day", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 28.sp, color = pal.inkPrimary)
        Text("Schedule dial, Pomodoro focus, daily habits, hydration, and rest.", fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkMuted)
        Spacer(Modifier.height(14.dp))

        BloopCategoryBar(
            labels = listOf("Plan", "Focus", "Habits", "Water", "Sleep"),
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
            label = "dayCategory"
        ) { cat ->
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (cat) {
                    0 -> {
                        CozyCard(Modifier.staggeredReveal(0, cat)) {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                RadialDayClockCompose(hub.spriteCache, state.calendarBlocks, coat, hat, mascotState, size = 236.dp)
                            }
                            Spacer(Modifier.height(10.dp))
                            if (!hasCalendarPerm) {
                                BloopHeroButton("Connect Calendar (Read-Only)", onClick = onRequestCalendar)
                            } else if (state.calendarBlocks.isEmpty()) {
                                Text("No timed events left today. Calm open sky!", fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkMuted)
                            } else {
                                val fmt = remember { DateTimeFormatter.ofPattern("HH:mm") }
                                val zone = remember { ZoneId.systemDefault() }
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    state.calendarBlocks.take(8).forEach { blk ->
                                        val timeLabel = if (blk.allDay) "All day" else {
                                            val st = Instant.ofEpochMilli(blk.startMs).atZone(zone).toLocalTime().format(fmt)
                                            val en = Instant.ofEpochMilli(blk.endMs).atZone(zone).toLocalTime().format(fmt)
                                            "$st–$en"
                                        }
                                        Row(
                                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(pal.elevated).padding(horizontal = 12.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Box(Modifier.size(10.dp).clip(CircleShape).background(Color(blk.colorArgb)))
                                            Column(Modifier.weight(1f)) {
                                                Text(blk.title, fontFamily = MontserratFontFamily, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = pal.inkPrimary, maxLines = 1)
                                                if (blk.location.isNotBlank()) {
                                                    Text(blk.location, fontFamily = MontserratFontFamily, fontSize = 10.sp, color = pal.inkMuted, maxLines = 1)
                                                }
                                            }
                                            Text(timeLabel, fontFamily = MontserratFontFamily, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = pal.accentViolet)
                                        }
                                    }
                                }
                            }
                        }
                        if (calendars.isNotEmpty()) {
                            var showAllCalendars by remember { mutableStateOf(false) }
                            val cleanList = remember(calendars, showAllCalendars) {
                                val sorted = calendars.sortedWith(
                                    compareBy<DeviceCalendarInfo>(
                                        { it.displayName.contains("holiday", true) },
                                        { it.displayName.contains("@") },
                                        { it.displayName.lowercase() }
                                    )
                                )
                                if (showAllCalendars) sorted
                                else sorted
                                    .filterNot { it.displayName.contains("holiday", true) && it.displayName != "Holidays in India" }
                                    .distinctBy { it.displayName.lowercase() }
                            }
                            CozyCard(Modifier.staggeredReveal(1, cat)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Synced Calendars", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
                                    TextButton(onClick = { showAllCalendars = !showAllCalendars }) {
                                        Text(if (showAllCalendars) "Compact" else "Show all (${calendars.size})", fontSize = 11.5.sp)
                                    }
                                }
                                Text("Alert lead time: ${settings.calendar.meetingLeadMinutes} min before", fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted)
                                Slider(
                                    value = settings.calendar.meetingLeadMinutes.toFloat(),
                                    onValueChange = { m -> hub.repository.store.update { it.copy(calendar = it.calendar.copy(meetingLeadMinutes = m.toInt())) } },
                                    valueRange = 1f..30f
                                )
                                cleanList.forEach { cal ->
                                    val checked = settings.calendar.selectedCalendarIds.isEmpty() || cal.id in settings.calendar.selectedCalendarIds
                                    val shortName = if (cal.displayName.contains("@")) {
                                        cal.displayName.substringBefore("@").take(18) + " (Main)"
                                    } else cal.displayName
                                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(shortName, fontFamily = MontserratFontFamily, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = pal.inkPrimary, maxLines = 1)
                                            if (cal.accountName.contains("@") && !cal.displayName.contains("@")) {
                                                Text(cal.accountName, fontFamily = MontserratFontFamily, fontSize = 10.sp, color = pal.inkMuted, maxLines = 1)
                                            }
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        BloopPillChip(if (checked) "On" else "Off", checked) {
                                            hub.repository.store.update { s ->
                                                val base = s.calendar.selectedCalendarIds.ifEmpty { calendars.map { it.id }.toSet() }
                                                s.copy(calendar = s.calendar.copy(selectedCalendarIds = if (checked) base - cal.id else base + cal.id))
                                            }
                                            hub.refreshContext()
                                        }
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        var customMinutes by remember { mutableIntStateOf(settings.focus.defaultMinutes.coerceIn(5, 120)) }
                        var focusModeTab by remember { mutableIntStateOf(if (state.timer.isStopwatch) 1 else if (settings.focus.pomodoroEnabled) 2 else 0) }
                        CozyCard(Modifier.staggeredReveal(0, cat)) {
                            Text("Focus Session", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = pal.inkPrimary)
                            Spacer(Modifier.height(8.dp))
                            if (state.timer.isRunning) {
                                val phaseLbl = when {
                                    state.timer.isBreak -> if (state.timer.pomodoroPhase == "LONG_BREAK") "Pomodoro · Long Break" else "Pomodoro · Short Break"
                                    state.timer.isStopwatch -> "Stopwatch · Counting up"
                                    else -> "Countdown · ${state.timer.label}"
                                }
                                Text(phaseLbl, fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = if (state.timer.isBreak) pal.amber else pal.inkMuted)
                                Spacer(Modifier.height(4.dp))
                                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    RollingMetricText(state.timer.formatted(), if (state.timer.isBreak) pal.amber else pal.mint, fontSizeSp = 46)
                                }
                                if (settings.focus.pomodoroEnabled && !state.timer.isStopwatch) {
                                    Spacer(Modifier.height(6.dp))
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                                        repeat(4) { i ->
                                            Box(
                                                Modifier
                                                    .padding(horizontal = 4.dp)
                                                    .size(if (i == state.timer.pomodoroCycleIndex) 10.dp else 7.dp)
                                                    .clip(CircleShape)
                                                    .background(if (i <= state.timer.pomodoroCycleIndex) pal.mint else pal.border)
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    BloopPillChip(if (state.timer.isPaused) "Resume" else "Pause", true, Modifier.weight(1f)) { hub.timerEngine.pauseOrResume() }
                                    if (!state.timer.isStopwatch && !state.timer.isBreak) {
                                        BloopPillChip("+5m", false, Modifier.weight(1f)) { hub.timerEngine.addMinutes(5) }
                                    }
                                    BloopPillChip(if (state.timer.isBreak) "Skip" else "Finish", false, Modifier.weight(1f), accentColor = pal.mint) { hub.timerEngine.completeNow() }
                                    BloopPillChip("End", false, Modifier.weight(1f), accentColor = pal.coral) { hub.timerEngine.cancel() }
                                }
                            } else {
                                BloopCategoryBar(
                                    labels = listOf("Timer", "Stopwatch", "Pomodoro"),
                                    selectedIndex = focusModeTab,
                                    onSelect = { focusModeTab = it }
                                )
                                Spacer(Modifier.height(12.dp))
                                when (focusModeTab) {
                                    0 -> {
                                        Text("Every completed block plants a pixel bloom inside your Garden.", fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkMuted)
                                        Spacer(Modifier.height(10.dp))
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            settings.focus.presets.forEach { min ->
                                                BloopPillChip("${min} min", min == customMinutes) {
                                                    customMinutes = min
                                                    hub.repository.store.update { it.copy(focus = it.focus.copy(defaultMinutes = min, pomodoroEnabled = false)) }
                                                }
                                            }
                                        }
                                        Spacer(Modifier.height(12.dp))
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("Custom length", fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkPrimary, fontWeight = FontWeight.Medium)
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                BloopPillChip("−5", false) { customMinutes = (customMinutes - 5).coerceAtLeast(5) }
                                                Text("${customMinutes}m", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.mint)
                                                BloopPillChip("+5", false) { customMinutes = (customMinutes + 5).coerceAtMost(120) }
                                            }
                                        }
                                        Spacer(Modifier.height(12.dp))
                                        BloopHeroButton("Start ${customMinutes}m Focus Session", startColor = pal.mint, endColor = Color(0xFF28B885)) {
                                            hub.repository.store.update { it.copy(focus = it.focus.copy(defaultMinutes = customMinutes, pomodoroEnabled = false)) }
                                            hub.timerEngine.start(customMinutes, "Focus")
                                        }
                                    }
                                    1 -> {
                                        Text("Open-ended deep work session. Counts up live on the Island & Bloop mascot — tap Finish to grow a flower.", fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkMuted, lineHeight = 16.sp)
                                        Spacer(Modifier.height(14.dp))
                                        BloopHeroButton("Start Focus Stopwatch", startColor = pal.accentViolet, endColor = Color(0xFF28B885)) {
                                            hub.timerEngine.startStopwatch("Stopwatch")
                                        }
                                    }
                                    else -> {
                                        Text("Auto-cycles 4 focus sessions with short breaks and a long recharge break.", fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkMuted, lineHeight = 16.sp)
                                        Spacer(Modifier.height(10.dp))
                                        Text("Short break: ${settings.focus.shortBreakMinutes}m · Long break: ${settings.focus.longBreakMinutes}m", fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.amber, fontWeight = FontWeight.SemiBold)
                                        Slider(
                                            value = settings.focus.shortBreakMinutes.toFloat(),
                                            onValueChange = { m -> hub.repository.store.update { it.copy(focus = it.focus.copy(shortBreakMinutes = m.toInt())) } },
                                            valueRange = 3f..15f
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        BloopHeroButton("Start Pomodoro (${settings.focus.defaultMinutes}m / ${settings.focus.shortBreakMinutes}m)", startColor = pal.accentViolet, endColor = Color(0xFF8C63FF)) {
                                            hub.timerEngine.startPomodoro()
                                        }
                                    }
                                }
                            }
                        }

                        CozyCard(Modifier.staggeredReveal(1, cat)) {
                            Text("Guided Breathing (1 min)", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
                            Spacer(Modifier.height(6.dp))
                            if (state.breathing.active) {
                                val orbScale = when (state.breathing.phase) {
                                    BreathingPhase.INHALE -> 0.55f + 0.45f * state.breathing.phaseProgress01
                                    BreathingPhase.HOLD -> 1.0f
                                    BreathingPhase.EXHALE -> 1.0f - 0.45f * state.breathing.phaseProgress01
                                }
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                    Column(Modifier.weight(1f)) {
                                        Text(state.breathing.phase.label, fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = pal.sky)
                                        Text("Cycle ${state.breathing.cycleIndex + 1} of ${state.breathing.totalCycles}", fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted)
                                    }
                                    Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                                        Box(Modifier.size((52f * orbScale).dp).clip(CircleShape).background(pal.sky.copy(alpha = 0.35f)).border(2.dp, pal.sky, CircleShape))
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                BloopPillChip("Stop Breathing", false, Modifier.fillMaxWidth(), accentColor = pal.coral) { hub.timerEngine.stopBreathing() }
                            } else {
                                Text("4s inhale · 4s hold · 4s exhale synced with Bloop on the island.", fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted)
                                Spacer(Modifier.height(10.dp))
                                BloopPillChip("Start 1-Min Breathe", true, Modifier.fillMaxWidth(), accentColor = pal.sky) { hub.timerEngine.startBreathing() }
                            }
                        }
                    }

                    2 -> {
                        var newHabit by remember { mutableStateOf("") }
                        val donePct = if (snapshot.habits.isEmpty()) 0f else snapshot.todayHabitsDone.toFloat() / snapshot.habits.size
                        CozyCard(Modifier.staggeredReveal(0, cat)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                Column {
                                    Text("Daily Habits", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = pal.inkPrimary)
                                    Text("${snapshot.todayHabitsDone} of ${snapshot.habits.size} done today", fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted)
                                }
                                Text("${(donePct * 100).toInt()}%", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = pal.mint)
                            }
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = { donePct.coerceIn(0f, 1f) },
                                color = pal.mint,
                                trackColor = pal.elevated,
                                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))
                            )
                            Spacer(Modifier.height(12.dp))
                            snapshot.habits.forEach { habit ->
                                val done = habit.id in snapshot.todayDoneHabitIds
                                val streak = snapshot.habitStreaks[habit.id] ?: 0
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp)
                                        .bounceClick(0.96f) { hub.repository.toggleHabit(habit.id, !done) }
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(if (done) pal.mint.copy(alpha = 0.14f) else pal.elevated)
                                        .border(1.dp, if (done) pal.mint.copy(alpha = 0.45f) else pal.border, RoundedCornerShape(16.dp))
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        Modifier.size(26.dp).clip(CircleShape).background(if (done) pal.mint else pal.surface).border(1.5.dp, if (done) pal.mint else pal.inkMuted, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(if (done) "✓" else habit.emoji, color = if (done) Color.Black else pal.inkPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(habit.title, fontFamily = MontserratFontFamily, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (done) pal.mint else pal.inkPrimary)
                                        if (streak > 0) {
                                            Text("${streak}d streak", fontFamily = MontserratFontFamily, fontSize = 10.sp, color = pal.amber)
                                        }
                                    }
                                    Text(
                                        "×", color = pal.inkMuted, fontSize = 18.sp,
                                        modifier = Modifier.bounceClick(0.85f) { hub.repository.deleteHabit(habit.id) }.padding(horizontal = 6.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = newHabit,
                                    onValueChange = { newHabit = it },
                                    placeholder = { Text("Add a cozy habit...", fontSize = 12.sp) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                Button(onClick = {
                                    hub.repository.addHabit(newHabit, "✦")
                                    newHabit = ""
                                }, shape = RoundedCornerShape(16.dp)) { Text("Add") }
                            }
                        }
                    }

                    3 -> {
                        CozyCard(Modifier.staggeredReveal(0, cat)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                AnimatedWaterCup(current = snapshot.todayWaterGlasses, goal = settings.water.dailyGoalGlasses)
                                Spacer(Modifier.width(16.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("Daily Hydration", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = pal.inkPrimary)
                                    Text("Every ${settings.water.intervalMinutes} min · stays gentle until tapped", fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted)
                                    Spacer(Modifier.height(10.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        BloopPillChip("Drank +1", true, accentColor = pal.sky) { hub.timerEngine.confirmWater() }
                                        BloopPillChip("Snooze", false) { hub.timerEngine.snoozeWater(15) }
                                    }
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("Persistent reminder", fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkPrimary, modifier = Modifier.weight(1f))
                                Switch(
                                    checked = settings.water.enabled,
                                    onCheckedChange = { v ->
                                        hub.repository.store.update { it.copy(water = it.water.copy(enabled = v)) }
                                        hub.timerEngine.evaluateWaterDue()
                                    }
                                )
                            }
                            Text("Interval: ${settings.water.intervalMinutes} min", fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted)
                            Slider(
                                value = settings.water.intervalMinutes.toFloat(),
                                onValueChange = { m -> hub.repository.store.update { it.copy(water = it.water.copy(intervalMinutes = ((m / 15).toInt() * 15).coerceAtLeast(15))) } },
                                valueRange = 15f..180f
                            )
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Daily goal", fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkPrimary, fontWeight = FontWeight.Medium)
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    BloopPillChip("−", false) { hub.repository.store.update { it.copy(water = it.water.copy(dailyGoalGlasses = (it.water.dailyGoalGlasses - 1).coerceAtLeast(4))) } }
                                    Text("${settings.water.dailyGoalGlasses} glasses", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = pal.sky)
                                    BloopPillChip("+", false) { hub.repository.store.update { it.copy(water = it.water.copy(dailyGoalGlasses = (it.water.dailyGoalGlasses + 1).coerceAtMost(16))) } }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            val wsH = settings.water.startMinutesOfDay / 60
                            val weH = settings.water.endMinutesOfDay / 60
                            Text("Active window: %02d:00 – %02d:00".format(wsH, weH), fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted)
                            Slider(value = wsH.toFloat(), onValueChange = { h -> hub.repository.store.update { it.copy(water = it.water.copy(startMinutesOfDay = h.toInt() * 60)) } }, valueRange = 5f..12f)
                            Slider(value = weH.toFloat(), onValueChange = { h -> hub.repository.store.update { it.copy(water = it.water.copy(endMinutesOfDay = h.toInt() * 60)) } }, valueRange = 17f..23f)
                        }
                    }

                    else -> {
                        CozyCard(Modifier.staggeredReveal(0, cat)) {
                            Text("Sleep Timer (Music & Sounds)", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = pal.inkPrimary)
                            Text("Auto-pauses Spotify/YT Music and fades out ambient loops when time runs out.", fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted)
                            Spacer(Modifier.height(10.dp))
                            if (state.sleepTimer.isRunning) {
                                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    RollingMetricText(state.sleepTimer.compactFormatted(), pal.accentViolet, fontSizeSp = 38)
                                }
                                Spacer(Modifier.height(8.dp))
                                BloopPillChip("Cancel Sleep Timer", false, Modifier.fillMaxWidth(), accentColor = pal.coral) {
                                    hub.timerEngine.cancelSleepTimer()
                                }
                            } else {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(15, 30, 45, 60).forEach { min ->
                                        BloopPillChip("${min}m", false, Modifier.weight(1f)) { hub.timerEngine.startSleepTimer(min) }
                                    }
                                }
                            }
                        }
                        CozyCard(Modifier.staggeredReveal(1, cat)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("Bloop Sleep Schedule", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = pal.inkPrimary)
                                    val bed = "%02d:%02d".format(settings.sleep.bedtimeMinutes / 60, settings.sleep.bedtimeMinutes % 60)
                                    val wake = "%02d:%02d".format(settings.sleep.wakeMinutes / 60, settings.sleep.wakeMinutes % 60)
                                    Text("Naps with drifting bubble from $bed to $wake.", fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkMuted)
                                }
                                Switch(
                                    checked = settings.sleep.enabled,
                                    onCheckedChange = { v -> hub.repository.store.update { it.copy(sleep = it.sleep.copy(enabled = v)) } }
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Text("Bedtime hour: ${settings.sleep.bedtimeMinutes / 60}:00", fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkPrimary)
                            Slider(value = (settings.sleep.bedtimeMinutes / 60).toFloat(), onValueChange = { h -> hub.repository.store.update { it.copy(sleep = it.sleep.copy(bedtimeMinutes = h.toInt() * 60)) } }, valueRange = 19f..23f)
                            Text("Wake hour: ${settings.sleep.wakeMinutes / 60}:00", fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkPrimary)
                            Slider(value = (settings.sleep.wakeMinutes / 60).toFloat(), onValueChange = { h -> hub.repository.store.update { it.copy(sleep = it.sleep.copy(wakeMinutes = h.toInt() * 60)) } }, valueRange = 5f..11f)
                        }
                    }
                }
            }
        }
    }
}
