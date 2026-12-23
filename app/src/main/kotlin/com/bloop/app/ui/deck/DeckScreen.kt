package com.bloop.app.ui.deck

import android.content.Intent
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bloop.app.ui.components.BloopCategoryBar
import com.bloop.app.ui.components.BloopPillChip
import com.bloop.app.ui.components.CozyCard
import com.bloop.app.ui.components.CutoutPreviewStrip
import com.bloop.app.ui.components.bounceClick
import com.bloop.app.ui.components.staggeredReveal
import com.bloop.app.ui.theme.BloopTheme
import com.bloop.app.ui.theme.FredokaFontFamily
import com.bloop.app.ui.theme.MontserratFontFamily
import com.bloop.core.data.BloopSettings
import com.bloop.core.data.DeckPage
import com.bloop.core.data.IslandPlacementMode
import com.bloop.core.data.TapGestureAction
import com.bloop.core.data.WaterPalette
import com.bloop.core.system.BloopSystemHub
import com.bloop.core.system.FocusTimerSnapshot
import com.bloop.overlay.LiquidPillRenderer
import com.bloop.sprites.CoatPalette
import com.bloop.sprites.HatAccessory
import kotlinx.coroutines.delay

/**
 * Island Customization Hub (replaces the old notification-heavy Deck screen):
 *  - Layout: deck pages, tap gestures, visibility rules
 *  - Camera: Auto Detect, presets, live alignment guide, 1dp precision steppers
 *  - Liquid: AGSL water surface preview, 6 palettes, fill level, reactive mode
 *  - Apps: Pinned Quick Launch shelf (up to 6) + Auto-Hide sensitive apps
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeckScreen(
    hub: BloopSystemHub,
    settings: BloopSettings,
    focusTimer: FocusTimerSnapshot? = null,
    onAutoDetectCutout: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val ctx = LocalContext.current
    val pal = BloopTheme.palette
    var category by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    var appQuery by remember { mutableStateOf("") }
    val guideOn by hub.calibrationGuide.collectAsState()
    val coat = remember(settings.coatId) { CoatPalette.byId(settings.coatId) }
    val hat = remember(settings.hatId) { HatAccessory.byId(settings.hatId) }

    LaunchedEffect(category) {
        if (category != 1 && guideOn) hub.setCalibrationGuide(false)
    }
    DisposableEffect(Unit) {
        onDispose { hub.setCalibrationGuide(false) }
    }

    val installedApps = remember(category) {
        if (category != 3) emptyList()
        else runCatching {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            ctx.packageManager.queryIntentActivities(intent, 0)
                .map { it.activityInfo.packageName to it.loadLabel(ctx.packageManager).toString() }
                .distinctBy { it.first }
                .sortedBy { it.second.lowercase() }
        }.getOrDefault(emptyList())
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp)
            .padding(top = 12.dp)
    ) {
        Text("Island", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 28.sp, color = pal.inkPrimary)
        Text(
            listOf(
                "Super-Deck pages, gestures and visibility",
                "Fit Bloop seamlessly around your camera hole",
                "AGSL liquid surface, palettes and music reactivity",
                "Pinned launcher shelf and auto-hide privacy apps"
            )[category],
            fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkMuted
        )
        Spacer(Modifier.height(14.dp))

        BloopCategoryBar(
            labels = listOf("Layout", "Camera", "Liquid", "Apps"),
            selectedIndex = category,
            onSelect = { category = it }
        )
        Spacer(Modifier.height(14.dp))

        AnimatedContent(
            modifier = Modifier.weight(1f),
            targetState = category,
            transitionSpec = {
                val dir = if (targetState >= initialState) 1 else -1
                (fadeIn() + slideInHorizontally(spring(dampingRatio = 0.72f, stiffness = 340f)) { it / 12 * dir }) togetherWith
                    (fadeOut() + slideOutHorizontally { -it / 14 * dir })
            },
            label = "islandCategory"
        ) { cat ->
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 116.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (cat) {
                    0 -> {
                        CozyCard(Modifier.staggeredReveal(0, cat)) {
                            Text("Super-Deck Pages", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
                            Text("Tapping the island smart-opens Day for focus/breathing, Media for music, or Pulse when calm.", fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted)
                            Spacer(Modifier.height(10.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                DeckPage.entries.forEach { page ->
                                    val enabled = page in settings.enabledPages
                                    BloopPillChip(
                                        label = page.label,
                                        selected = enabled,
                                        onClick = {
                                            hub.repository.store.update { s ->
                                                val next = if (enabled && page != DeckPage.PULSE) s.enabledPages - page else s.enabledPages + page
                                                s.copy(enabledPages = next.ifEmpty { listOf(DeckPage.PULSE) }.sortedBy { it.ordinal })
                                            }
                                        }
                                    )
                                }
                            }
                        }
                        CozyCard(Modifier.staggeredReveal(1, cat)) {
                            Text("Single Tap", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
                            Spacer(Modifier.height(8.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                TapGestureAction.entries.forEach { act ->
                                    BloopPillChip(act.label, settings.singleTapAction == act) {
                                        hub.repository.store.update { it.copy(singleTapAction = act) }
                                    }
                                }
                            }
                            Spacer(Modifier.height(14.dp))
                            Text("Double Tap", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
                            Spacer(Modifier.height(8.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                TapGestureAction.entries.forEach { act ->
                                    BloopPillChip(act.label, settings.doubleTapAction == act) {
                                        hub.repository.store.update { it.copy(doubleTapAction = act) }
                                    }
                                }
                            }
                        }
                        CozyCard(Modifier.staggeredReveal(2, cat)) {
                            Text("Visibility", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
                            IslandToggleRow("Show island overlay", settings.islandEnabled) { v ->
                                hub.repository.store.update { it.copy(islandEnabled = v) }
                            }
                            IslandToggleRow("Auto-hide in landscape fullscreen", settings.autoHideInFullscreen) { v ->
                                hub.repository.store.update { it.copy(autoHideInFullscreen = v) }
                            }
                            IslandToggleRow("Hide on lock screen", settings.hideOnLockScreen) { v ->
                                hub.repository.store.update { it.copy(hideOnLockScreen = v) }
                            }
                            IslandToggleRow("Show Bloop peeking when idle", settings.cutout.alwaysShowEyesWhenIdle) { v ->
                                hub.repository.store.update { it.copy(cutout = it.cutout.copy(alwaysShowEyesWhenIdle = v)) }
                            }
                        }
                    }

                    1 -> {
                        CozyCard(Modifier.staggeredReveal(0, cat)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Camera Fit Studio", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = pal.inkPrimary)
                                BloopPillChip("Auto Detect", true, accentColor = pal.mint) { onAutoDetectCutout() }
                            }
                            Text("Match any punch-hole, dual-pill, left corner, or teardrop camera.", fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted)
                            Spacer(Modifier.height(10.dp))
                            CutoutPreviewStrip(cache = hub.spriteCache, cutout = settings.cutout, coat = coat, hat = hat, focusTimer = focusTimer)
                            Spacer(Modifier.height(10.dp))

                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                BloopPillChip("Center Hole", settings.cutout.placementMode == IslandPlacementMode.WRAP_CUTOUT && settings.cutout.cameraGapDp in 30f..48f && settings.cutout.offsetXdp == 0f) {
                                    hub.repository.store.update { s ->
                                        s.copy(cutout = s.cutout.copy(placementMode = IslandPlacementMode.WRAP_CUTOUT, offsetXdp = 0f, offsetYdp = 5f, collapsedWidthDp = 152f, collapsedHeightDp = 32f, cameraGapDp = 38f, cornerRadiusDp = 18f))
                                    }
                                    hub.onOverlayRefreshRequested?.invoke()
                                }
                                BloopPillChip("Wide Pill", settings.cutout.placementMode == IslandPlacementMode.WRAP_CUTOUT && settings.cutout.cameraGapDp >= 56f) {
                                    hub.repository.store.update { s ->
                                        s.copy(cutout = s.cutout.copy(placementMode = IslandPlacementMode.WRAP_CUTOUT, offsetXdp = 0f, offsetYdp = 5f, collapsedWidthDp = 192f, collapsedHeightDp = 34f, cameraGapDp = 66f, cornerRadiusDp = 19f))
                                    }
                                    hub.onOverlayRefreshRequested?.invoke()
                                }
                                BloopPillChip("Left Corner", settings.cutout.offsetXdp < -40f) {
                                    hub.repository.store.update { s ->
                                        s.copy(cutout = s.cutout.copy(placementMode = IslandPlacementMode.BELOW_CUTOUT, offsetXdp = -84f, offsetYdp = 6f, collapsedWidthDp = 148f, collapsedHeightDp = 32f, cameraGapDp = 0f, cornerRadiusDp = 18f))
                                    }
                                    hub.onOverlayRefreshRequested?.invoke()
                                }
                                BloopPillChip("Below Bar", settings.cutout.placementMode == IslandPlacementMode.BELOW_CUTOUT && settings.cutout.offsetYdp >= 36f) {
                                    hub.repository.store.update { s ->
                                        s.copy(cutout = s.cutout.copy(placementMode = IslandPlacementMode.BELOW_CUTOUT, offsetXdp = 0f, offsetYdp = 44f, collapsedWidthDp = 148f, collapsedHeightDp = 34f, cameraGapDp = 0f, cornerRadiusDp = 19f))
                                    }
                                    hub.onOverlayRefreshRequested?.invoke()
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                IslandPlacementMode.entries.forEach { mode ->
                                    BloopPillChip(mode.label, settings.cutout.placementMode == mode, Modifier.weight(1f)) {
                                        hub.repository.store.update { s -> s.copy(cutout = s.cutout.copy(placementMode = mode)) }
                                        hub.onOverlayRefreshRequested?.invoke()
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            IslandToggleRow("Show live alignment guide on island", guideOn) { v -> hub.setCalibrationGuide(v) }
                            BloopPillChip("Preview Expanded Deck", false, Modifier.fillMaxWidth().padding(top = 6.dp)) {
                                hub.onPreviewExpandRequested?.invoke()
                            }
                        }

                        CozyCard(Modifier.staggeredReveal(1, cat)) {
                            Text("Fine Tune (1 dp steppers)", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
                            IslandSlider("Horizontal X", settings.cutout.offsetXdp, -140f..140f, 1f, "${settings.cutout.offsetXdp.toInt()} dp") { v ->
                                hub.repository.store.update { it.copy(cutout = it.cutout.copy(offsetXdp = v)) }
                                hub.onOverlayRefreshRequested?.invoke()
                            }
                            IslandSlider("Vertical Y", settings.cutout.offsetYdp, 0f..84f, 1f, "${settings.cutout.offsetYdp.toInt()} dp") { v ->
                                hub.repository.store.update { it.copy(cutout = it.cutout.copy(offsetYdp = v)) }
                                hub.onOverlayRefreshRequested?.invoke()
                            }
                            IslandSlider("Pill width", settings.cutout.collapsedWidthDp, 108f..280f, 2f, "${settings.cutout.collapsedWidthDp.toInt()} dp") { v ->
                                hub.repository.store.update { it.copy(cutout = it.cutout.copy(collapsedWidthDp = v)) }
                                hub.onOverlayRefreshRequested?.invoke()
                            }
                            IslandSlider("Pill height", settings.cutout.collapsedHeightDp, 26f..54f, 1f, "${settings.cutout.collapsedHeightDp.toInt()} dp") { v ->
                                hub.repository.store.update { it.copy(cutout = it.cutout.copy(collapsedHeightDp = v)) }
                                hub.onOverlayRefreshRequested?.invoke()
                            }
                            if (settings.cutout.placementMode == IslandPlacementMode.WRAP_CUTOUT) {
                                IslandSlider("Camera lens gap", settings.cutout.cameraGapDp, 20f..100f, 1f, "${settings.cutout.cameraGapDp.toInt()} dp") { v ->
                                    hub.repository.store.update { it.copy(cutout = it.cutout.copy(cameraGapDp = v)) }
                                    hub.onOverlayRefreshRequested?.invoke()
                                }
                            }
                            IslandSlider("Corner roundness", settings.cutout.cornerRadiusDp, 10f..32f, 1f, "${settings.cutout.cornerRadiusDp.toInt()} dp") { v ->
                                hub.repository.store.update { it.copy(cutout = it.cutout.copy(cornerRadiusDp = v)) }
                                hub.onOverlayRefreshRequested?.invoke()
                            }
                        }
                    }

                    2 -> {
                        CozyCard(Modifier.staggeredReveal(0, cat)) {
                            IslandToggleRow("Liquid water surface", settings.liquidFlowEnabled) { v ->
                                hub.repository.store.update { it.copy(liquidFlowEnabled = v) }
                            }
                            if (settings.liquidFlowEnabled) {
                                var musicPreview by remember { mutableStateOf(false) }
                                LiquidIslandPreview(settings, musicPreview)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    WaterPalette.entries.forEach { tone ->
                                        val chosen = settings.waterPalette == tone
                                        Box(
                                            Modifier.size(44.dp)
                                                .semantics { contentDescription = tone.label }
                                                .bounceClick { hub.repository.store.update { it.copy(waterPalette = tone) } }
                                                .border(if (chosen) 2.dp else 0.dp, if (chosen) pal.inkPrimary else Color.Transparent, CircleShape)
                                                .padding(5.dp)
                                                .background(Brush.verticalGradient(listOf(Color(tone.crest), Color(tone.middle), Color(tone.deep))), CircleShape)
                                        )
                                    }
                                }
                                IslandSlider("${settings.waterPalette.label} · Fill", settings.waterLevel.toFloat(), 30f..80f, 5f, "${settings.waterLevel}%") { level ->
                                    hub.repository.store.update { it.copy(waterLevel = level.toInt()) }
                                }
                                IslandToggleRow("Sync speed & tint to music / focus", settings.reactiveWater) { on ->
                                    hub.repository.store.update { it.copy(reactiveWater = on) }
                                    if (!on) musicPreview = false
                                }
                                if (settings.reactiveWater) {
                                    Spacer(Modifier.height(4.dp))
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        BloopPillChip("Resting", !musicPreview, Modifier.weight(1f)) { musicPreview = false }
                                        BloopPillChip("Music wave", musicPreview, Modifier.weight(1f)) { musicPreview = true }
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "Colors shift toward active album art using a lightweight playback pulse (no microphone or audio capture). Focus calms the waves; battery saver pauses them.",
                                    fontFamily = MontserratFontFamily, fontSize = 11.2.sp, color = pal.inkMuted, lineHeight = 15.sp
                                )
                            }
                            IslandToggleRow("Reduced motion", settings.reducedMotion) { v ->
                                hub.repository.store.update { it.copy(reducedMotion = v) }
                            }
                        }
                    }

                    else -> {
                        val connectors = remember { com.bloop.core.system.AppConnections.discoverInstalled(ctx) }
                        val installedConnectors = remember(connectors) { connectors.filter { it.isInstalled } }
                        val snap = hub.repository.snapshot.collectAsState().value
                        val devState = hub.eventBus.state.collectAsState().value.device

                        // Live Connections & System Integrations Hub
                        CozyCard(Modifier.staggeredReveal(0, cat)) {
                            Text("Connected Ecosystem", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = pal.inkPrimary)
                            Text("Zero-hack Android integrations — no notification reading, no cloud accounts needed.", fontFamily = MontserratFontFamily, fontSize = 11.2.sp, color = pal.inkMuted)
                            Spacer(Modifier.height(10.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                BloopPillChip("Share → Notes ✓", true, accentColor = pal.mint) {
                                    com.bloop.core.system.AppConnections.shareDailySummary(ctx, snap)
                                }
                                BloopPillChip("Audio: ${devState.audioOutputLabel}", true, accentColor = pal.accentViolet) {
                                    hub.mediaBridge.openOutputSwitcher()
                                }
                                BloopPillChip("QS Tiles (3) ✓", false) {
                                    android.widget.Toast.makeText(ctx, "Pull down Quick Settings → Edit to add Summon, Focus 25m & Ambient Audio", android.widget.Toast.LENGTH_LONG).show()
                                }
                                BloopPillChip("Pin Home Widget", true, accentColor = pal.sky) {
                                    val mgr = android.appwidget.AppWidgetManager.getInstance(ctx)
                                    val cn = android.content.ComponentName(ctx, com.bloop.app.BloopWidgetProvider::class.java)
                                    if (mgr.isRequestPinAppWidgetSupported) {
                                        mgr.requestPinAppWidget(cn, null, null)
                                    } else {
                                        android.widget.Toast.makeText(ctx, "Long-press home screen → Widgets → Bloop", android.widget.Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            Text("Quick System Actions", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 14.5.sp, color = pal.inkPrimary)
                            Spacer(Modifier.height(6.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                BloopPillChip("Alarms", false) { com.bloop.core.system.AppConnections.openClockAlarms(ctx) }
                                BloopPillChip("Clock 25m", false) { com.bloop.core.system.AppConnections.openClockTimer(ctx, 25) }
                                BloopPillChip("Camera", false) { com.bloop.core.system.AppConnections.openCamera(ctx) }
                                BloopPillChip("Maps", false) { com.bloop.core.system.AppConnections.openMapsSearch(ctx, "cafe") }
                                BloopPillChip("Share Summary", false) { com.bloop.core.system.AppConnections.shareDailySummary(ctx, snap) }
                            }
                        }

                        if (installedConnectors.isNotEmpty()) {
                            CozyCard(Modifier.staggeredReveal(1, cat)) {
                                Text("Detected Apps (${installedConnectors.size})", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
                                Text("Tap to launch · Music apps auto-connect via MediaSession.", fontFamily = MontserratFontFamily, fontSize = 11.2.sp, color = pal.inkMuted)
                                Spacer(Modifier.height(8.dp))
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    installedConnectors.forEach { app ->
                                        BloopPillChip(app.label, false) {
                                            app.installedPackage?.let { com.bloop.core.system.AppConnections.launch(ctx, it) }
                                        }
                                    }
                                }
                            }
                        }

                        CozyCard(Modifier.staggeredReveal(2, cat)) {
                            Text("Automations (Tasker / MacroDroid / NFC)", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
                            Text("Tap any link to copy a bloop:// trigger for Routines, Shortcuts, or NFC desk tags.", fontFamily = MontserratFontFamily, fontSize = 11.2.sp, color = pal.inkMuted)
                            Spacer(Modifier.height(8.dp))
                            com.bloop.core.system.DeepLinkRouter.sampleAutomations.forEach { (title, uri) ->
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 3.dp)
                                        .clip(RoundedCornerShape(14.dp)).background(pal.elevated)
                                        .bounceClick(0.96f) {
                                            val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                            cm.setPrimaryClip(android.content.ClipData.newPlainText(title, uri))
                                            android.widget.Toast.makeText(ctx, "Copied $uri", android.widget.Toast.LENGTH_SHORT).show()
                                        }
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(title, fontFamily = MontserratFontFamily, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = pal.inkPrimary)
                                        Text(uri, fontFamily = MontserratFontFamily, fontSize = 10.sp, color = pal.accentViolet, maxLines = 1)
                                    }
                                    Text("Copy", fontFamily = MontserratFontFamily, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = pal.mint)
                                }
                            }
                        }

                        CozyCard(Modifier.staggeredReveal(3, cat)) {
                            Text("Pinned Apps (${settings.pinnedAppPackages.size}/6)", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
                            Text("Pin apps to launch from Island → Tools. Mark banking or password apps Hide to auto-hide the island inside them.", fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted, lineHeight = 15.sp)
                            Spacer(Modifier.height(10.dp))
                            OutlinedTextField(
                                value = appQuery,
                                onValueChange = { appQuery = it },
                                placeholder = { Text("Search apps...", fontSize = 12.sp) },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                trailingIcon = if (appQuery.isNotEmpty()) {
                                    {
                                        Text(
                                            "×", color = pal.inkMuted, fontSize = 18.sp,
                                            modifier = Modifier.bounceClick(0.85f) { appQuery = "" }.padding(horizontal = 8.dp)
                                        )
                                    }
                                } else null,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            val q = appQuery.trim().lowercase()
                            val filteredApps = remember(installedApps, q, settings.pinnedAppPackages, settings.privacyBlocklistPackages) {
                                val base = if (q.isEmpty()) installedApps else installedApps.filter { (pkg, lbl) ->
                                    lbl.lowercase().contains(q) || pkg.lowercase().contains(q)
                                }
                                if (q.isEmpty()) {
                                    base.sortedByDescending { (pkg, _) ->
                                        when {
                                            pkg in settings.pinnedAppPackages -> 2
                                            pkg in settings.privacyBlocklistPackages -> 1
                                            else -> 0
                                        }
                                    }
                                } else base
                            }
                            if (filteredApps.isEmpty()) {
                                Text("No matching apps found.", fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted, modifier = Modifier.padding(vertical = 8.dp))
                            }
                            filteredApps.take(50).forEach { (pkg, label) ->
                                val pinned = pkg in settings.pinnedAppPackages
                                val hidden = pkg in settings.privacyBlocklistPackages
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(label, modifier = Modifier.weight(1f), fontFamily = MontserratFontFamily, fontSize = 12.5.sp, color = pal.inkPrimary, maxLines = 1)
                                    BloopPillChip("Pin", pinned, accentColor = pal.mint) {
                                        hub.repository.store.update { s ->
                                            s.copy(pinnedAppPackages = if (pinned) s.pinnedAppPackages - pkg else (s.pinnedAppPackages + pkg).take(6))
                                        }
                                    }
                                    BloopPillChip("Hide", hidden, accentColor = pal.coral) {
                                        hub.repository.store.update { s ->
                                            s.copy(privacyBlocklistPackages = if (hidden) s.privacyBlocklistPackages - pkg else s.privacyBlocklistPackages + pkg)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IslandSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    display: String,
    onChange: (Float) -> Unit
) {
    val pal = BloopTheme.palette
    Spacer(Modifier.height(6.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkPrimary, fontWeight = FontWeight.Medium)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.size(28.dp).bounceClick(0.86f) { onChange((value - step).coerceIn(range.start, range.endInclusive)) }
                    .clip(CircleShape).background(pal.elevated).border(1.dp, pal.border, CircleShape),
                contentAlignment = Alignment.Center
            ) { Text("−", color = pal.inkPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
            Text(display, fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.accentViolet, fontWeight = FontWeight.Bold, modifier = Modifier.widthIn(min = 44.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Box(
                Modifier.size(28.dp).bounceClick(0.86f) { onChange((value + step).coerceIn(range.start, range.endInclusive)) }
                    .clip(CircleShape).background(pal.elevated).border(1.dp, pal.border, CircleShape),
                contentAlignment = Alignment.Center
            ) { Text("+", color = pal.inkPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
        }
    }
    Slider(value = value, onValueChange = onChange, valueRange = range)
}

@Composable
private fun IslandToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val pal = BloopTheme.palette
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkPrimary)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun LiquidIslandPreview(settings: BloopSettings, music: Boolean) {
    val renderer = remember { LiquidPillRenderer() }
    val bounds = remember { android.graphics.RectF() }
    val ctx = LocalContext.current
    val power = remember(ctx) { ctx.getSystemService(android.os.PowerManager::class.java) }
    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(settings.reducedMotion) {
        if (!settings.reducedMotion) while (true) {
            withFrameNanos { frame = it }
            delay(if (power?.isPowerSaveMode == true) 1000L else 18L)
        }
    }
    Box(Modifier.fillMaxWidth().height(74.dp), contentAlignment = Alignment.Center) {
        androidx.compose.foundation.Canvas(Modifier.width(204.dp).height(46.dp)) {
            bounds.set(0f, 0f, size.width, size.height)
            renderer.drawPill(
                drawContext.canvas.nativeCanvas, bounds, size.height / 2f, 0f, density,
                settings, powerSave = power?.isPowerSaveMode == true, previewMusic = music,
                now = if (frame == 0L) android.os.SystemClock.uptimeMillis() else frame / 1_000_000L
            )
            drawCircle(Color.Black, 8.dp.toPx())
        }
    }
}
