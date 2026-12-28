// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import static io.github.oshin.x7ucamera.HasselFramePolicy.*;
import static org.junit.Assert.*;
import org.junit.Test;

public final class HasselFramePolicyTest {
    private static final String S = "hassel_style_1";
    private static final String BRAND = "HASSELBLAD";

    @Test public void restrictsToOrdinaryStillPhotoStages() {
        for (String mode : new String[]{"common", "commonVideo", "professional", "highPixel",
                "portrait", "night", "xpan", "gr", "", null}) {
            for (int flags = 0; flags < 8; ++flags) {
                for (int stage = -2; stage <= 7; ++stage) {
                    boolean eligible = "common".equals(mode) && flags == 0
                            && (stage == -1 || stage == 3);
                    assertEquals(eligible, normal(mode, (flags & 1) != 0, (flags & 2) != 0,
                            (flags & 4) != 0, stage));
                }
            }
        }
    }

    private static Object[] layers(int bits) {
        Object[] result = new Object[6];
        for (int i = 0; i < result.length; i++) {
            if ((bits & (1 << i)) != 0) result[i] = new Object();
        }
        return result;
    }

    @Test public void onlyCameraPhotoCapture() {
        for (int n = 0; n < 64; n++) {
            assertEquals(n == 1, accepts(S, BRAND, (n & 1) != 0, (n & 2) != 0, (n & 4) != 0,
                    (n & 8) != 0, (n & 16) != 0, (n & 32) != 0));
        }
        for (String brand : new String[] {null, "", "GENERAL", "NONE", "LONELY_PLANET", "COLOR_WATERMARK"}) {
            assertFalse(accepts(S, brand, true, false, false, false, false, false));
        }
    }

    @Test public void exactBuiltInsOnly() {
        for (String style : new String[] {null, "", "hassel_style_0", "hassel_style_5",
                "hassel_style_10", "hassel_style_1 ", "hassel_style_xpan_1",
                "hassel_style_master_mode_1", "hassel_text_1", "realme_brand_imprint_inspirationPhoto_1"}) {
            assertFalse(accepts(style, BRAND, true, false, false, false, false, false));
            assertFalse(matches(style, style, SOLID, BLACK, "", false, layers(8)));
        }
    }

    @Test public void onlyDocumentedLayers() {
        for (int i = 1; i <= 4; i++) {
            String style = "hassel_style_" + i;
            assertTrue(accepts(style, BRAND, true, false, false, false, false, false));
            for (int mask = 0; mask < 64; mask++) {
                assertEquals(mask == (i == 4 ? 10 : 8),
                        matches(style, style, SOLID, BLACK, null, false, layers(mask)));
            }
        }
    }

    @Test public void mismatchedStyleSourceOrBackgroundIsUntouched() {
        Object[] bitmap = layers(8);
        assertTrue(matches(S, S, SOLID, "#1e1e1e", "", false, bitmap));
        for (String color : new String[] {null, "", "#FFFFFF", "#000000", "#EEEEEE", "#FF1E1E1E"}) {
            assertFalse(matches(S, S, SOLID, color, null, false, bitmap));
        }
        assertFalse(matches(S, "hassel_style_2", SOLID, BLACK, null, false, bitmap));
        assertFalse(matches(S, null, SOLID, BLACK, null, false, bitmap));
        assertFalse(matches(S, S, 1, BLACK, null, false, bitmap));
        assertFalse(matches(S, S, BLUR, BLACK, null, false, bitmap));
        assertFalse(matches(S, S, SOLID, BLACK, "texture", false, bitmap));
        assertFalse(matches(S, S, SOLID, BLACK, null, true, bitmap));
        assertFalse(matches(S, S, SOLID, BLACK, null, false, null));
        assertFalse(matches(S, S, SOLID, BLACK, null, false, new Object[5]));
        assertFalse(matches(S, S, SOLID, BLACK, null, false, new Object[7]));
    }
}
