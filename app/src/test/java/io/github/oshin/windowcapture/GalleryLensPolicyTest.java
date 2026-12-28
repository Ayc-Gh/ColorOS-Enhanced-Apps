// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import static org.junit.Assert.*;
import org.junit.Test;

public class GalleryLensPolicyTest {
    @Test public void exactHostAndFirstApi() {
        String host = GalleryPolicy.HOST;
        assertTrue(GalleryLensPolicy.eligible("PHY110", host, host));
        assertFalse(GalleryLensPolicy.eligible("PHY110", host, host + ":memories"));
        assertFalse(GalleryLensPolicy.eligible("PHY110", "com.oplus.camera", host));
        assertFalse(GalleryLensPolicy.eligible("PHY110 ", host, host));
        assertFalse(GalleryLensPolicy.eligible(null, null, null));
        assertTrue(GalleryLensPolicy.supported(34, false));
        assertFalse(GalleryLensPolicy.supported(34, true));
        for (int api : new int[]{0, 33, 35, 36, 37})
            assertFalse(GalleryLensPolicy.supported(api, false));
        assertNotEquals(GalleryPolicy.KEY, GalleryLensPolicy.KEY);
        assertNotEquals(GalleryReversePolicy.KEY, GalleryLensPolicy.KEY);
    }

    @Test public void onlyKnownLocalizedCategories() {
        for (String category : new String[]{"wide", "ultra wide", "front", "back", "tele", "macro", "micro"})
            assertNotNull(GalleryLensPolicy.resource(category));
        for (String category : new String[]{null, "", " ", "none", "has_info", "unknown", "tele ", "TELE"})
            assertNull(GalleryLensPolicy.resource(category));
    }

    @Test public void preserveEveryOtherLayout() {
        for (int mask = 0; mask < 8; mask++)
            assertEquals(mask == 7, GalleryLensPolicy.show("PHY110", "PHY110", 0, 0,
                    (mask & 1) != 0, (mask & 2) != 0, (mask & 4) != 0, "长焦摄像头", "长焦摄像头"));
        for (String text : new String[]{null, "", "  ", "-", "长焦摄像头 "})
            assertFalse(GalleryLensPolicy.show("A", "A", 0, 0, true, true, true, "长焦摄像头", text));
        for (String model : new String[]{null, "", "  ", "-"})
            assertFalse(GalleryLensPolicy.show(model, model, 0, 0, true, true, true, "tele", "tele"));
        assertFalse(GalleryLensPolicy.show("A", "B", 0, 0, true, true, true, "tele", "tele"));
        assertFalse(GalleryLensPolicy.show("A", "A", 1001, 0, true, true, true, "tele", "tele"));
        assertFalse(GalleryLensPolicy.show("A", "A", 0, 1002, true, true, true, "tele", "tele"));
    }
}
