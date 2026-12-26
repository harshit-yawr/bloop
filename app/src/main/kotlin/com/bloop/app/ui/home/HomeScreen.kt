package com.bloop.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bloop.app.ui.components.BloopHeroButton
import com.bloop.app.ui.components.BloopPillChip
import com.bloop.app.ui.components.CozyCard
import com.bloop.app.ui.components.CutoutPreviewStrip
import com.bloop.app.ui.components.PixelIconCompose
import com.bloop.app.ui.components.RollingMetricText
import com.bloop.app.ui.components.SanctuaryRoomPreview
import com.bloop.app.ui.components.StatusDotPill
import com.bloop.app.ui.components.bounceClick
import com.bloop.app.ui.components.staggeredReveal
import com.bloop.app.ui.theme.BloopTheme
import com.bloop.app.ui.theme.FredokaFontFamily
import com.bloop.app.ui.theme.MontserratFontFamily
import com.bloop.core.data.AmbientSoundMode
import com.bloop.core.data.BloopDashboardSnapshot
import com.bloop.core.data.BloopSettings
import com.bloop.core.data.DeckPage
import com.bloop.core.data.IslandPlacementMode
import com.bloop.core.data.ThemeMode
import com.bloop.core.system.BloopSystemHub
import com.bloop.core.system.CompanionBrain
import com.bloop.core.system.IslandHeadline
import com.bloop.core.system.IslandState
import com.bloop.core.system.PermissionHelper
import com.bloop.core.system.PermissionSnapshot
import com.bloop.overlay.BloopAccessibilityService
import com.bloop.sprites.BloopPixelIcon
import com.bloop.sprites.CoatPalette
import com.bloop.sprites.HatAccessory
import com.bloop.sprites.MascotState
import com.bloop.sprites.SpriteAtlasCache

