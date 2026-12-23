package com.bloop.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bloop.app.ui.theme.BloopTheme
import com.bloop.app.ui.theme.FredokaFontFamily
import com.bloop.app.ui.theme.MontserratFontFamily
import com.bloop.core.data.CutoutConfig
import com.bloop.core.data.IslandPlacementMode
import com.bloop.core.design.BloopColors
import com.bloop.sprites.CoatPalette
import com.bloop.sprites.HatAccessory
import com.bloop.sprites.MascotState
import com.bloop.sprites.PixelSpritePainter
import com.bloop.sprites.SpriteAtlasCache
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Zero-recomposition tactile bounce modifier using graphicsLayer only.
 * Gives every button, tile, chip, and hero card a plush jelly press & spring overshoot.
 */
fun Modifier.bounceClick(
    pressedScale: Float = 0.92f,
    onClick: () -> Unit
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = 0.48f,
            stiffness = 460f
        ),
        label = "bounceClickScale"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interaction,
            indication = null,
            onClick = onClick
        )
}

/**
 * True Hold-and-Slide Liquid Glass Bouncy Capsule Navigation Bar!
 * - Tap any tab for a silky spring pop
 * - HOLD and slide left/right across the capsule: a squishy translucent liquid lens
 *   tracks your finger, stretches by drag velocity, magnifies the icon beneath it,
 *   and snaps elastically onto the nearest tab on release!
 */
