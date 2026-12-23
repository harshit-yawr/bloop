package com.bloop.sprites

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes
import java.util.concurrent.ConcurrentHashMap

/**
 * Memory-safe, nearest-neighbor lossless pixel atlas cache.
 * Decodes sheets with inScaled=false once per (state, coat), never inside onDraw().
 * Automatically evicts cached sheets on memory pressure via [trimMemory].
 */
class SpriteAtlasCache(private val context: Context) {
    private val decodeOpts = BitmapFactory.Options().apply {
        inScaled = false
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }

    private data class SheetKey(val resId: Int, val coatId: String)

    private val sheets = ConcurrentHashMap<SheetKey, Bitmap>()
    private val staticProps = ConcurrentHashMap<Int, Bitmap>()

    fun getSheet(state: MascotState, coat: CoatPalette): Bitmap? {
        val key = SheetKey(state.sheetRes, coat.id)
        sheets[key]?.let { if (!it.isRecycled) return it }
        val base = decodeRaw(state.sheetRes) ?: return null
        val result = if (coat == CoatPalette.MINT) base else swapCoat(base, coat)
        sheets[key] = result
        return result
    }

    fun getStatic(@DrawableRes resId: Int): Bitmap? {
        staticProps[resId]?.let { if (!it.isRecycled) return it }
        return decodeRaw(resId)?.also { staticProps[resId] = it }
    }

    fun getLogo(): Bitmap? = getStatic(R.drawable.bloop_logo)

    fun trimMemory() {
        sheets.clear()
        staticProps.clear()
    }

    private fun decodeRaw(@DrawableRes resId: Int): Bitmap? = runCatching {
        BitmapFactory.decodeResource(context.resources, resId, decodeOpts)
    }.getOrNull()

    private fun swapCoat(src: Bitmap, coat: CoatPalette): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        val mBase = CoatPalette.MINT.base
        val mShade = CoatPalette.MINT.shade
        val mDeep = CoatPalette.MINT.deep
        val mHi = CoatPalette.MINT.highlight
        for (i in pixels.indices) {
            when (pixels[i]) {
                mBase -> pixels[i] = coat.base
                mShade -> pixels[i] = coat.shade
                mDeep -> pixels[i] = coat.deep
                mHi -> pixels[i] = coat.highlight
            }
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }
}