@Composable
fun HomeScreen(
    hub: BloopSystemHub,
    settings: BloopSettings,
    state: IslandState,
    snapshot: BloopDashboardSnapshot,
    permissions: PermissionSnapshot,
    onOpenPermissions: () -> Unit,
    onNavigateToDay: () -> Unit = {},
    onNavigateToAnalytics: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val ctx = LocalContext.current
    val pal = BloopTheme.palette
    val coat = remember(settings.coatId) { CoatPalette.byId(settings.coatId) }
    val hat = remember(settings.hatId) { HatAccessory.byId(settings.hatId) }
    val isSummoned by hub.isBloopSummoned.collectAsStateWithLifecycle()
    val a11yFallback = BloopAccessibilityService.instance == null && permissions.drawOverApps
    var forcedNap by remember { mutableStateOf(false) }

    var patCount by remember { mutableIntStateOf(0) }
    val pat: () -> Unit = {
        forcedNap = false
        patCount++
        hub.eventBus.triggerCelebration(1200L)
        hub.soundAndHaptics.playBloop()
    }
    val mascotState = CompanionBrain.resolveMascotState(state, settings, forcedNap = forcedNap)
    val speech = when {
        state.breathing.active -> "${state.breathing.phase.label}..."
        mascotState == MascotState.HAPPY_JUMP -> "♡"
        mascotState == MascotState.DRINK_WATER -> "Sip logged!"
        forcedNap && mascotState == MascotState.SLEEP_BUBBLE -> "Zzz… tap to wake"
        forcedNap -> null
        state.timer.isRunning -> when {
            state.timer.isBreak -> "Stretch & sip"
            state.timer.isPaused -> "On a break"
            else -> "Focusing with you"
        }
        state.media?.isPlaying == true -> state.media?.title?.takeIf { it.isNotBlank() }?.let { "♪ $it" } ?: "♪ Music"
        state.ambientSound != AmbientSoundMode.OFF -> "${state.ambientSound.label} playing"
        state.sleepTimer.isRunning -> "Sleep in ${state.sleepTimer.compactFormatted()}"
        state.waterDue -> "Did you drink water?"
        state.upcomingBlock != null -> "${state.upcomingBlock!!.first.title} in ${state.upcomingBlock!!.second}m"
        else -> null
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp)
            .padding(top = 12.dp, bottom = 108.dp)
    ) {
        // Header
        Row(
            Modifier.fillMaxWidth().staggeredReveal(0),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("Bloop", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 30.sp, color = pal.inkPrimary)
                Text(
                    "${settings.personality.label}  ·  ${snapshot.focusStreakDays}d streak",
                    fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkMuted, fontWeight = FontWeight.Medium
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                BloopPillChip(
                    label = if (pal.isDark) "Dark" else "Day",
                    selected = pal.isDark,
                    accentColor = pal.accentViolet,
                    onClick = {
                        val next = if (pal.isDark) ThemeMode.DAY else ThemeMode.NIGHT
                        hub.repository.store.update { it.copy(themeMode = next) }
                    }
                )
                StatusDotPill(
                    text = when {
                        !permissions.canShowIsland -> "Setup"
                        !settings.islandEnabled -> "Off"
                        a11yFallback -> "Overlay"
                        else -> "Live"
                    },
                    dotColor = if (permissions.canShowIsland && settings.islandEnabled) pal.mint else pal.amber,
                    modifier = Modifier.bounceClick(0.92f) { onOpenPermissions() }
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        // Prominent Master Bloop ON / OFF Power Bar
        val powerOn = settings.islandEnabled
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .staggeredReveal(0)
                .clip(RoundedCornerShape(20.dp))
                .background(if (powerOn) pal.mint.copy(alpha = if (pal.isDark) 0.14f else 0.12f) else pal.surface)
                .border(
                    1.dp,
                    if (powerOn) pal.mint.copy(alpha = 0.42f) else pal.border,
                    RoundedCornerShape(20.dp)
                )
                .bounceClick(0.97f) {
                    val next = !powerOn
                    hub.repository.store.update { it.copy(islandEnabled = next) }
                    if (next) {
                        if (BloopAccessibilityService.instance == null && permissions.drawOverApps && !permissions.accessibilityOverlay) {
                            com.bloop.overlay.OverlayForegroundService.start(ctx)
                        }
                    } else if (BloopAccessibilityService.instance == null) {
                        com.bloop.overlay.OverlayForegroundService.stop(ctx)
                    }
                    com.bloop.app.BloopWidgetProvider.refreshAll(ctx)
                }
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                Box(
                    Modifier
                        .size(10.dp)
                        .clip(androidx.compose.foundation.shape.CircleShape)
                        .background(if (powerOn) pal.mint else pal.inkMuted.copy(alpha = 0.5f))
                )
                Column {
                    Text(
                        if (powerOn) "Bloop is ON" else "Bloop is OFF",
                        fontFamily = FredokaFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = if (powerOn) pal.inkPrimary else pal.inkMuted
                    )
                    Text(
                        if (powerOn) "Tap switch to pause island & pet" else "Island & floating pet paused",
                        fontFamily = MontserratFontFamily,
                        fontSize = 10.5.sp,
                        color = pal.inkMuted
                    )
                }
            }
            Switch(
                checked = powerOn,
                onCheckedChange = { enabled ->
                    hub.repository.store.update { it.copy(islandEnabled = enabled) }
                    if (enabled) {
                        if (BloopAccessibilityService.instance == null && permissions.drawOverApps && !permissions.accessibilityOverlay) {
                            com.bloop.overlay.OverlayForegroundService.start(ctx)
                        }
                    } else if (BloopAccessibilityService.instance == null) {
                        com.bloop.overlay.OverlayForegroundService.stop(ctx)
                    }
                    com.bloop.app.BloopWidgetProvider.refreshAll(ctx)
                }
            )
        }

        Spacer(Modifier.height(12.dp))

        if (a11yFallback && settings.islandEnabled) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .staggeredReveal(1)
                    .bounceClick(0.96f) { PermissionHelper.openAccessibilitySettings(ctx) }
                    .clip(RoundedCornerShape(18.dp))
                    .background(pal.amber.copy(alpha = 0.15f))
                    .border(1.dp, pal.amber.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PixelIconCompose(hub.spriteCache, BloopPixelIcon.SHIELD, size = 20.dp)
                Text(
                    "Enable Accessibility overlay so Bloop hugs your camera cleanly.",
                    fontFamily = MontserratFontFamily, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = pal.amber,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(12.dp))
        }

        SanctuaryRoomPreview(
            cache = hub.spriteCache,
            sky = state.sky,
            mascotState = mascotState,
            coat = coat,
            hat = hat,
            speechText = speech,
            reducedMotion = settings.reducedMotion,
            unreadMailCount = 0,
            onTapMascot = pat,
            patCount = patCount,
            modifier = Modifier.staggeredReveal(1)
        )

        Spacer(Modifier.height(14.dp))

        BloopHeroButton(
            text = when {
                !permissions.canShowIsland -> "Enable Overlay to Summon ›"
                !settings.islandEnabled -> "Turn Bloop ON & Summon ›"
                isSummoned -> "Send Bloop Back to Island"
                else -> "Summon Bloop on Screen ›"
            },
            startColor = when {
                !settings.islandEnabled -> pal.elevated
                isSummoned -> Color(0xFF28B885)
                else -> pal.accentViolet
            },
            endColor = when {
                !settings.islandEnabled -> pal.surface
                isSummoned -> Color(0xFF4CD6A5)
                else -> Color(0xFF8C63FF)
            },
            textColor = if (!settings.islandEnabled) pal.inkPrimary else Color.White,
            modifier = Modifier.staggeredReveal(2),
            onClick = {
                if (!permissions.canShowIsland) {
                    onOpenPermissions()
                    return@BloopHeroButton
                }
                if (!settings.islandEnabled) {
                    hub.repository.store.update { it.copy(islandEnabled = true) }
                    if (BloopAccessibilityService.instance == null && permissions.drawOverApps && !permissions.accessibilityOverlay) {
                        com.bloop.overlay.OverlayForegroundService.start(ctx)
                    }
                    com.bloop.app.BloopWidgetProvider.refreshAll(ctx)
                }
                hub.onSummonToggleRequested?.invoke()
            }
        )

        Spacer(Modifier.height(14.dp))

        // 4 bouncy pixel care tiles
        Row(Modifier.fillMaxWidth().staggeredReveal(3), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PixelActionTile(hub.spriteCache, "Pat", BloopPixelIcon.SUMMON, Color(0xFFFF6B8A), Modifier.weight(1f), pat)
            PixelActionTile(hub.spriteCache, "Water", BloopPixelIcon.WATER, pal.sky, Modifier.weight(1f)) {
                hub.timerEngine.confirmWater()
            }
            PixelActionTile(hub.spriteCache, if (state.breathing.active) "Stop" else "Breathe", BloopPixelIcon.FOCUS, pal.accentViolet, Modifier.weight(1f)) {
                if (state.breathing.active) hub.timerEngine.stopBreathing() else hub.timerEngine.startBreathing()
            }
            PixelActionTile(hub.spriteCache, if (forcedNap) "Wake" else "Nap", BloopPixelIcon.CLOCK, pal.amber, Modifier.weight(1f)) {
                forcedNap = !forcedNap
            }
        }

        Spacer(Modifier.height(14.dp))

        // Live Focus / Quick Start Card
        val timer = state.timer
        Row(Modifier.fillMaxWidth().staggeredReveal(4), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (timer.isRunning) {
                BloopPillChip(
                    (if (timer.isStopwatch) "↑ " else "") + timer.formatted() + " ›",
                    false, Modifier.weight(1f), onClick = onNavigateToDay
                )
                BloopPillChip(if (timer.isPaused) "Resume" else "Pause", true, Modifier.weight(1f)) {
                    hub.timerEngine.pauseOrResume()
                }
            } else {
                val minutes = settings.focus.defaultMinutes.coerceIn(1, 240)
                BloopPillChip("Focus · ${minutes}m", true, Modifier.weight(1f), accentColor = pal.mint) {
                    forcedNap = false
                    hub.timerEngine.start(minutes)
                }
                BloopPillChip("Stopwatch", false, Modifier.weight(1f)) {
                    forcedNap = false
                    hub.timerEngine.startStopwatch()
                }
                BloopPillChip("Pomodoro", false, Modifier.weight(1f)) {
                    forcedNap = false
                    hub.timerEngine.startPomodoro()
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // Live Media Mini Card when audio is active
        state.media?.let { m ->
            CozyCard(Modifier.staggeredReveal(4)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text(if (m.isPlaying) "NOW PLAYING" else "PAUSED", fontFamily = MontserratFontFamily, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = Color(m.accentColor))
                        Text(m.title, fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 15.5.sp, color = pal.inkPrimary, maxLines = 1)
                        Text(m.artist, fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted, maxLines = 1)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        BloopPillChip(if (m.isPlaying) "Pause" else "Play", true, accentColor = Color(m.accentColor)) {
                            hub.mediaBridge.togglePlayPause()
                        }
                        BloopPillChip("Next", false) { hub.mediaBridge.next() }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        // Cozy Ambient Soundscape Quick Strip
        CozyCard(Modifier.staggeredReveal(4)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Ambient Soundscape", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 15.5.sp, color = pal.inkPrimary)
                if (state.sleepTimer.isRunning) {
                    Text("Sleep ${state.sleepTimer.compactFormatted()}", fontFamily = MontserratFontFamily, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = pal.accentViolet)
                } else {
                    Text(if (state.ambientSound == AmbientSoundMode.OFF) "Tap to play" else state.ambientSound.tagline, fontFamily = MontserratFontFamily, fontSize = 10.5.sp, color = pal.inkMuted)
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(AmbientSoundMode.RAIN, AmbientSoundMode.BROWN_NOISE, AmbientSoundMode.CAMPFIRE, AmbientSoundMode.WIND).forEach { mode ->
                    BloopPillChip(
                        label = mode.label,
                        selected = state.ambientSound == mode,
                        accentColor = pal.mint,
                        modifier = Modifier.weight(1f),
                        onClick = { hub.ambientEngine.toggle(mode) }
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // Camera Cutout Quick Card
        CozyCard(Modifier.staggeredReveal(5)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Island Camera Fit", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
                Switch(
                    checked = settings.islandEnabled,
                    onCheckedChange = { enabled -> hub.repository.store.update { it.copy(islandEnabled = enabled) } }
                )
            }
            Spacer(Modifier.height(8.dp))
            CutoutPreviewStrip(cache = hub.spriteCache, cutout = settings.cutout, coat = coat, hat = hat, focusTimer = state.timer)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IslandPlacementMode.entries.forEach { mode ->
                    BloopPillChip(
                        label = mode.label,
                        selected = settings.cutout.placementMode == mode,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            hub.repository.store.update { s ->
                                val nextY = if (mode == IslandPlacementMode.BELOW_CUTOUT) 42f else 5f
                                val nextW = if (mode == IslandPlacementMode.BELOW_CUTOUT) 144f else 196f
                                s.copy(cutout = s.cutout.copy(placementMode = mode, offsetYdp = nextY, collapsedWidthDp = nextW))
                            }
                            hub.onOverlayRefreshRequested?.invoke()
                        }
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // 2x2 Rolling Bento Metrics (zero notifications!)
        Row(Modifier.fillMaxWidth().staggeredReveal(5), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BentoMetricCard(
                hub.spriteCache, "Water Today",
                "${snapshot.todayWaterGlasses}/${settings.water.dailyGoalGlasses}", "+1 tap",
                pal.sky, BloopPixelIcon.WATER, Modifier.weight(1f)
            ) { hub.timerEngine.confirmWater() }
            BentoMetricCard(
                hub.spriteCache, "Focus Time",
                "${snapshot.todayFocusMinutes}m", "open Day",
                pal.mint, BloopPixelIcon.FOCUS, Modifier.weight(1f)
            ) { onNavigateToDay() }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().staggeredReveal(6), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BentoMetricCard(
                hub.spriteCache, "Daily Habits",
                "${snapshot.todayHabitsDone}/${snapshot.habits.size}", "check off",
                pal.accentViolet, BloopPixelIcon.CLOCK, Modifier.weight(1f)
            ) { onNavigateToDay() }
            BentoMetricCard(
                hub.spriteCache, "Blooms",
                "${snapshot.flowers.size}", "${snapshot.focusStreakDays}d streak",
                pal.amber, BloopPixelIcon.GARDEN, Modifier.weight(1f)
            ) { onNavigateToAnalytics() }
        }

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .staggeredReveal(7)
                .bounceClick(0.96f) { onNavigateToAnalytics() }
                .clip(RoundedCornerShape(20.dp))
                .background(pal.surface)
                .border(1.dp, pal.border, RoundedCornerShape(20.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(Modifier.weight(1f)) {
                Text("Progress & Analytics", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = pal.inkPrimary)
                Text(
                    "${snapshot.todayFocusMinutes}m focus · ${snapshot.todayWaterGlasses} water · ${snapshot.todayHabitsDone} habits",
                    fontFamily = MontserratFontFamily, fontSize = 11.sp, color = pal.inkMuted
                )
            }
            Text("Graphs ›", fontFamily = MontserratFontFamily, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = pal.accentViolet)
        }

        Spacer(Modifier.height(10.dp))
        val pulseText = when (val h = state.headline) {
            is IslandHeadline.Breathing -> "Guided breathing active · ${h.snapshot.phase.label}"
            is IslandHeadline.Media -> "Playing: ${h.snapshot.title}"
            is IslandHeadline.Focus -> "Timer active: ${h.timer.formatted()}"
            is IslandHeadline.Ambient -> "${h.mode.label} ambient loop playing"
            is IslandHeadline.SleepTimer -> "Sleep timer pauses audio in ${h.snapshot.compactFormatted()}"
            is IslandHeadline.UpcomingEvent -> "Next: ${h.block.title} in ${h.minutesUntil}m"
            else -> "Hold & slide the bottom bar like liquid glass to scrub tabs."
        }
        Text(pulseText, fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted, modifier = Modifier.padding(horizontal = 4.dp))
    }
}

@Composable
private fun PixelActionTile(
    cache: SpriteAtlasCache,
    label: String,
    icon: BloopPixelIcon,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val pal = BloopTheme.palette
    Column(
        modifier = modifier
            .bounceClick(0.88f, onClick)
            .clip(RoundedCornerShape(22.dp))
            .background(tint.copy(alpha = if (pal.isDark) 0.16f else 0.12f))
            .border(1.dp, tint.copy(alpha = 0.28f), RoundedCornerShape(22.dp))
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        PixelIconCompose(cache = cache, icon = icon, size = 28.dp)
        Spacer(Modifier.height(5.dp))
        Text(label, color = pal.inkPrimary, fontFamily = MontserratFontFamily, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun BentoMetricCard(
    cache: SpriteAtlasCache,
    title: String,
    value: String,
    subtitle: String,
    tint: Color,
    icon: BloopPixelIcon,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {}
) {
    val pal = BloopTheme.palette
    Column(
        modifier = modifier
            .bounceClick(0.95f, onClick)
            .clip(RoundedCornerShape(24.dp))
            .background(pal.surface)
            .border(1.dp, pal.border, RoundedCornerShape(24.dp))
            .padding(16.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted, fontWeight = FontWeight.SemiBold)
            PixelIconCompose(cache, icon, size = 20.dp)
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            RollingMetricText(valueText = value, color = tint, fontSizeSp = 24)
            Spacer(Modifier.width(5.dp))
            Text(subtitle, fontFamily = MontserratFontFamily, fontSize = 10.5.sp, color = pal.inkMuted, modifier = Modifier.padding(bottom = 3.dp))
        }
    }
}
