package com.bloop.app.ui.components

import kotlinx.coroutines.launch
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bloop.app.ui.theme.BloopTheme
import com.bloop.app.ui.theme.FredokaFontFamily
import com.bloop.app.ui.theme.MontserratFontFamily
import com.bloop.core.design.BloopColors
import com.bloop.core.design.Season
import com.bloop.core.design.SkyPalette
import com.bloop.core.design.WeatherCondition
import com.bloop.core.system.CalendarBlock
import com.bloop.core.system.SkySnapshot
import com.bloop.sprites.BloopFxParticle
import com.bloop.sprites.BloopPixelIcon
import com.bloop.sprites.CoatPalette
import com.bloop.sprites.HatAccessory
import com.bloop.sprites.MascotState
import com.bloop.sprites.PixelSpritePainter
import com.bloop.sprites.SanctuaryProp
import com.bloop.sprites.SpriteAtlasCache
import com.bloop.sprites.treeDrawableRes
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class AppTab(val label: String, val icon: BloopPixelIcon) {
    HOME("Home", BloopPixelIcon.HOME),
    DAY("Day", BloopPixelIcon.CLOCK),
    ISLAND("Island", BloopPixelIcon.DECK),
    GARDEN("Garden", BloopPixelIcon.GARDEN),
    STUDIO("Studio", BloopPixelIcon.STUDIO)
}

/**
 * Legacy name kept clean in BloopComponents; actual capsule navbar lives in LiquidDesignKit.kt.
 */

/**
 * Nearest-neighbor animated pixel sprite wrapper inside Jetpack Compose using the shared atlas cache.
 */
@Composable
fun PixelMascotCompose(
    cache: SpriteAtlasCache,
    state: MascotState,
    coat: CoatPalette,
    hat: HatAccessory,
    size: Dp = 128.dp,
    reducedMotion: Boolean = false,
    modifier: Modifier = Modifier
) {
    val painter = remember { PixelSpritePainter() }
    var frame by remember(state) { mutableIntStateOf(0) }
    LaunchedEffect(state, reducedMotion) {
        if (reducedMotion) {
            frame = 0
            return@LaunchedEffect
        }
        while (true) {
            delay(state.frameDurationMs.coerceIn(70L, 450L))
            frame = (frame + 1) % state.frameCount
        }
    }
    val dest = remember { android.graphics.RectF() }
    Canvas(modifier = modifier.size(size)) {
        dest.set(0f, 0f, this.size.width, this.size.height)
        drawIntoCanvas { c ->
            painter.drawMascotFrame(c.nativeCanvas, cache, state, frame, coat, hat, dest)
        }
    }
}

/**
 * Live sanctuary hero card showing sky gradient (Dawn/Day/Sunset/Night), sun or crescent moon,
 * drifting clouds/stars/rain/snow, seasonal pixel tree with cardinal in winter, and animated Bloop!
 */
