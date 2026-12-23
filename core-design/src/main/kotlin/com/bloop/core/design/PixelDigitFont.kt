package com.bloop.core.design

import android.graphics.Canvas
import android.graphics.Paint

/**
 * Zero-KB crisp 3x5 / 4x5 dot-matrix pixel font drawn directly on Canvas.
 * Keeps retro Leaf-style countdowns (e.g. "23:31") razor-sharp at any DPI without external fonts.
 */
object PixelDigitFont {
    private val GLYPHS: Map<Char, Array<String>> = mapOf(
        '0' to arrayOf("111", "101", "101", "101", "111"),
        '1' to arrayOf("010", "110", "010", "010", "111"),
        '2' to arrayOf("111", "001", "111", "100", "111"),
        '3' to arrayOf("111", "001", "111", "001", "111"),
        '4' to arrayOf("101", "101", "111", "001", "001"),
        '5' to arrayOf("111", "100", "111", "001", "111"),
        '6' to arrayOf("111", "100", "111", "101", "111"),
        '7' to arrayOf("111", "001", "001", "010", "010"),
        '8' to arrayOf("111", "101", "111", "101", "111"),
        '9' to arrayOf("111", "101", "111", "001", "111"),
        ':' to arrayOf("0", "1", "0", "1", "0"),
        '.' to arrayOf("0", "0", "0", "0", "1"),
        '-' to arrayOf("000", "000", "111", "000", "000"),
        '%' to arrayOf("101", "001", "010", "100", "101"),
        ' ' to arrayOf("00", "00", "00", "00", "00")
    )

    fun measureWidth(text: String, pixelSize: Float, gap: Float = pixelSize * 1f): Float {
        var total = 0f
        for (i in text.indices) {
            val g = GLYPHS[text[i]] ?: continue
            total += g[0].length * pixelSize
            if (i != text.lastIndex) total += gap
        }
        return total
    }

    fun measureHeight(pixelSize: Float): Float = 5f * pixelSize

    /**
     * Draws [text] centered horizontally at [centerX] with top edge at [topY].
     * Caller owns and reuses [paint] (zero allocations per frame).
     */
    fun drawCentered(
        canvas: Canvas,
        text: String,
        centerX: Float,
        topY: Float,
        pixelSize: Float,
        paint: Paint
    ) {
        val gap = pixelSize
        val totalW = measureWidth(text, pixelSize, gap)
        var x = centerX - totalW * 0.5f
        for (ch in text) {
            val g = GLYPHS[ch] ?: continue
            for (row in g.indices) {
                val line = g[row]
                for (col in line.indices) {
                    if (line[col] == '1') {
                        val px = x + col * pixelSize
                        val py = topY + row * pixelSize
                        canvas.drawRect(px, py, px + pixelSize, py + pixelSize, paint)
                    }
                }
            }
            x += g[0].length * pixelSize + gap
        }
    }
}
