package com.bloop.app.ui.studio

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bloop.app.ui.components.BloopCategoryBar
import com.bloop.app.ui.components.BloopPillChip
import com.bloop.app.ui.components.CozyCard
import com.bloop.app.ui.components.CutoutPreviewStrip
import com.bloop.app.ui.components.PixelMascotCompose
import com.bloop.app.ui.components.bounceClick
import com.bloop.app.ui.components.staggeredReveal
import com.bloop.app.ui.theme.BloopTheme
import com.bloop.app.ui.theme.FredokaFontFamily
import com.bloop.app.ui.theme.MontserratFontFamily
import com.bloop.core.data.BloopSettings
import com.bloop.core.data.IslandPlacementMode
import com.bloop.core.data.PersonalityMode
import com.bloop.core.data.PetViewMode
import com.bloop.core.data.ThemeMode
import com.bloop.core.data.WeatherMode
import com.bloop.core.system.BloopSystemHub
import com.bloop.core.system.FocusTimerSnapshot
import com.bloop.core.system.PermissionHelper
import com.bloop.sprites.CoatPalette
import com.bloop.sprites.HatAccessory
import com.bloop.sprites.MascotState
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioScreen(
    hub: BloopSystemHub,
    settings: BloopSettings,
    focusTimer: FocusTimerSnapshot? = null,
    onAutoDetectCutout: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ctx = LocalContext.current
    val pal = BloopTheme.palette
    var category by remember { mutableIntStateOf(0) } // 0=Look, 1=Mind, 2=Island, 3=Safety
    var previewState by remember { mutableStateOf(MascotState.IDLE_BREATHE) }
    var swapPop by remember { mutableStateOf(false) }
    val popScale by animateFloatAsState(
        targetValue = if (swapPop) 1.16f else 1f,
        animationSpec = spring(dampingRatio = 0.42f, stiffness = 420f),
        label = "wardrobePop"
    )
    LaunchedEffect(swapPop) {
        if (swapPop) {
            delay(150L)
            swapPop = false
        }
    }

    val coat = remember(settings.coatId) { CoatPalette.byId(settings.coatId) }
    val hat = remember(settings.hatId) { HatAccessory.byId(settings.hatId) }
    val (oemTitle, oemBody) = remember { PermissionHelper.oemBrandHint() }
    val guideOn by hub.calibrationGuide.collectAsState()

    // Turn alignment guide off cleanly whenever user leaves the Island tab or closes Studio
    LaunchedEffect(category) {
        if (category != 2 && guideOn) hub.setCalibrationGuide(false)
    }
    DisposableEffect(Unit) {
        onDispose { hub.setCalibrationGuide(false) }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp)
            .padding(top = 12.dp, bottom = 108.dp)
    ) {
        Text("Studio", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 28.sp, color = pal.inkPrimary)
        Text("Wardrobe, all 28 animations, personality, camera fit & safety.", fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkMuted)
        Spacer(Modifier.height(14.dp))

        BloopCategoryBar(
            labels = listOf("Look", "Mind", "Island", "Safety"),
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
            label = "studioCategory"
        ) { cat ->
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (cat) {
                    0 -> {
                        CozyCard(Modifier.staggeredReveal(0, cat)) {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                PixelMascotCompose(
                                    hub.spriteCache, previewState, coat, hat, size = 116.dp,
                                    reducedMotion = settings.reducedMotion,
                                    modifier = Modifier.graphicsLayer { scaleX = popScale; scaleY = popScale }
                                )
                            }
                            Text("Coats (Free)", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = pal.inkPrimary)
                            Spacer(Modifier.height(8.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                CoatPalette.entries.forEach { c ->
                                    val selected = c.id == settings.coatId
                                    Box(
                                        Modifier
                                            .size(36.dp)
                                            .bounceClick(0.84f) {
                                                swapPop = true
                                                hub.repository.store.update { it.copy(coatId = c.id) }
                                            }
                                            .clip(CircleShape)
                                            .background(Color(c.base))
                                            .border(if (selected) 3.dp else 1.dp, if (selected) pal.accentViolet else pal.border, CircleShape)
                                    )
                                }
                            }
                            Spacer(Modifier.height(14.dp))
                            Text("Accessories", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = pal.inkPrimary)
                            Spacer(Modifier.height(8.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                HatAccessory.entries.forEach { h ->
                                    BloopPillChip(h.label, h.id == settings.hatId) {
                                        swapPop = true
                                        hub.repository.store.update { it.copy(hatId = h.id) }
                                    }
                                }
                            }
                        }

                        // Interactive Animation Showcase (preview ALL 28 pixel states!)
                        CozyCard(Modifier.staggeredReveal(1, cat)) {
                            Text("Animation Gallery (28)", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
                            Text("Tap any animation to watch Bloop act it out live above.", fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted)
                            Spacer(Modifier.height(8.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                MascotState.entries.forEach { st ->
                                    val label = st.name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
                                    BloopPillChip(label, previewState == st) {
                                        previewState = st
                                        swapPop = true
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        CozyCard(Modifier.staggeredReveal(0, cat)) {
                            Text("Personality", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = pal.inkPrimary)
                            Text(settings.personality.tagline, fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkMuted)
                            Spacer(Modifier.height(8.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                PersonalityMode.entries.forEach { p ->
                                    BloopPillChip(p.label, p == settings.personality) {
                                        hub.repository.store.update { it.copy(personality = p) }
                                    }
                                }
                            }
                        }
                        CozyCard(Modifier.staggeredReveal(1, cat)) {
                            Text("Theme & Sky", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
                            Spacer(Modifier.height(6.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                ThemeMode.entries.forEach { t ->
                                    BloopPillChip(t.label, settings.themeMode == t) {
                                        hub.repository.store.update { it.copy(themeMode = t) }
                                    }
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Text("Weather", fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted)
                            Spacer(Modifier.height(6.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                WeatherMode.entries.forEach { wm ->
                                    BloopPillChip(wm.label, settings.weather.mode == wm) {
                                        hub.repository.store.update { it.copy(weather = it.weather.copy(mode = wm)) }
                                        hub.refreshContext(forceWeather = true)
                                    }
                                }
                            }
                            if (settings.weather.mode == WeatherMode.MANUAL_CITY) {
                                Spacer(Modifier.height(10.dp))
                                Text("City Preset", fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted)
                                Spacer(Modifier.height(6.dp))
                                val cityPresets = remember {
                                    listOf(
                                        Triple("Delhi", 28.6139, 77.2090),
                                        Triple("Mumbai", 19.0760, 72.8777),
                                        Triple("Bengaluru", 12.9716, 77.5946),
                                        Triple("Kolkata", 22.5726, 88.3639),
                                        Triple("Hyderabad", 17.3850, 78.4867),
                                        Triple("London", 51.5072, -0.1276),
                                        Triple("New York", 40.7128, -74.0060),
                                        Triple("Tokyo", 35.6762, 139.6503)
                                    )
                                }
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    cityPresets.forEach { (city, lat, lon) ->
                                        BloopPillChip(city, settings.weather.cityName.equals(city, ignoreCase = true)) {
                                            hub.repository.store.update {
                                                it.copy(weather = it.weather.copy(cityName = city, latitude = lat, longitude = lon))
                                            }
                                            hub.refreshContext(forceWeather = true)
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Text("Season tree override", fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted)
                            Spacer(Modifier.height(6.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(null to "Auto", "SPRING" to "Spring", "SUMMER" to "Summer", "AUTUMN" to "Autumn", "WINTER" to "Winter").forEach { (id, lbl) ->
                                    BloopPillChip(lbl, settings.weather.seasonOverride == id) {
                                        hub.repository.store.update { it.copy(weather = it.weather.copy(seasonOverride = id)) }
                                        hub.refreshContext()
                                    }
                                }
                            }
                        }
                    }

                    2 -> {
                        CozyCard(Modifier.staggeredReveal(0, cat)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Camera Fit Studio", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = pal.inkPrimary)
                                BloopPillChip("Auto Detect", true, accentColor = pal.mint) {
                                    onAutoDetectCutout()
                                }
                            }
                            Text("Match any punch-hole, dual-pill, left corner, or teardrop camera.", fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted)
                            Spacer(Modifier.height(10.dp))
                            CutoutPreviewStrip(cache = hub.spriteCache, cutout = settings.cutout, coat = coat, hat = hat, focusTimer = focusTimer)
                            Spacer(Modifier.height(10.dp))

                            // Quick Camera Type Presets
                            Text("Quick Camera Presets", fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(6.dp))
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
                                        hub.repository.store.update { s ->
                                            s.copy(cutout = s.cutout.copy(placementMode = mode))
                                        }
                                        hub.onOverlayRefreshRequested?.invoke()
                                    }
                                }
                            }

                            Spacer(Modifier.height(6.dp))
                            ToggleRow("Show live alignment guide on island", guideOn) { v ->
                                hub.setCalibrationGuide(v)
                            }
                            BloopPillChip("Preview Expanded Deck", false, Modifier.fillMaxWidth().padding(top = 6.dp)) {
                                hub.onPreviewExpandRequested?.invoke()
                            }
                        }

                        CozyCard(Modifier.staggeredReveal(1, cat)) {
                            Text("Fine Tune (1 dp steppers)", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
                            PrecisionSlider("Horizontal X", settings.cutout.offsetXdp, -140f..140f, 1f, "${settings.cutout.offsetXdp.toInt()} dp") { v ->
                                hub.repository.store.update { it.copy(cutout = it.cutout.copy(offsetXdp = v)) }
                                hub.onOverlayRefreshRequested?.invoke()
                            }
                            PrecisionSlider("Vertical Y", settings.cutout.offsetYdp, 0f..84f, 1f, "${settings.cutout.offsetYdp.toInt()} dp") { v ->
                                hub.repository.store.update { it.copy(cutout = it.cutout.copy(offsetYdp = v)) }
                                hub.onOverlayRefreshRequested?.invoke()
                            }
                            PrecisionSlider("Pill width", settings.cutout.collapsedWidthDp, 108f..280f, 2f, "${settings.cutout.collapsedWidthDp.toInt()} dp") { v ->
                                hub.repository.store.update { it.copy(cutout = it.cutout.copy(collapsedWidthDp = v)) }
                                hub.onOverlayRefreshRequested?.invoke()
                            }
                            PrecisionSlider("Pill height", settings.cutout.collapsedHeightDp, 26f..54f, 1f, "${settings.cutout.collapsedHeightDp.toInt()} dp") { v ->
                                hub.repository.store.update { it.copy(cutout = it.cutout.copy(collapsedHeightDp = v)) }
                                hub.onOverlayRefreshRequested?.invoke()
                            }
                            if (settings.cutout.placementMode == IslandPlacementMode.WRAP_CUTOUT) {
                                PrecisionSlider("Camera lens gap", settings.cutout.cameraGapDp, 20f..100f, 1f, "${settings.cutout.cameraGapDp.toInt()} dp") { v ->
                                    hub.repository.store.update { it.copy(cutout = it.cutout.copy(cameraGapDp = v)) }
                                    hub.onOverlayRefreshRequested?.invoke()
                                }
                            }
                            PrecisionSlider("Corner roundness", settings.cutout.cornerRadiusDp, 10f..32f, 1f, "${settings.cutout.cornerRadiusDp.toInt()} dp") { v ->
                                hub.repository.store.update { it.copy(cutout = it.cutout.copy(cornerRadiusDp = v)) }
                                hub.onOverlayRefreshRequested?.invoke()
                            }
                            PrecisionSlider("Summoned Bloop size", settings.summonedScaleDp.toFloat(), 44f..108f, 4f, "${settings.summonedScaleDp} dp") { v ->
                                hub.repository.store.update { it.copy(summonedScaleDp = v.toInt()) }
                                hub.onMascotResizeRequested?.invoke()
                            }
                            Spacer(Modifier.height(6.dp))
                            Text("Summoned character view", fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkPrimary, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.height(6.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PetViewMode.entries.forEach { vm ->
                                    BloopPillChip(vm.label, settings.petViewMode == vm, Modifier.weight(1f)) {
                                        hub.repository.store.update { it.copy(petViewMode = vm) }
                                    }
                                }
                            }
                            ToggleRow("Show Bloop peeking when idle", settings.cutout.alwaysShowEyesWhenIdle) { v ->
                                hub.repository.store.update { it.copy(cutout = it.cutout.copy(alwaysShowEyesWhenIdle = v)) }
                            }
                        }
                    }

                    else -> {
                        CozyCard(Modifier.staggeredReveal(0, cat)) {
                            Text("Sensory & Motion", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
                            ToggleRow("Auto-hide in landscape fullscreen", settings.autoHideInFullscreen) { v ->
                                hub.repository.store.update { it.copy(autoHideInFullscreen = v) }
                            }
                            ToggleRow("Reduced motion (calm transitions)", settings.reducedMotion) { v ->
                                hub.repository.store.update { it.copy(reducedMotion = v) }
                            }
                            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("Notification chime (pixel pop)", modifier = Modifier.weight(1f), fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkPrimary)
                                BloopPillChip("Test", false) { hub.soundAndHaptics.previewNotifChime() }
                                Spacer(Modifier.width(6.dp))
                                Switch(checked = settings.notificationSoundsEnabled, onCheckedChange = { v ->
                                    hub.repository.store.update { it.copy(notificationSoundsEnabled = v) }
                                })
                            }
                            ToggleRow("Cozy sound effects (optional)", settings.soundsEnabled) { v ->
                                hub.repository.store.update { it.copy(soundsEnabled = v) }
                            }
                            ToggleRow("Vibration / haptics (optional)", settings.hapticsEnabled) { v ->
                                hub.repository.store.update { it.copy(hapticsEnabled = v) }
                            }
                            ToggleRow("Summoned Bloop roams edges", settings.petAutoRoam) { v ->
                                hub.repository.store.update { it.copy(petAutoRoam = v) }
                            }
                        }
                        CozyCard(Modifier.staggeredReveal(1, cat)) {
                            Text("Keep Alive ($oemTitle)", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
                            Text(oemBody, fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted)
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                BloopPillChip("Autostart", false, Modifier.weight(1f)) { PermissionHelper.openOemAutoStartBestEffort(ctx) }
                                BloopPillChip("Battery", false, Modifier.weight(1f)) { PermissionHelper.openBatteryOptimizationSettings(ctx) }
                            }
                            Spacer(Modifier.height(14.dp))
                            Text("Local JSON Backup", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                BloopPillChip("Export", true, Modifier.weight(1f), onClick = onExportBackup)
                                BloopPillChip("Restore", false, Modifier.weight(1f), onClick = onImportBackup)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PrecisionSlider(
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
                Modifier
                    .size(28.dp)
                    .bounceClick(0.86f) { onChange((value - step).coerceIn(range.start, range.endInclusive)) }
                    .clip(CircleShape)
                    .background(pal.elevated)
                    .border(1.dp, pal.border, CircleShape),
                contentAlignment = Alignment.Center
            ) { Text("−", color = pal.inkPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
            Text(
                display,
                fontFamily = MontserratFontFamily,
                fontSize = 11.5.sp,
                color = pal.accentViolet,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.widthIn(min = 44.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Box(
                Modifier
                    .size(28.dp)
                    .bounceClick(0.86f) { onChange((value + step).coerceIn(range.start, range.endInclusive)) }
                    .clip(CircleShape)
                    .background(pal.elevated)
                    .border(1.dp, pal.border, CircleShape),
                contentAlignment = Alignment.Center
            ) { Text("+", color = pal.inkPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
        }
    }
    Slider(value = value, onValueChange = onChange, valueRange = range)
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val pal = BloopTheme.palette
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkPrimary)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
