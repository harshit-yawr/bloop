package com.bloop.overlay

import android.graphics.*
import android.os.Build
import android.os.SystemClock
import com.bloop.core.data.BloopSettings
import com.bloop.core.data.WaterPalette
import com.bloop.core.design.BloopColors
import com.bloop.core.system.IslandState
import kotlin.math.*

/** One continuous water clock for the small pill, notification and expanded deck. */
class LiquidPillRenderer {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = RectF()
    private val clip = Path()
    private val surface = Path()
    private val fill = Path()
    private val matrix = Matrix()
    private var cachedPalette: WaterPalette? = null
    private var cachedCanvasTint: Int = 0
    private var cachedCanvasEnergyBucket: Int = -1
    private var gradient: LinearGradient? = null
    private var previousMs = 0L
    private var phase = 0f
    private var music = 0f
    private var tint = 0
    private var level = 0.58f
    private var speed = 1f

    private val water: Any? = if (Build.VERSION.SDK_INT >= 33) runCatching {
        RuntimeShader("""
            uniform float2 origin;
            uniform float2 sizePx;
            uniform float4 motion;
            uniform float3 crest;
            uniform float3 middle;
            uniform float3 deep;
            uniform float3 accent;
            uniform float openAmount;
            uniform float rippleAge;

            half4 main(float2 point) {
                float2 uv = (point - origin) / sizePx;
                float x = uv.x;
                float y = uv.y;
                float t = motion.x;
                float energy = motion.y;
                float rest = 1.0 - motion.z;
                float aa = 1.15 / sizePx.y;
                float amplitude = (1.0 - 0.32 * openAmount) * (1.0 + 0.19 * energy);
                // A standing mode rocks the two ends in opposite directions. Shorter
                // travelling modes cross it, keeping the average water level stable.
                float tilt = 0.115 * cos(3.141593*x) * sin(2.0*t);
                float surge = 0.052 * sin(6.283185*x - 3.0*t) + 0.021 * sin(12.56637*x + 4.0*t);
                float ripple = 0.0;
                if (rippleAge < 2.5) {
                    float d = abs(x - 0.5) - 0.52 * rippleAge;
                    ripple = 0.09 * cos(21.0*d) * exp(-12.0*d*d - 1.3*rippleAge);
                }
                float front = rest + amplitude * (tilt + surge + ripple);
                float df = y - front;
                float depth = clamp(df / max(1.0-front, 0.16), 0.0, 1.0);
                float w = 0.5 + 0.5 * sin(5.2*x + 1.9*y + t + 0.5*sin(7.0*x-2.0*t));
                float3 bright = mix(crest, accent, energy * 0.42);
                float3 body = mix(middle, accent, energy * 0.50);
                float3 base = mix(float3(0.014,0.020,0.044), deep * 0.30, 0.32 + 0.5*y);
                float3 color = base + body * (0.14 * exp(-10.0*abs(df)));
                float3 liquid = mix(bright, body, smoothstep(0.0,0.45,depth+0.09*w));
                liquid = mix(liquid, deep, smoothstep(0.17,1.12,depth+0.13*(1.0-w)));
                liquid += bright * (0.10 * w * w + 0.08 * sin(8.0*x+3.0*t+depth*4.0));
                color = mix(color, liquid * (0.64+0.18*w), smoothstep(-aa,aa,df));
                color += bright * (0.23 * exp(-19.0*abs(df)));
                float line = 1.0 - smoothstep(aa*0.25,aa*1.8 + 0.003,abs(df));
                color += mix(bright,float3(1.0),0.42) * line * (0.34+0.44*w);
                // Keep text readable while letting the water show through the glass.
                float2 offset = (uv - float2(0.77,0.50)) * float2(4.2,2.35);
                float ink = 1.0 - smoothstep(0.25,1.12,length(offset));
                float shade = (1.0 - 0.51 * openAmount) * (1.0 - motion.w * 0.68 * ink * (1.0-openAmount));
                float glint = 0.5 + 0.5 * sin(13.0*x - 4.0*t + 1.6*sin(7.0*x+t));
                color += float3(0.32,0.36,0.38) * line * pow(glint, 8.0) * (0.6 + energy);
                return half4(half3(clamp(color * shade, 0.0, 1.0)), 1.0);
            }
        """.trimIndent())
    }.getOrNull() else null

