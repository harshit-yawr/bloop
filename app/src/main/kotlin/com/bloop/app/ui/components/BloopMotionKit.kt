package com.bloop.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bloop.app.ui.theme.BloopTheme
import com.bloop.app.ui.theme.FredokaFontFamily
import com.bloop.app.ui.theme.MontserratFontFamily
import com.bloop.sprites.BloopPixelIcon
import com.bloop.sprites.PixelSpritePainter
import com.bloop.sprites.SpriteAtlasCache
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Staggered waterfall entrance animation using graphicsLayer only (zero layout thrash!).
 */
fun Modifier.staggeredReveal(index: Int, key: Any? = Unit): Modifier = composed {
    var visible by remember(key) { mutableStateOf(false) }
    LaunchedEffect(key) {
        delay((index * 55L).coerceAtMost(380L))
        visible = true
    }
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(260),
        label = "revealAlpha"
    )
    val offsetY by animateFloatAsState(
        targetValue = if (visible) 0f else 28f,
        animationSpec = spring(dampingRatio = 0.64f, stiffness = 320f),
        label = "revealY"
    )
    val scale by animateFloatAsState(
        targetValue = if (visible) 1f else 0.94f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 340f),
        label = "revealScale"
    )
    this.graphicsLayer {
        this.alpha = alpha
        translationY = offsetY
        scaleX = scale
        scaleY = scale
    }
}

/** Crisp nearest-neighbor 24x24 pixel icon composable. */
@Composable
fun PixelIconCompose(
    cache: SpriteAtlasCache,
    icon: BloopPixelIcon,
    size: Dp = 22.dp,
    alpha: Float = 1f,
    modifier: Modifier = Modifier
) {
    val painter = remember { PixelSpritePainter() }
    val bmp = remember(icon) { cache.getStatic(icon.drawableRes) }
    val dst = remember { android.graphics.RectF() }
    Canvas(modifier = modifier.size(size)) {
        dst.set(0f, 0f, this.size.width, this.size.height)
        drawIntoCanvas { c ->
            painter.drawStatic(c.nativeCanvas, bmp, dst, (alpha * 255).toInt().coerceIn(0, 255))
        }
    }
}

/** Smooth spring-animated sliding segmented category pill bar for sorting every tab cleanly. */
@Composable
fun BloopCategoryBar(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val pal = BloopTheme.palette
    val density = LocalDensity.current
    var trackW by remember { mutableFloatStateOf(0f) }
    val animIdx = remember { Animatable(selectedIndex.toFloat()) }

    LaunchedEffect(selectedIndex) {
        animIdx.animateTo(
            selectedIndex.toFloat(),
            spring(dampingRatio = 0.56f, stiffness = 320f)
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(pal.elevated)
            .border(1.dp, pal.border, RoundedCornerShape(22.dp))
            .padding(4.dp)
            .onSizeChanged { trackW = it.width.toFloat() }
    ) {
        if (trackW > 1f && labels.isNotEmpty()) {
            val cellW = trackW / labels.size
            val pillW = with(density) { cellW.toDp() }
            Box(
                Modifier
                    .offset { IntOffset((animIdx.value * cellW).roundToInt(), 0) }
                    .width(pillW)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(18.dp))
                    .background(pal.accentViolet)
            )
        }
        Row(Modifier.fillMaxSize()) {
            labels.forEachIndexed { idx, label ->
                val selected = idx == selectedIndex
                val ink by animateColorAsState(if (selected) Color.White else pal.inkMuted, label = "catInk")
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onSelect(idx) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        label,
                        color = ink,
                        fontFamily = MontserratFontFamily,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/** Rolling animated vertical number readout (e.g. water glasses, focus minutes, streaks). */
@Composable
fun RollingMetricText(
    valueText: String,
    color: Color,
    fontSizeSp: Int = 24,
    modifier: Modifier = Modifier
) {
    AnimatedContent(
        targetState = valueText,
        transitionSpec = {
            (slideInVertically { it / 2 } + fadeIn(tween(180))) togetherWith
                (slideOutVertically { -it / 2 } + fadeOut(tween(140)))
        },
        label = "rollingMetric",
        modifier = modifier
    ) { text ->
        Text(
            text = text,
            color = color,
            fontFamily = FredokaFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = fontSizeSp.sp
        )
    }
}

/** Animated sloshing water cup filling smoothly to daily hydration goal! */
@Composable
fun AnimatedWaterCup(
    current: Int,
    goal: Int,
    modifier: Modifier = Modifier
) {
    val pal = BloopTheme.palette
    val fillTarget = (current.toFloat() / goal.coerceAtLeast(1)).coerceIn(0.06f, 1f)
    val fill by animateFloatAsState(
        targetValue = fillTarget,
        animationSpec = spring(dampingRatio = 0.56f, stiffness = 180f),
        label = "waterFill"
    )
    val waveShift by rememberInfiniteTransition(label = "wave").animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart),
        label = "wavePhase"
    )

    Box(
        modifier = modifier
            .size(width = 76.dp, height = 88.dp)
            .clip(RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp, topStart = 8.dp, topEnd = 8.dp))
            .background(pal.elevated)
            .border(2.dp, pal.sky.copy(alpha = 0.65f), RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp, topStart = 8.dp, topEnd = 8.dp)),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val waterTop = h * (1f - fill)
            val path = Path().apply {
                moveTo(0f, h)
                lineTo(0f, waterTop)
                var x = 0f
                while (x <= w) {
                    val y = waterTop + sin((x / w) * 2.2f * PI + waveShift).toFloat() * 4.dp.toPx()
                    lineTo(x, y)
                    x += 6f
                }
                lineTo(w, h)
                close()
            }
            drawPath(path, pal.sky.copy(alpha = 0.72f))
            drawCircle(Color.White.copy(alpha = 0.35f), 4.dp.toPx(), Offset(w * 0.28f, (waterTop + h * 0.22f).coerceAtMost(h - 10f)))
        }
        Text(
            "$current/$goal",
            color = if (fill > 0.45f) Color.White else pal.inkPrimary,
            fontFamily = FredokaFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp
        )
    }
}
