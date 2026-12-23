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
import com.bloop.core.data.BloopDashboardSnapshot
import com.bloop.core.data.BloopSettings
import com.bloop.core.data.IslandPlacementMode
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
import com.bloop.sprites.SpriteAtlasCache
import com.bloop.sprites.MascotState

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
        state.timer.isRunning -> if (state.timer.isPaused) "On a break" else "Focusing with you"
        state.media?.isPlaying == true -> state.media?.title?.takeIf { it.isNotBlank() }?.let { "♪ $it" } ?: "♪ Music"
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
                        val next = if (pal.isDark) com.bloop.core.data.ThemeMode.DAY else com.bloop.core.data.ThemeMode.NIGHT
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

        if (a11yFallback && settings.islandEnabled) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .staggeredReveal(1)
                    .bounceClick(0.96f) { PermissionHelper.openAccessibilitySettings(ctx) }
                    .clip(RoundedCornerShape(18.dp))
                    .background(pal.amber.copy(alpha = if (pal.isDark) 0.16f else 0.14f))
                    .border(1.dp, pal.amber.copy(alpha = 0.48f), RoundedCornerShape(18.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PixelIconCompose(hub.spriteCache, BloopPixelIcon.SHIELD, size = 20.dp)
                Text(
                    "If the status bar blocks taps, tap here to open Accessibility settings.",
                    fontFamily = MontserratFontFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = pal.amber,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(12.dp))
        }

        // Living Sanctuary Diorama Room (with props, lantern glow, mailbox wave, petals/fireflies & heart burst!)
        SanctuaryRoomPreview(
            cache = hub.spriteCache,
            sky = state.sky,
            mascotState = mascotState,
            coat = coat,
            hat = hat,
            speechText = speech,
            reducedMotion = settings.reducedMotion,
            unreadMailCount = state.emails.size,
            onTapMascot = pat,
            patCount = patCount,
            modifier = Modifier.staggeredReveal(1)
        )

        Spacer(Modifier.height(14.dp))

        // Primary Hero Button: Summon / Dock Bloop
        BloopHeroButton(
            text = when {
                !permissions.canShowIsland -> "Enable Overlay to Summon ›"
                isSummoned && !settings.islandEnabled -> "Bring Bloop Home"
                isSummoned -> "Send Bloop Back to Island"
                else -> "Summon Bloop on Screen ›"
            },
            startColor = if (isSummoned) Color(0xFF28B885) else pal.accentViolet,
            endColor = if (isSummoned) Color(0xFF4CD6A5) else Color(0xFF8C63FF),
            modifier = Modifier.staggeredReveal(2),
            onClick = {
                val fn = hub.onSummonToggleRequested
                if (permissions.canShowIsland && fn != null) fn() else onOpenPermissions()
            }
        )

        Spacer(Modifier.height(14.dp))

        // Bouncy 4-tile strip with crisp pixel icons!
        Row(
            Modifier.fillMaxWidth().staggeredReveal(3),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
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

        Spacer(Modifier.height(16.dp))

        val timer = state.timer
        Row(
            Modifier.fillMaxWidth().staggeredReveal(4),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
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
                BloopPillChip("Focus · ${minutes}m", false, Modifier.weight(1f)) {
                    forcedNap = false
                    hub.timerEngine.start(minutes)
                }
                BloopPillChip("Stopwatch", false, Modifier.weight(1f)) {
                    forcedNap = false
                    hub.timerEngine.startStopwatch()
                }
            }
        }
        Spacer(Modifier.height(16.dp))

        // Camera Cutout Safe Preview Card
        CozyCard(Modifier.staggeredReveal(4)) {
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
                                val nextY = if (mode == IslandPlacementMode.BELOW_CUTOUT) 42f else 10f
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

        // Sorted 2x2 Interactive Rolling Bento Metrics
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
                hub.spriteCache, "Unread Chats",
                "${state.chats.size}", "open deck",
                pal.accentViolet, BloopPixelIcon.CHAT, Modifier.weight(1f)
            ) { hub.onExpandToPageRequested?.invoke(com.bloop.core.data.DeckPage.COMMS) }
            BentoMetricCard(
                hub.spriteCache, "Gmail Queue",
                "${state.emails.size}", "open deck",
                pal.amber, BloopPixelIcon.MAIL, Modifier.weight(1f)
            ) { hub.onExpandToPageRequested?.invoke(com.bloop.core.data.DeckPage.COMMS) }
        }

        Spacer(Modifier.height(12.dp))
        // Quick Analytics Pulse Strip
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
                Text("Today's Analytics", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = pal.inkPrimary)
                val ns = snapshot.todayNotifStats
                Text(
                    "${ns.chats} chats · ${ns.emails} mail · ${ns.otps} OTP · ${ns.blocked} blocked",
                    fontFamily = MontserratFontFamily,
                    fontSize = 11.sp,
                    color = pal.inkMuted
                )
            }
            Text("Graphs ›", fontFamily = MontserratFontFamily, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = pal.accentViolet)
        }

        Spacer(Modifier.height(10.dp))
        val pulseText = when (val h = state.headline) {
            is IslandHeadline.Call -> "Active call: ${h.event.caller}"
            is IslandHeadline.Otp -> "OTP ready for 1-tap copy"
            is IslandHeadline.Media -> "Playing: ${h.snapshot.title}"
            is IslandHeadline.Focus -> "Timer active: ${h.timer.formatted()}"
            is IslandHeadline.Chat -> if (h.event.isLockedContent) "New notification · ${h.event.appLabel}" else "New message from ${h.event.title}"
            is IslandHeadline.Email -> if (h.event.isLockedContent) "New notification · Gmail" else "New mail from ${h.event.sender}"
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