    fun drawPill(
        canvas: Canvas, bounds: RectF, cornerRadius: Float, expandedFraction: Float,
        density: Float, settings: BloopSettings, state: IslandState? = null,
        powerSave: Boolean = false, rippleStartMs: Long = 0L, previewMusic: Boolean = false,
        now: Long = SystemClock.uptimeMillis()
    ) {
        if (bounds.isEmpty) return
        val dt = ((now - previousMs) / 1000f).coerceIn(0f, 0.10f)
        val first = previousMs == 0L
        previousMs = now
        val animated = !settings.reducedMotion && !powerSave
        val palette = settings.waterPalette
        val playing = settings.reactiveWater && (previewMusic || state?.media?.isPlaying == true)
        val focus = settings.reactiveWater && state?.timer?.isRunning == true && !state.timer.isPaused
        val ambient = settings.reactiveWater && state?.ambientSound != null && state.ambientSound != com.bloop.core.data.AmbientSoundMode.OFF
        val charging = settings.reactiveWater && state?.device?.isCharging == true
        val targetSpeed = when {
            playing -> 1.19f
            focus -> 0.46f
            ambient -> 0.72f
            charging -> 1.12f
            else -> 0.88f
        }
        val k = if (first || !animated) 1f else 1f - exp(-4.5f * dt)
        speed += (targetSpeed - speed) * k
        music += ((if (playing) 1f else 0f) - music) * k
        level += (settings.waterLevel.coerceIn(30,80) / 100f - level) * k
        val album = state?.media?.accentColor ?: palette.middle
        tint = if (first || !animated) album else BloopColors.blend(tint, album, k)
        if (animated) phase = (phase + dt * speed) % (2f * PI.toFloat())
        val t = if (animated) phase else 0.8f
        // Use the media timeline for a light pulse. No audio capture or microphone.
        val position = state?.media?.estimatedPositionMs(System.currentTimeMillis()) ?: now
        val pulse = sin((position % 1600L) * (2f * PI.toFloat() / 1600f))
        val energy = music * if (animated) (0.74f + 0.22f * pulse) else 0.74f
        val age = if (animated && settings.reactiveWater && rippleStartMs > 0L)
            ((now - rippleStartMs) / 1000f).coerceIn(0f, 3f) else 3f
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = BloopColors.ISLAND_CORE
        if (!settings.liquidFlowEnabled) {
            canvas.drawRoundRect(bounds, cornerRadius, cornerRadius, paint)
        } else {
            val energyBucket = (energy * 8f).roundToInt()
            val qTint = tint and 0xFFF8F8F8.toInt()
            val isCanvasFallback = !(Build.VERSION.SDK_INT >= 33 && water is RuntimeShader && canvas.isHardwareAccelerated)
            if (isCanvasFallback && (palette != cachedPalette || qTint != cachedCanvasTint || energyBucket != cachedCanvasEnergyBucket)) {
                val blendAmt = (energy * 0.46f).coerceIn(0f, 0.55f)
                val cCrest = BloopColors.blend(palette.crest, tint, blendAmt * 0.85f)
                val cMid = BloopColors.blend(palette.middle, tint, blendAmt)
                val cDeep = BloopColors.blend(palette.deep, tint, blendAmt * 0.45f)
                gradient = LinearGradient(0f, 0f, 0f, 1f,
                    intArrayOf(cCrest, cMid, cDeep),
                    floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
                cachedPalette = palette
                cachedCanvasTint = qTint
                cachedCanvasEnergyBucket = energyBucket
            } else if (palette != cachedPalette) {
                gradient = LinearGradient(0f, 0f, 0f, 1f,
                    intArrayOf(palette.crest, palette.middle, palette.deep),
                    floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
                cachedPalette = palette
            }
            val h = bounds.height()
            if (Build.VERSION.SDK_INT >= 33 && water is RuntimeShader && canvas.isHardwareAccelerated) {
                water.setFloatUniform("origin", bounds.left, bounds.top)
                water.setFloatUniform("sizePx", bounds.width(), h)
                water.setFloatUniform("motion", t, energy, level, if (state == null) 0f else 1f)
                water.setFloatUniform("openAmount", expandedFraction)
                water.setFloatUniform("rippleAge", age)
                water.setFloatUniform("crest", Color.red(palette.crest)/255f, Color.green(palette.crest)/255f, Color.blue(palette.crest)/255f)
                water.setFloatUniform("middle", Color.red(palette.middle)/255f, Color.green(palette.middle)/255f, Color.blue(palette.middle)/255f)
                water.setFloatUniform("deep", Color.red(palette.deep)/255f, Color.green(palette.deep)/255f, Color.blue(palette.deep)/255f)
                water.setFloatUniform("accent", Color.red(tint)/255f, Color.green(tint)/255f, Color.blue(tint)/255f)
                paint.shader = water
                paint.alpha = 255
                canvas.drawRoundRect(bounds, cornerRadius, cornerRadius, paint)
                paint.shader = null
            } else {
                canvas.drawRoundRect(bounds, cornerRadius, cornerRadius, paint)
                drawCanvasWater(canvas, bounds, cornerRadius, t, energy, palette, expandedFraction, density)
            }
        }
        edge.set(bounds)
        edge.inset(density / 2, density / 2)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = density
        paint.color = if (settings.liquidFlowEnabled) {
            BloopColors.withAlpha(BloopColors.blend(palette.crest, tint, (energy * 0.40f).coerceIn(0f, 0.45f)), 0.42f)
        } else 0x34FFFFFF
        canvas.drawRoundRect(edge, cornerRadius, cornerRadius, paint)
    }

    private fun drawCanvasWater(canvas: Canvas, b: RectF, r: Float, t: Float, energy: Float,
                                palette: WaterPalette, open: Float, density: Float) {
        clip.rewind()
        clip.addRoundRect(b, r, r, Path.Direction.CW)
        val save = canvas.save()
        canvas.clipPath(clip)
        matrix.setScale(1f, b.height() * level)
        matrix.postTranslate(0f, b.bottom - b.height() * level)
        gradient?.setLocalMatrix(matrix)
        surface.rewind()
        for (i in 0..48) {
            val x = i / 48f
            val tilt = 0.115f * cos(PI.toFloat()*x) * sin(2f*t)
            val wave = tilt + 0.052f*sin(6.283f*x - 3f*t) + 0.021f*sin(12.566f*x + 4f*t)
            val y = b.top + b.height()*(1f-level + wave*(1f+0.19f*energy)*(1f-0.32f*open))
            if (i == 0) surface.moveTo(b.left,y) else surface.lineTo(b.left+b.width()*x,y)
        }
        fill.set(surface)
        fill.lineTo(b.right,b.bottom)
        fill.lineTo(b.left,b.bottom)
        fill.close()
        paint.style = Paint.Style.FILL
        paint.shader = gradient
        paint.alpha = (175*(1f-0.55f*open)).toInt()
        canvas.drawPath(fill,paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.color = BloopColors.withAlpha(palette.crest, 0.16f)
        paint.strokeWidth = 5f*density
        canvas.drawPath(surface,paint)
        paint.color = BloopColors.withAlpha(palette.crest, 0.69f)
        paint.strokeWidth = density
        canvas.drawPath(surface,paint)
        canvas.restoreToCount(save)
    }
}
