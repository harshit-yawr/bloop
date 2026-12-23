package com.bloop.sprites

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF

/**
 * Zero-allocation nearest-neighbor sprite blitter for 120Hz Canvas draw loops.
 * Caller reuses a single instance per View/Canvas.
 */
class PixelSpritePainter {
    private val pixelPaint = Paint().apply {
        isFilterBitmap = false
        isAntiAlias = false
        isDither = false
    }
    private val srcRect = Rect()

    fun drawMascotFrame(
        canvas: Canvas,
        cache: SpriteAtlasCache,
        state: MascotState,
        frameIndex: Int,
        coat: CoatPalette,
        hat: HatAccessory,
        dest: RectF,
        alpha: Int = 255,
        mirrorOverride: Boolean? = null
    ) {
        val sheet = cache.getSheet(state, coat) ?: return
        val count = state.frameCount.coerceAtLeast(1)
        val frameW = sheet.width / count
        val frameH = sheet.height
        val safeIdx = ((frameIndex % count) + count) % count
        srcRect.set(safeIdx * frameW, 0, (safeIdx + 1) * frameW, frameH)
        pixelPaint.alpha = alpha.coerceIn(0, 255)

        val shouldMirror = mirrorOverride ?: state.mirroredForLeft
        val saveCount = if (shouldMirror) {
            val c = canvas.save()
            canvas.scale(-1f, 1f, dest.centerX(), dest.centerY())
            c
        } else -1

        canvas.drawBitmap(sheet, srcRect, dest, pixelPaint)

        // Overlay accessory hat on compatible states (skip full umbrella/headphones conflict)
        val skipHat = state == MascotState.RAIN_UMBRELLA ||
            (hat == HatAccessory.HEADPHONES && state == MascotState.MUSIC_BOP)
        val hatRes = hat.drawableRes
        if (!skipHat && hatRes != null) {
            val hatBmp = cache.getStatic(hatRes)
            if (hatBmp != null) {
                srcRect.set(0, 0, hatBmp.width, hatBmp.height)
                canvas.drawBitmap(hatBmp, srcRect, dest, pixelPaint)
            }
        }

        if (saveCount >= 0) canvas.restoreToCount(saveCount)
    }

    fun drawStatic(
        canvas: Canvas,
        bitmap: Bitmap?,
        dest: RectF,
        alpha: Int = 255
    ) {
        if (bitmap == null || bitmap.isRecycled) return
        srcRect.set(0, 0, bitmap.width, bitmap.height)
        pixelPaint.alpha = alpha.coerceIn(0, 255)
        canvas.drawBitmap(bitmap, srcRect, dest, pixelPaint)
    }
}
