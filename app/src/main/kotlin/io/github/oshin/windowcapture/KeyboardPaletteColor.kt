// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture

import kotlin.math.abs
import kotlin.math.roundToInt

/** Keep the exact input bytes. Only a gesture or a slider action converts HSV back to RGB. */
internal class KeyboardPaletteColor(initialRgb: Int) {
    var rgb = 0
        private set
    var hue = 0f
        private set
    var saturation = 0f
        private set
    var value = 0f
        private set
    val hueRgb get() = fromHsv(hue, 1f, 1f)
    var valid = true
        private set

    init { select(initialRgb) }

    fun selectedRgb(): Int? = if (valid) rgb else null

    fun edit(text: CharSequence) {
        val parsed = parseHex(text)
        if (parsed == null) valid = false else select(parsed)
    }

    fun select(color: Int) {
        require(color in 0..0xffffff)
        valid = true
        rgb = color
        val r = color shr 16
        val g = (color shr 8) and 255
        val b = color and 255
        val high = maxOf(r, g, b)
        val delta = (high - minOf(r, g, b)).toFloat()
        value = high / 255f
        saturation = if (high == 0) 0f else delta / high
        if (delta == 0f) return // Greys have no hue. Keep the user's last hue.
        hue = 60f * when (high) {
            r -> (g - b) / delta + if (g < b) 6f else 0f
            g -> (b - r) / delta + 2f
            else -> (r - g) / delta + 4f
        }
    }

    // Retain both ends of the hue strip and the horizontal position even at zero value.
    fun adjust(h: Float, s: Float, v: Float) {
        valid = true
        hue = h.coerceIn(0f, 360f)
        saturation = s.coerceIn(0f, 1f)
        value = v.coerceIn(0f, 1f)
        rgb = fromHsv(hue, saturation, value)
    }

    private fun fromHsv(h: Float, s: Float, v: Float): Int {
        val sector = h / 60f
        val high = v * 255f
        val chroma = high * s
        val top = high.roundToInt()
        val low = (high - chroma).roundToInt()
        val mid = (high - chroma * abs(sector % 2f - 1f)).roundToInt()
        return when (sector.toInt()) {
            0 -> pack(top, mid, low)
            1 -> pack(mid, top, low)
            2 -> pack(low, top, mid)
            3 -> pack(low, mid, top)
            4 -> pack(mid, low, top)
            5 -> pack(top, low, mid)
            else -> pack(top, low, low) // 360°
        }
    }

    private fun pack(r: Int, g: Int, b: Int) = (r shl 16) or (g shl 8) or b

    fun writeHex(out: StringBuilder) {
        out.setLength(0)
        out.append('#')
        for (shift in 20 downTo 0 step 4) out.append("0123456789ABCDEF"[(rgb shr shift) and 15])
    }

    companion object {
        fun parseHex(text: CharSequence): Int? {
            val start = if (text.length == 7 && text[0] == '#') 1 else 0
            if (text.length - start != 6) return null
            var rgb = 0
            for (i in start until text.length) {
                val digit = when (val c = text[i]) {
                    in '0'..'9' -> c - '0'
                    in 'A'..'F' -> c - 'A' + 10
                    in 'a'..'f' -> c - 'a' + 10
                    else -> return null
                }
                rgb = (rgb shl 4) or digit
            }
            return rgb
        }
    }
}
