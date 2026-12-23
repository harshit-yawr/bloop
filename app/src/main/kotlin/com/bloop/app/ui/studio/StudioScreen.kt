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
import com.bloop.app.ui.components.PixelMascotCompose
import com.bloop.app.ui.components.RollingMetricText
import com.bloop.app.ui.components.bounceClick
import com.bloop.app.ui.components.staggeredReveal
import com.bloop.app.ui.theme.BloopTheme
import com.bloop.app.ui.theme.FredokaFontFamily
import com.bloop.app.ui.theme.MontserratFontFamily
import com.bloop.core.data.AmbientSoundMode
import com.bloop.core.data.BloopSettings
import com.bloop.core.data.PersonalityMode
import com.bloop.core.data.PetViewMode
import com.bloop.core.data.ThemeMode
import com.bloop.core.data.WeatherMode
import com.bloop.core.system.BloopSystemHub
import com.bloop.core.system.IslandState
import com.bloop.core.system.PermissionHelper
import com.bloop.sprites.CoatPalette
import com.bloop.sprites.HatAccessory
import com.bloop.sprites.MascotState
import kotlinx.coroutines.delay

/**
 * Companion Studio:
 *  - Pet: Wardrobe (coats, hats), 28-Animation Gallery, Personality, Roaming, Size & Card view
 *  - Sounds: On-device Ambient Soundscapes (Rain, Brown Noise, Campfire, Wind) + Media Sleep Timer
 *  - Touch: Optional UI sound effects, haptics, reduced motion
 *  - More: Theme, Live Weather & Season, Battery/OEM helper, JSON Backup & Restore
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioScreen(
    hub: BloopSystemHub,
    settings: BloopSettings,
    state: IslandState,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ctx = LocalContext.current
    val pal = BloopTheme.palette
    var category by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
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

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp)
            .padding(top = 12.dp)
    ) {
        Text("Studio", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 28.sp, color = pal.inkPrimary)
        Text(
            listOf(
                "Coats, hats, personality and 28 animations",
                "Ambient focus soundscapes & sleep timer",
                "Subtle button sounds, haptics and motion",
                "Theme, sky weather, battery and backups"
            )[category],
            fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkMuted
        )
        Spacer(Modifier.height(14.dp))

        BloopCategoryBar(
            labels = listOf("Pet", "Sounds", "Touch", "More"),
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
            label = "studioCategory"
        ) { cat ->
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 116.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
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
                                        Modifier.size(36.dp)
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

                        CozyCard(Modifier.staggeredReveal(1, cat)) {
                            Text("Summoned Pet", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
                            PrecisionSlider("Pet size", settings.summonedScaleDp.toFloat(), 44f..108f, 4f, "${settings.summonedScaleDp} dp") { v ->
                                hub.repository.store.update { it.copy(summonedScaleDp = v.toInt()) }
                                hub.onMascotResizeRequested?.invoke()
                            }
                            Spacer(Modifier.height(6.dp))
                            Text("Floating status card view", fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkPrimary, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.height(6.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PetViewMode.entries.forEach { vm ->
                                    BloopPillChip(vm.label, settings.petViewMode == vm, Modifier.weight(1f)) {
                                        hub.repository.store.update { it.copy(petViewMode = vm) }
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            StudioToggleRow("Summoned Bloop roams screen edges", settings.petAutoRoam) { v ->
                                hub.repository.store.update { it.copy(petAutoRoam = v) }
                            }
                        }

                        CozyCard(Modifier.staggeredReveal(2, cat)) {
                            Text("Personality", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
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

                        CozyCard(Modifier.staggeredReveal(3, cat)) {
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
                            Text("Ambient Soundscape", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = pal.inkPrimary)
                            Text("Generated live on-device — zero internet, zero MP3 storage, super calm for studying or sleeping.", fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted, lineHeight = 15.sp)
                            Spacer(Modifier.height(10.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                AmbientSoundMode.entries.forEach { mode ->
                                    BloopPillChip(
                                        label = mode.label,
                                        selected = state.ambientSound == mode,
                                        accentColor = if (mode == AmbientSoundMode.OFF) pal.inkMuted else pal.mint,
                                        onClick = { hub.ambientEngine.setMode(mode) }
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            PrecisionSlider("Soundscape volume", settings.ambientVolume.toFloat(), 5f..100f, 5f, "${settings.ambientVolume}%") { v ->
                                hub.ambientEngine.setVolumePercent(v.toInt())
                            }
                        }

                        CozyCard(Modifier.staggeredReveal(1, cat)) {
                            Text("Sleep Timer", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = pal.inkPrimary)
                            Text("Auto-pauses Spotify/YT Music and stops ambient sounds smoothly.", fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted)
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
                    }

                    2 -> {
                        CozyCard(Modifier.staggeredReveal(0, cat)) {
                            Text("Touch & Motion", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
                            Text("Whisper-quiet by default. Enable gentle chimes or subtle clicks whenever you like.", fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted)
                            Spacer(Modifier.height(6.dp))
                            StudioToggleRow("Soft UI sound effects", settings.soundsEnabled) { v ->
                                hub.repository.store.update { it.copy(soundsEnabled = v) }
                            }
                            StudioToggleRow("Haptic feedback", settings.hapticsEnabled) { v ->
                                hub.repository.store.update { it.copy(hapticsEnabled = v) }
                            }
                            StudioToggleRow("Reduced motion", settings.reducedMotion) { v ->
                                hub.repository.store.update { it.copy(reducedMotion = v) }
                            }
                        }
                    }

                    else -> {
                        CozyCard(Modifier.staggeredReveal(0, cat)) {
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

                        CozyCard(Modifier.staggeredReveal(1, cat)) {
                            Text("Background access · $oemTitle", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
                            Text(oemBody, fontFamily = MontserratFontFamily, fontSize = 11.5.sp, color = pal.inkMuted)
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                BloopPillChip("Autostart", false, Modifier.weight(1f)) { PermissionHelper.openOemAutoStartBestEffort(ctx) }
                                BloopPillChip("Battery", false, Modifier.weight(1f)) { PermissionHelper.openBatteryOptimizationSettings(ctx) }
                            }
                            Spacer(Modifier.height(14.dp))
                            Text("Backup & restore", fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = pal.inkPrimary)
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
private fun StudioToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val pal = BloopTheme.palette
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), fontFamily = MontserratFontFamily, fontSize = 12.sp, color = pal.inkPrimary)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