@Composable
fun SanctuaryRoomPreview(
    cache: SpriteAtlasCache,
    sky: SkySnapshot,
    mascotState: MascotState,
    coat: CoatPalette,
    hat: HatAccessory,
    speechText: String?,
    reducedMotion: Boolean,
    onTapMascot: () -> Unit,
    patCount: Int,
    unreadMailCount: Int = 0,
    modifier: Modifier = Modifier
) {
    val gradient = remember(sky.phase, sky.weather) { SkyPalette.forPhase(sky.phase, sky.weather) }
    val spritePainter = remember { PixelSpritePainter() }
    val propDest = remember { android.graphics.RectF() }
    var tick by remember { mutableFloatStateOf(0f) }
    var bounce by remember(reducedMotion) { mutableStateOf(false) }
    val bounceScale by animateFloatAsState(
        targetValue = if (bounce) 1.18f else 1f,
        animationSpec = spring(dampingRatio = 0.42f, stiffness = Spring.StiffnessMedium),
        label = "mascotBounce"
    )
    val burstProgress = remember(reducedMotion) { androidx.compose.animation.core.Animatable(1f) }
    LaunchedEffect(patCount) {
        if (patCount == 0 || reducedMotion) return@LaunchedEffect
        bounce = true
        burstProgress.snapTo(0f)
        launch {
            delay(150L)
            bounce = false
        }
        burstProgress.animateTo(1f, androidx.compose.animation.core.tween(680))
    }

    LaunchedEffect(reducedMotion) {
        if (reducedMotion) return@LaunchedEffect
        while (true) {
            delay(50L)
            tick = (tick + 0.018f) % 1000f
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(242.dp)
            .shadow(16.dp, RoundedCornerShape(30.dp), spotColor = Color(gradient.topColor).copy(alpha = 0.4f))
            .clip(RoundedCornerShape(30.dp))
            .background(Brush.verticalGradient(listOf(Color(gradient.topColor), Color(gradient.bottomColor))))
            .border(1.dp, Color.White.copy(alpha = if (gradient.isDark) 0.14f else 0.6f), RoundedCornerShape(30.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClickLabel = "Pat Bloop",
                onClick = onTapMascot
            )
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (gradient.isDark) {
                repeat(18) { i ->
                    val sx = (i * 0.618f * w) % w
                    val sy = (i * 0.273f * h * 0.56f) % (h * 0.54f)
                    val twinkle = 0.4f + 0.6f * ((sin(tick * 7f + i) + 1f) * 0.5f)
                    drawCircle(Color.White.copy(alpha = twinkle), radius = if (i % 3 == 0) 2.5.dp.toPx() else 1.5.dp.toPx(), center = Offset(sx, sy))
                }
                val moonC = Offset(w * 0.8f, h * 0.21f)
                drawCircle(Color(gradient.accentColor).copy(alpha = 0.22f), 28.dp.toPx(), moonC)
                drawCircle(Color(gradient.accentColor), 18.dp.toPx(), moonC)
                drawCircle(Color(gradient.topColor), 15.dp.toPx(), moonC + Offset(7.dp.toPx(), -5.dp.toPx()))
            } else {
                val sunC = Offset(w * 0.78f, h * 0.23f)
                drawCircle(Color(gradient.accentColor).copy(alpha = 0.25f + 0.06f * sin(tick * 2f)), 38.dp.toPx(), sunC)
                drawCircle(Color(gradient.accentColor), 20.dp.toPx(), sunC)
                repeat(3) { i ->
                    val cx = ((tick * (13f + i * 3f) + i * w * 0.36f) % (w + 110.dp.toPx())) - 55.dp.toPx()
                    val cy = (28f + i * 24f).dp.toPx()
                    drawCircle(Color.White.copy(alpha = 0.76f), 15.dp.toPx(), Offset(cx, cy))
                    drawCircle(Color.White.copy(alpha = 0.76f), 19.dp.toPx(), Offset(cx + 17.dp.toPx(), cy - 4.dp.toPx()))
                    drawCircle(Color.White.copy(alpha = 0.76f), 13.dp.toPx(), Offset(cx + 35.dp.toPx(), cy))
                }
            }

            // Two-layer rolling meadow hills for cozy depth
            drawOval(
                color = Color(BloopColors.blend(gradient.groundColor, if (gradient.isDark) 0xFF102024.toInt() else 0xFF7ECB90.toInt(), 0.25f)),
                topLeft = Offset(-w * 0.28f, h * 0.66f),
                size = androidx.compose.ui.geometry.Size(w * 1.15f, h * 0.62f)
            )
            drawOval(
                color = Color(gradient.groundColor),
                topLeft = Offset(-w * 0.08f, h * 0.71f),
                size = androidx.compose.ui.geometry.Size(w * 1.28f, h * 0.62f)
            )

            // Cozy diorama pixel props!
            fun drawProp(prop: SanctuaryProp, x: Float, yBottom: Float, widthDp: Float, heightDp: Float) {
                val bmp = cache.getStatic(prop.drawableRes) ?: return
                val pw = widthDp.dp.toPx()
                val ph = heightDp.dp.toPx()
                propDest.set(x, yBottom - ph, x + pw, yBottom)
                drawIntoCanvas { c -> spritePainter.drawStatic(c.nativeCanvas, bmp, propDest) }
            }

            // Warm lantern glow at dusk/night!
            val lampX = 24.dp.toPx()
            val lampBottom = h * 0.80f
            if (gradient.isDark || sky.phase == com.bloop.core.design.SkyPhase.SUNSET) {
                val pulse = 0.26f + 0.10f * sin(tick * 5f)
                drawCircle(Color(0xFFFFD166).copy(alpha = pulse), 26.dp.toPx(), Offset(lampX + 14.dp.toPx(), lampBottom - 34.dp.toPx()))
            }
            drawProp(SanctuaryProp.LAMP, lampX, lampBottom, 28f, 44f)
            drawProp(SanctuaryProp.BIRDHOUSE, 62.dp.toPx(), h * 0.77f, 30f, 42f)
            drawProp(SanctuaryProp.MUSHROOM, w * 0.25f, h * 0.87f, 24f, 24f)
            drawProp(SanctuaryProp.CUSHION, w * 0.5f - 28.dp.toPx(), h * 0.90f, 56f, 24f)
            drawProp(SanctuaryProp.MUG, w * 0.66f, h * 0.88f, 24f, 24f)

            // Mailbox on right (bobs subtly when unread email > 0!)
            val mailBob = if (unreadMailCount > 0) sin(tick * 10f) * 2.dp.toPx() else 0f
            drawProp(SanctuaryProp.MAILBOX, w - 98.dp.toPx(), h * 0.81f + mailBob, 32f, 42f)

            // Seasonal pixel tree
            val treeBmp = cache.getStatic(sky.season.treeDrawableRes())
            if (treeBmp != null) {
                val tw = 74.dp.toPx()
                val th = 89.dp.toPx()
                propDest.set(w - tw - 12.dp.toPx(), h * 0.78f - th, w - 12.dp.toPx(), h * 0.78f)
                drawIntoCanvas { c -> spritePainter.drawStatic(c.nativeCanvas, treeBmp, propDest) }
            }

            // Seasonal ambient drifting particles (petals, autumn leaves, fireflies, snow, rain!)
            when {
                sky.weather == WeatherCondition.RAIN || sky.weather == WeatherCondition.STORM -> {
                    repeat(24) { i ->
                        val rx = ((i * 37.3f + tick * 65f) % w)
                        val ry = ((i * 53.7f + tick * 195f) % h)
                        drawLine(Color(0x99CCF0FF), Offset(rx, ry), Offset(rx - 5.dp.toPx(), ry + 13.dp.toPx()), strokeWidth = 1.6.dp.toPx())
                    }
                }
                sky.weather == WeatherCondition.SNOW -> {
                    repeat(22) { i ->
                        val rx = ((i * 41.9f + sin(tick * 3f + i) * 18f + w) % w)
                        val ry = ((i * 47.1f + tick * 40f) % h)
                        drawCircle(Color.White.copy(alpha = 0.86f), 2.4.dp.toPx(), Offset(rx, ry))
                    }
                }
                sky.season == Season.SPRING -> {
                    val petalBmp = cache.getStatic(BloopFxParticle.PETAL.drawableRes)
                    repeat(6) { i ->
                        val px = ((i * 68f + tick * 24f + sin(tick * 2f + i) * 20f) % w)
                        val py = ((i * 43f + tick * 32f) % (h * 0.88f))
                        propDest.set(px, py, px + 14.dp.toPx(), py + 14.dp.toPx())
                        drawIntoCanvas { c -> spritePainter.drawStatic(c.nativeCanvas, petalBmp, propDest, 210) }
                    }
                }
                gradient.isDark -> {
                    // Cozy summer/night fireflies near the lantern & meadow!
                    repeat(5) { i ->
                        val fx = w * (0.14f + i * 0.17f) + sin(tick * 2.4f + i * 1.6f) * 16.dp.toPx()
                        val fy = h * 0.72f + cos(tick * 3.1f + i) * 14.dp.toPx()
                        val a = 0.35f + 0.6f * ((sin(tick * 6f + i) + 1f) * 0.5f)
                        drawCircle(Color(0xFFFFE57F).copy(alpha = a), 3.dp.toPx(), Offset(fx, fy))
                    }
                }
            }

            // Tap-burst floating hearts & sparkles!
            val bp = burstProgress.value
            if (bp < 0.99f) {
                val heart = cache.getStatic(BloopFxParticle.HEART.drawableRes)
                val star = cache.getStatic(BloopFxParticle.SPARKLE.drawableRes)
                val cx = w * 0.5f
                val cy = h * 0.62f
                repeat(6) { i ->
                    val ang = (-150f + i * 24f) * (PI / 180.0)
                    val dist = (26f + i % 2 * 18f).dp.toPx() * bp
                    val px = cx + cos(ang).toFloat() * dist * 1.15f
                    val py = cy + sin(ang).toFloat() * dist - 14.dp.toPx() * bp
                    val sz = (18f - 6f * bp).dp.toPx()
                    val bmp = if (i % 2 == 0) heart else star
                    propDest.set(px - sz * 0.5f, py - sz * 0.5f, px + sz * 0.5f, py + sz * 0.5f)
                    drawIntoCanvas { c ->
                        spritePainter.drawStatic(c.nativeCanvas, bmp, propDest, ((1f - bp) * 255).toInt())
                    }
                }
            }
        }

        // Top-left status chip
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(14.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color.Black.copy(alpha = 0.34f))
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val label = buildString {
                append(sky.phase.label)
                append(" · ")
                append(sky.season.label)
                sky.temperatureC?.let { append(" · ${it}°C") }
            }
            Text(label, color = Color.White, fontFamily = MontserratFontFamily, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }

        if (!speechText.isNullOrBlank()) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(start = 12.dp, end = 12.dp, top = 48.dp),
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFFFFFDF8),
                shadowElevation = 6.dp
            ) {
                Text(
                    speechText,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    color = Color(BloopColors.DAY_INK_PRIMARY),
                    fontFamily = FredokaFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
        }

        PixelMascotCompose(
            cache = cache,
            state = mascotState,
            coat = coat,
            hat = hat,
            size = 118.dp,
            reducedMotion = reducedMotion,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 16.dp)
                .graphicsLayer {
                    scaleX = if (reducedMotion) 1f else bounceScale
                    scaleY = scaleX
                }
        )
    }
}

