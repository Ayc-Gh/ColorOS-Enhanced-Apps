// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture

import org.junit.Assert.*
import org.junit.Test

class KeyboardPaletteColorTest {
    @Test fun exactRgbAndCanonicalHexRetainLeadingZeroes() {
        val color = KeyboardPaletteColor(0x000a01)
        val hex = StringBuilder(7)
        assertEquals(0x000a01, color.rgb)
        color.writeHex(hex)
        assertEquals("#000A01", hex.toString())
        assertEquals(0x000a01, KeyboardPaletteColor.parseHex(hex))
        assertEquals(0xabcdef, KeyboardPaletteColor.parseHex("aBcDeF"))
        assertEquals(0, KeyboardPaletteColor.parseHex("#000000"))
        assertEquals(0xffffff, KeyboardPaletteColor.parseHex("ffffff"))
        color.select(0x0000ff)
        color.writeHex(hex)
        assertEquals("#0000FF", hex.toString())
    }

    @Test fun invalidInputNeverBecomesAPartialOrSignedColor() {
        for (text in listOf("", "#", "fff", "#fff", "#12345", "1234567", "#1234567", "80112233",
            "#80112233", " #112233", "112233 ", "+12345", "-12345", "##12345", "ABCDEF\n",
            "#ＦＦＡＡ１２", "0x1234", "GGFF00")) {
            assertNull(text, KeyboardPaletteColor.parseHex(text))
        }
    }

    @Test fun incompleteDraftCannotBeSavedAndCanRecoverViaAnyControl() {
        val color = KeyboardPaletteColor(0x012345)
        assertEquals(0x012345, color.selectedRgb())
        color.edit("#0ab")
        assertNull(color.selectedRgb())
        assertEquals(0x012345, color.rgb)
        color.edit("#012345")
        assertEquals(0x012345, color.selectedRgb())
        color.edit("#aa112233")
        assertNull(color.selectedRgb())
        color.select(0)
        assertEquals(0, color.selectedRgb())
        color.edit("")
        assertNull(color.selectedRgb())
        color.adjust(180f, 1f, 1f)
        assertEquals(0x00ffff, color.selectedRgb())
    }

    @Test fun hueStripMatchesEveryStopIncludingTheRightEnd() {
        val color = KeyboardPaletteColor(0)
        val hues = intArrayOf(0xff0000, 0xffff00, 0x00ff00, 0x00ffff, 0x0000ff, 0xff00ff, 0xff0000)
        for (i in hues.indices) {
            color.adjust(60f * i, 1f, 1f)
            assertEquals(hues[i], color.rgb)
            assertEquals(hues[i], color.hueRgb)
            assertEquals(60f * i, color.hue, 0f)
        }
        color.adjust(210f, .5f, .8f)
        assertEquals(0x6699cc, color.rgb)
        assertEquals(0x0080ff, color.hueRgb)
    }

    @Test fun clampedCornersAndAchromaticValuesKeepCursorState() {
        val color = KeyboardPaletteColor(0x0080ff)
        color.adjust(240f, 1.1f, -.4f)
        assertEquals(0, color.rgb)
        assertEquals(1f, color.saturation, 0f)
        color.adjust(color.hue, color.saturation, 1.2f)
        assertEquals(0x0000ff, color.rgb)
        color.adjust(120f, -.4f, 1f)
        assertEquals(0xffffff, color.rgb)
        color.select(0x777777)
        assertEquals(120f, color.hue, 0f)
        color.adjust(color.hue, 1f, color.value)
        assertEquals(0x007700, color.rgb)
        color.adjust(370f, 1f, 1f)
        assertEquals(360f, color.hue, 0f)
        color.adjust(-50f, 1f, 1f)
        assertEquals(0f, color.hue, 0f)
    }

    @Test fun sampledColorsRoundTripWithoutQuantizingHueOrSaturation() {
        val color = KeyboardPaletteColor(0)
        val hex = StringBuilder(7)
        for (r in 0..255 step 17) for (g in 0..255 step 17) for (b in 0..255) {
            val rgb = (r shl 16) or (g shl 8) or b
            color.select(rgb)
            assertEquals(rgb, color.rgb)
            color.writeHex(hex)
            assertEquals(rgb, KeyboardPaletteColor.parseHex(hex))
            color.adjust(color.hue, color.saturation, color.value)
            assertEquals(rgb, color.rgb)
        }
    }
}
