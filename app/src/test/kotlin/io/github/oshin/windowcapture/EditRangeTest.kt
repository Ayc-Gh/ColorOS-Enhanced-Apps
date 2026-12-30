// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture

import org.junit.Assert.*
import org.junit.Test

class EditRangeTest {
    @Test fun everySliderPositionRoundTripsWithoutDrift() {
        for (range in EditRange.entries) {
            assertEquals(range.min, range.value(0))
            assertEquals(range.max, range.value(range.stops))
            for (position in 0..range.stops) {
                val value = range.value(position)
                assertEquals(position, range.progress(value))
                assertEquals(value, range.parse(range.format(value)))
            }
        }
    }

    @Test fun invalidDraftsAreRejectedBeforeSaving() {
        EditRange.entries.forEach { range ->
            for (invalid in listOf("", "-", "NaN", "Infinity", "-1", "1e3", "5..1", "2147483648")) {
                assertNull(range.parse(invalid))
            }
        }
        assertNull(EditRange.COUNT.parse("11"))
        assertNull(EditRange.EDGE.parse("6"))
        assertNull(EditRange.CORNER.parse("2.5"))
        assertNull(EditRange.SHADOW.parse("301"))
        assertNull(EditRange.MINUTES.parse("0"))
        assertNull(EditRange.MINUTES.parse("1441"))
        assertNull(EditRange.LEVEL.parse("256"))
        assertEquals(151f, EditRange.RADIUS.parse("151"))
        assertEquals(20f, EditRange.RADIUS.parse("20"))
        assertNull(EditRange.RADIUS.parse("501"))
        assertNull(EditRange.RADIUS.parse("1.2"))
        assertNull(EditRange.OPACITY.parse("101"))
        assertNull(EditRange.HIGHLIGHT.parse("501"))
        assertNull(EditRange.KEY_SHADOW.parse("501"))
        assertNull(EditRange.RATIO.parse("0.249"))
        assertNull(EditRange.MULTIPLIER.parse("2.1"))
    }

    @Test fun precisionAndZeroArePreserved() {
        assertEquals(1.875f, EditRange.RATIO.parse(" 1.875 "))
        assertEquals(1.675f, EditRange.MULTIPLIER.parse("1,675"))
        assertEquals(0f, EditRange.LEVEL.parse("0"))
        assertEquals("0 px", EditRange.CORNER.display(0f))
        assertEquals("跟随系统", EditRange.CORNER.display(null))
        assertEquals("3 个", EditRange.COUNT.display(3f))
        assertEquals("1.6×", EditRange.MULTIPLIER.display(1.6f))
        assertEquals(150f, EditRange.RADIUS.parse("150"))
    }
}