/**
 * Full cozy Leaf-inspired Radial "Follow My Day" Clock rendered in Jetpack Compose.
 */
@Composable
fun RadialDayClockCompose(
    cache: SpriteAtlasCache,
    blocks: List<CalendarBlock>,
    coat: CoatPalette,
    hat: HatAccessory,
    mascotState: MascotState,
    size: Dp = 240.dp,
    modifier: Modifier = Modifier
) {
    val pal = BloopTheme.palette
    val zone = remember { ZoneId.systemDefault() }
    val now = remember { LocalTime.now(zone) }

    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = this.size.minDimension * 0.46f
            val c = center
            drawCircle(pal.surface, r, c)
            blocks.forEach { blk ->
                val st = Instant.ofEpochMilli(blk.startMs).atZone(zone).toLocalTime()
                val en = Instant.ofEpochMilli(blk.endMs).atZone(zone).toLocalTime()
                val startMin = (st.hour % 12) * 60 + st.minute
                val endMin = (en.hour % 12) * 60 + en.minute
                val startAng = -90f + (startMin / 720f) * 360f
                val sweep = (((endMin - startMin + 720) % 720).coerceAtLeast(18)) / 720f * 360f
                drawArc(
                    color = Color(blk.colorArgb),
                    startAngle = startAng,
                    sweepAngle = sweep,
                    useCenter = true,
                    topLeft = Offset(c.x - r + 6.dp.toPx(), c.y - r + 6.dp.toPx()),
                    size = androidx.compose.ui.geometry.Size((r - 6.dp.toPx()) * 2f, (r - 6.dp.toPx()) * 2f)
                )
            }
            // 12 hour tick marks
            repeat(12) { i ->
                val ang = (i * 30.0 - 90.0) * PI / 180.0
                val inner = r - if (i % 3 == 0) 11.dp.toPx() else 6.dp.toPx()
                drawLine(
                    pal.inkMuted.copy(alpha = 0.5f),
                    Offset(c.x + cos(ang).toFloat() * inner, c.y + sin(ang).toFloat() * inner),
                    Offset(c.x + cos(ang).toFloat() * (r - 2.dp.toPx()), c.y + sin(ang).toFloat() * (r - 2.dp.toPx())),
                    strokeWidth = if (i % 3 == 0) 2.5.dp.toPx() else 1.5.dp.toPx()
                )
            }
            drawCircle(pal.border, r, c, style = Stroke(2.dp.toPx()))
            // Current time hand
            val handAng = (-90.0 + ((now.hour % 12) * 60 + now.minute) / 720.0 * 360.0) * PI / 180.0
            drawLine(
                pal.accentViolet,
                c,
                Offset(c.x + cos(handAng).toFloat() * (r - 12.dp.toPx()), c.y + sin(handAng).toFloat() * (r - 12.dp.toPx())),
                strokeWidth = 3.dp.toPx()
            )
            drawCircle(pal.canvas, 34.dp.toPx(), c)
            drawCircle(pal.border, 34.dp.toPx(), c, style = Stroke(1.5.dp.toPx()))
        }
        PixelMascotCompose(cache, mascotState, coat, hat, size = 56.dp)
    }
}

@Composable
fun CozyCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val pal = BloopTheme.palette
    Column(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (pal.isDark) 6.dp else 10.dp,
                shape = RoundedCornerShape(24.dp),
                ambientColor = Color(0x18000000),
                spotColor = Color(0x1828233C)
            )
            .clip(RoundedCornerShape(24.dp))
            .background(pal.surface)
            .border(
                1.dp,
                if (pal.isDark) Color.White.copy(alpha = 0.08f) else pal.border,
                RoundedCornerShape(24.dp)
            )
            .padding(18.dp),
        content = content
    )
}

@Composable
fun StatusDotPill(text: String, dotColor: Color, modifier: Modifier = Modifier) {
    val pal = BloopTheme.palette
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(pal.elevated)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(dotColor))
        Spacer(Modifier.width(6.dp))
        Text(text, color = pal.inkPrimary, fontFamily = MontserratFontFamily, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}