@Composable
fun HoldableLiquidCapsuleNav(
    activeTab: AppTab,
    onSelect: (AppTab) -> Unit,
    cache: SpriteAtlasCache? = null,
    deckBadgeCount: Int = 0,
    modifier: Modifier = Modifier
) {
    val pal = BloopTheme.palette
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val tabs = AppTab.entries
    val count = tabs.size

    var trackWidthPx by remember { mutableFloatStateOf(0f) }
    val lensIndex = remember { Animatable(activeTab.ordinal.toFloat()) }
    var isHolding by remember { mutableStateOf(false) }
    var dragVelocity by remember { mutableFloatStateOf(0f) }
    var lastDragX by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(activeTab, isHolding) {
        if (!isHolding) {
            lensIndex.animateTo(
                targetValue = activeTab.ordinal.toFloat(),
                animationSpec = spring(dampingRatio = 0.56f, stiffness = 310f)
            )
        }
    }

    val lensScaleX by animateFloatAsState(
        targetValue = when {
            isHolding -> (1.14f + (abs(dragVelocity) * 0.008f).coerceAtMost(0.18f))
            else -> 1f
        },
        animationSpec = spring(dampingRatio = 0.48f, stiffness = 360f),
        label = "lensStretchX"
    )
    val lensScaleY by animateFloatAsState(
        targetValue = if (isHolding) 1.08f else 1f,
        animationSpec = spring(dampingRatio = 0.50f, stiffness = 360f),
        label = "lensStretchY"
    )
    val barLiftScale by animateFloatAsState(
        targetValue = if (isHolding) 1.025f else 1f,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = 380f),
        label = "barLift"
    )

    val outerBg = if (pal.isDark) Color(0xF20A0B0F) else Color(0xF5FFFDF9)
    val lensBg = if (pal.isDark) {
        Brush.verticalGradient(listOf(Color(0x558F75FF), Color(0x286C52EE)))
    } else {
        Brush.verticalGradient(listOf(Color(0x365D38FD), Color(0x1C8F75FF)))
    }
    val rimBrush = Brush.verticalGradient(
        listOf(
            Color.White.copy(alpha = if (pal.isDark) 0.24f else 0.9f),
            pal.border.copy(alpha = 0.7f)
        )
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .graphicsLayer {
                scaleX = barLiftScale
                scaleY = barLiftScale
            }
            .shadow(
                elevation = if (isHolding) 24.dp else 16.dp,
                shape = RoundedCornerShape(36.dp),
                ambientColor = Color(0x35000000),
                spotColor = pal.accentViolet.copy(alpha = if (isHolding) 0.30f else 0.14f)
            )
            .clip(RoundedCornerShape(36.dp))
            .background(outerBg)
            .border(1.1.dp, rimBrush, RoundedCornerShape(36.dp))
            .height(68.dp)
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .onSizeChanged { trackWidthPx = it.width.toFloat() }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (trackWidthPx <= 1f) return@awaitEachGesture
                    val cellW = trackWidthPx / count
                    val downIdx = (down.position.x / cellW).toInt().coerceIn(0, count - 1)
                    var dragged = false
                    isHolding = true
                    lastDragX = down.position.x
                    dragVelocity = 0f

                    val pointerId = down.id
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                        if (!change.pressed) break
                        val x = change.position.x
                        val dist = abs(x - down.position.x)
                        if (dist > 10f) dragged = true
                        if (dragged) {
                            dragVelocity = x - lastDragX
                            lastDragX = x
                            change.consume()
                            val target = (x / cellW - 0.5f).coerceIn(-0.18f, (count - 1) + 0.18f)
                            scope.launch { lensIndex.snapTo(target) }
                        }
                    }

                    // CRITICAL FIX: Fast taps ALWAYS select downIdx immediately instead of stale lensIndex!
                    val snapped = if (dragged) {
                        lensIndex.value.roundToInt().coerceIn(0, count - 1)
                    } else {
                        downIdx
                    }
                    isHolding = false
                    dragVelocity = 0f
                    onSelect(tabs[snapped])
                    scope.launch {
                        lensIndex.animateTo(
                            snapped.toFloat(),
                            spring(dampingRatio = 0.48f, stiffness = 320f)
                        )
                    }
                }
            }
    ) {
        // Liquid sliding glossy pill lens behind active tab!
        if (trackWidthPx > 1f) {
            val cellW = trackWidthPx / count
            val lensW = with(density) { cellW.toDp() }
            Box(
                modifier = Modifier
                    .offset { IntOffset((lensIndex.value * cellW).roundToInt(), 0) }
                    .width(lensW)
                    .fillMaxHeight()
                    .graphicsLayer {
                        scaleX = lensScaleX
                        scaleY = lensScaleY
                    }
                    .clip(RoundedCornerShape(28.dp))
                    .background(lensBg)
                    .border(
                        width = 1.dp,
                        color = if (isHolding) pal.accentViolet.copy(alpha = 0.55f) else Color.White.copy(alpha = if (pal.isDark) 0.22f else 0.7f),
                        shape = RoundedCornerShape(28.dp)
                    )
            )
        }

        // Icons & labels smoothly lifting under the liquid lens
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEachIndexed { idx, tab ->
                val proximity = (1f - abs(lensIndex.value - idx)).coerceIn(0f, 1f)
                val iconScale = 1f + proximity * (if (isHolding) 0.20f else 0.10f)
                val ink by animateColorAsState(
                    targetValue = if (proximity > 0.45f) pal.accentViolet else pal.inkMuted,
                    label = "navInk$idx"
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .graphicsLayer {
                            scaleX = iconScale
                            scaleY = iconScale
                            translationY = -proximity * 1.5f
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    if (cache != null) {
                        Box(contentAlignment = Alignment.TopEnd) {
                            PixelIconCompose(
                                cache = cache,
                                icon = tab.icon,
                                size = 24.dp,
                                alpha = if (proximity > 0.35f) 1f else 0.68f
                            )
                            if (tab == AppTab.DECK && deckBadgeCount > 0) {
                                Box(
                                    Modifier
                                        .offset(x = 5.dp, y = (-3).dp)
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(pal.coral)
                                        .border(1.dp, outerBg, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        if (deckBadgeCount > 9) "9+" else "$deckBadgeCount",
                                        color = Color.White,
                                        fontSize = 8.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }
                        }
                    } else {
                        Box(Modifier.size(18.dp).clip(CircleShape).background(ink))
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        tab.label,
                        color = ink,
                        fontFamily = MontserratFontFamily,
                        fontWeight = if (proximity > 0.45f) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 10.sp,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * Live visual cutout preview showing exactly where the camera lens sits relative to Bloop's pill.
 */
@Composable
fun CutoutPreviewStrip(
    cache: SpriteAtlasCache,
    cutout: CutoutConfig,
    coat: CoatPalette,
    hat: HatAccessory,
    focusTimer: com.bloop.core.system.FocusTimerSnapshot? = null,
    modifier: Modifier = Modifier
) {
    val pal = BloopTheme.palette
    val spritePainter = remember { PixelSpritePainter() }
    val dst = remember { android.graphics.RectF() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(92.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(if (pal.isDark) Color(0xFF0E1320) else Color(0xFFEAF0FA))
            .border(1.dp, pal.border, RoundedCornerShape(22.dp))
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val dp = density
            val cx = size.width * 0.5f

            // Simulated status-bar top bezel band
            val pillW = (cutout.collapsedWidthDp * dp).coerceAtMost(size.width - 24f * dp)
            val pillH = cutout.collapsedHeightDp * dp
            val pillX = cx + cutout.offsetXdp * dp * 0.45f
            val pillTop = (cutout.offsetYdp * dp * 0.85f).coerceIn(6f * dp, size.height - pillH - 6f * dp)

            // Draw OLED Island Pill
            drawRoundRect(
                color = Color(BloopColors.ISLAND_CORE),
                topLeft = Offset(pillX - pillW * 0.5f, pillTop),
                size = androidx.compose.ui.geometry.Size(pillW, pillH),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(cutout.cornerRadiusDp * dp)
            )
            drawRoundRect(
                color = Color.White.copy(alpha = 0.22f),
                topLeft = Offset(pillX - pillW * 0.5f, pillTop),
                size = androidx.compose.ui.geometry.Size(pillW, pillH),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(cutout.cornerRadiusDp * dp),
                style = androidx.compose.ui.graphics.drawscope.Stroke(1.2f * dp)
            )

            // Draw Bloop strictly on LEFT wing when WRAP_CUTOUT, or normal left when BELOW
            val spriteSz = (pillH - 6f * dp).coerceAtLeast(18f * dp)
            dst.set(
                pillX - pillW * 0.5f + 8f * dp,
                pillTop + (pillH - spriteSz) * 0.5f,
                pillX - pillW * 0.5f + 8f * dp + spriteSz,
                pillTop + (pillH + spriteSz) * 0.5f
            )
            val activeFocus = focusTimer?.takeIf { it.isRunning }
            drawIntoCanvas { c ->
                spritePainter.drawMascotFrame(
                    c.nativeCanvas, cache,
                    if (activeFocus != null) MascotState.WORK_LAPTOP else MascotState.IDLE_BREATHE,
                    0, coat, hat, dst
                )
            }

            // Live status mint dot OR live Focus Timer/Stopwatch readout on RIGHT wing!
            if (activeFocus != null) {
                drawIntoCanvas { c ->
                    val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        color = BloopColors.FOCUS_MINT_BRIGHT
                        textSize = 10.2f * dp
                        textAlign = android.graphics.Paint.Align.RIGHT
                        isFakeBoldText = true
                    }
                    val txt = (if (activeFocus.isStopwatch) "↑ " else "") + activeFocus.compactFormatted()
                    c.nativeCanvas.drawText(txt, pillX + pillW * 0.5f - 10f * dp, pillTop + pillH * 0.5f + 3.5f * dp, p)
                }
            } else {
                drawCircle(
                    color = Color(BloopColors.FOCUS_MINT_BRIGHT),
                    radius = 4f * dp,
                    center = Offset(pillX + pillW * 0.5f - 14f * dp, pillTop + pillH * 0.5f)
                )
            }

            // Draw simulated physical punch-hole camera lens (always fixed at center-top!)
            val camY = 20f * dp
            drawCircle(Color(0xFF283044), 10.5f * dp, Offset(cx, camY))
            drawCircle(Color(0xFF0A0D14), 7.5f * dp, Offset(cx, camY))
            drawCircle(Color(0xFF4A6FA5), 2.5f * dp, Offset(cx - 2f * dp, camY - 2f * dp))
        }

        val label = if (cutout.placementMode == IslandPlacementMode.WRAP_CUTOUT) {
            "Wrapping camera · Bloop safe on left wing"
        } else {
            "Floating cleanly below camera"
        }
        Text(
            label,
            color = pal.inkMuted,
            fontFamily = MontserratFontFamily,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 8.dp)
        )
    }
}

/** Tactile bouncy pill chip replacing default sterile Material FilterChip. */
@Composable
fun BloopPillChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    accentColor: Color = BloopTheme.palette.accentViolet,
    onClick: () -> Unit
) {
    val pal = BloopTheme.palette
    val bg by animateColorAsState(if (selected) accentColor else pal.elevated, label = "chipBg")
    val fg by animateColorAsState(if (selected) Color.White else pal.inkPrimary, label = "chipFg")
    Box(
        modifier = modifier
            .bounceClick(0.91f, onClick)
            .clip(RoundedCornerShape(18.dp))
            .background(bg)
            .border(
                1.dp,
                if (selected) accentColor.copy(alpha = 0.6f) else pal.border,
                RoundedCornerShape(18.dp)
            )
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = fg,
            fontFamily = MontserratFontFamily,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold
        )
    }
}

/** Plush cozy hero button with subtle gradient + specular edge + bounce click. */
@Composable
fun BloopHeroButton(
    text: String,
    modifier: Modifier = Modifier,
    startColor: Color = BloopTheme.palette.accentViolet,
    endColor: Color = Color(0xFF8C63FF),
    textColor: Color = Color.White,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .shadow(12.dp, RoundedCornerShape(28.dp), spotColor = startColor.copy(alpha = 0.45f))
            .bounceClick(0.95f, onClick)
            .clip(RoundedCornerShape(28.dp))
            .background(Brush.horizontalGradient(listOf(startColor, endColor)))
            .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(28.dp)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            color = textColor,
            fontFamily = FredokaFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 16.5.sp
        )
    }
}

/** Keep FloatingCapsuleNav alias routed cleanly to the new holdable liquid navbar. */
@Composable
fun FloatingCapsuleNav(
    activeTab: AppTab,
    onSelect: (AppTab) -> Unit,
    cache: SpriteAtlasCache? = null,
    modifier: Modifier = Modifier
) = HoldableLiquidCapsuleNav(activeTab, onSelect, cache, 0, modifier)
