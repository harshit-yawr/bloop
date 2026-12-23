package com.bloop.overlay

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import com.bloop.core.design.BloopColors

/**
 * Hardware-accelerated liquid OLED glass capsule renderer.
 * Draws deep OLED black core, soft vertical sheen gradient, specular top catchlight rim,
 * and optional AGSL fluid accent aurora (API 33+). Zero allocations inside steady-state draw().
 */
class LiquidPillRenderer {
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private var cachedHeight = -1f
    private var sheenShader: LinearGradient? = null
    private var rimShader: LinearGradient? = null

    private val agslShader: Any? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        runCatching {
            RuntimeShader(
                """
                uniform float2 iResolution;
                uniform float iTime;
                uniform half4 iTint;
                half4 main(float2 fragCoord) {
                    float2 uv = fragCoord / max(iResolution, float2(1.0));
                    float w1 = sin(uv.x * 4.5 + iTime * 0.9) * 0.5 + 0.5;
                    float w2 = cos(uv.x * 2.8 - iTime * 0.6) * 0.5 + 0.5;
                    float topBand = smoothstep(0.55, 0.0, uv.y) * 0.16;
                    float blob = smoothstep(0.55, 0.0, distance(uv, float2(0.18 + 0.12 * w1, 0.12))) * 0.12;
                    float blob2 = smoothstep(0.50, 0.0, distance(uv, float2(0.82 - 0.10 * w2, 0.18))) * 0.10;
                    float glow = topBand * (0.45 + 0.55 * w1) + blob + blob2;
                    return half4(iTint.rgb * glow, glow);
                }
                """.trimIndent()
            )
        }.getOrNull()
    } else null

    fun drawPill(
        canvas: Canvas,
        bounds: RectF,
        cornerRadius: Float,
        expandedFraction: Float,
        accentColor: Int,
        timeSeconds: Float,
        density: Float,
        allowAurora: Boolean = true
    ) {
        val h = bounds.height()
        if (kotlin.math.abs(h - cachedHeight) > 2f) {
            cachedHeight = h
            sheenShader = LinearGradient(
                0f, bounds.top, 0f, bounds.top + h * 0.36f,
                intArrayOf(0x1CFFFFFF, 0x06FFFFFF, 0x00FFFFFF),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
            rimShader = LinearGradient(
                0f, bounds.top, 0f, bounds.bottom,
                intArrayOf(0x48FFFFFF, 0x1AFFFFFF, 0x0DFFFFFF),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
        }

        // Deep OLED capsule backing smoothly lifts when expanding into deck
        bgPaint.color = BloopColors.blend(BloopColors.ISLAND_CORE, 0xFF0E1119.toInt(), expandedFraction)
        canvas.drawRoundRect(bounds, cornerRadius, cornerRadius, bgPaint)

        // Fluid AGSL aurora tint wash (API 33+, skipped during Battery Saver)
        if (allowAurora && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && agslShader is RuntimeShader && expandedFraction > 0.04f) {
            val r = ((accentColor ushr 16) and 0xFF) / 255f
            val g = ((accentColor ushr 8) and 0xFF) / 255f
            val b = (accentColor and 0xFF) / 255f
            agslShader.setFloatUniform("iResolution", bounds.width(), h)
            agslShader.setFloatUniform("iTime", timeSeconds)
            agslShader.setFloatUniform("iTint", r, g, b, expandedFraction)
            glowPaint.shader = agslShader
            glowPaint.alpha = (expandedFraction * 220).toInt().coerceIn(0, 220)
            canvas.drawRoundRect(bounds, cornerRadius, cornerRadius, glowPaint)
            glowPaint.shader = null
        }

        // Liquid glass top specular sheen
        if (expandedFraction > 0.08f && sheenShader != null) {
            sheenPaint.shader = sheenShader
            sheenPaint.alpha = (expandedFraction * 255).toInt().coerceIn(0, 255)
            canvas.drawRoundRect(bounds, cornerRadius, cornerRadius, sheenPaint)
            sheenPaint.shader = null
        }

        // Soft luminous rim catchlight
        rimPaint.strokeWidth = (1.15f * density).coerceAtLeast(1f)
        rimPaint.shader = if (expandedFraction > 0.1f) rimShader else null
        if (rimPaint.shader == null) {
            rimPaint.color = 0x26FFFFFF
        }
        canvas.drawRoundRect(bounds, cornerRadius, cornerRadius, rimPaint)
        rimPaint.shader = null
    }
}
