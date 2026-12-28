// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import static org.junit.Assert.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class GalleryFramePolicyTest {
    private enum Item { WHITE, BLACK, BLUR, ABSORB, UNKNOWN }
    private static final String BASE = "realme_brand_imprint_inspirationPhoto_";
    private static final GalleryFramePolicy.Palette P = new GalleryFramePolicy.Palette(
            Item.WHITE, Item.BLACK, Item.BLUR, Item.ABSORB);

    @Test public void exactModelPackageAndVersion() {
        String g = GalleryPolicy.HOST;
        assertTrue(GalleryFramePolicy.eligible("PHY110", g, g));
        assertFalse(GalleryFramePolicy.eligible("PHY110 ", g, g));
        assertFalse(GalleryFramePolicy.eligible("PHY110", "com.oplus.camera", g));
        assertFalse(GalleryFramePolicy.eligible("PHY110", g, g + ":editor"));
        assertFalse(GalleryFramePolicy.eligible(null, null, null));
        assertTrue(GalleryFramePolicy.supported("17.31.14", 17031014));
        assertFalse(GalleryFramePolicy.supported("17.31.15", 17031014));
        assertFalse(GalleryFramePolicy.supported("17.31.14", 17031015));
        assertFalse(GalleryFramePolicy.supported(null, 17031014));
    }

    @Test public void onlyThreeExactTemplates() {
        for (String id : Arrays.asList(null, "", "hassel_style_1", "lumo", " " + BASE + "1",
                BASE, BASE + "0", BASE + "01", BASE + "4", BASE + "1.json", BASE + "1 "))
            assertFalse(GalleryFramePolicy.template(id));
        for (int i = 1; i <= 3; i++) assertTrue(GalleryFramePolicy.template(BASE + i));
        assertFalse(GalleryFramePolicy.template(new StringBuilder(BASE + "2")));
    }

    @Test public void identityOrderAndScope() {
        List<Item> original = List.of(Item.WHITE, Item.BLACK, Item.BLUR);
        List<Item> expected = List.of(Item.WHITE, Item.BLACK, Item.BLUR, Item.ABSORB);
        for (int i = 0; i <= 4; ++i) for (Item chosen : Item.values()) {
            for (Item x : Item.values()) for (Item y : Item.values()) for (Item z : Item.values()) {
                List<Item> choices = List.of(x, y, z);
                List<Item> owned = new ArrayList<>(choices);
                List<?> copy = P.extend(BASE + i, chosen, owned);
                if (i >= 1 && i <= 3 && original.equals(choices) && chosen != Item.UNKNOWN) {
                    assertEquals(expected, copy);
                    assertNotSame(owned, copy);
                    assertNull(P.extend(BASE + i, chosen, copy));
                } else assertNull(copy);
                assertEquals(choices, owned);
            }
        }
    }

    @Test public void unknownOrNativePalettesRemainUntouched() {
        List<Item> three = List.of(Item.WHITE, Item.BLACK, Item.BLUR);
        assertNull(P.extend(BASE + "1", Item.WHITE, null));
        assertNull(P.extend(BASE + "1", Item.WHITE, List.of()));
        assertNull(P.extend(BASE + "1", Item.WHITE, three.subList(0, 2)));
        assertNull(P.extend(BASE + "1", Item.WHITE, List.of("WHITE", "BLACK", "BLUR")));
        assertNull(P.extend(BASE + "1", Item.WHITE, Arrays.asList(Item.WHITE, null, Item.BLUR)));
        assertNull(P.extend(BASE + "1", null, three));
        assertNull(P.extend(BASE + "1", "WHITE", three));
    }

    @Test public void rejectDuplicateAndMissingEntries() {
        assertThrows(IllegalArgumentException.class, () -> new GalleryFramePolicy.Palette(
                Item.WHITE, Item.BLACK, Item.BLUR, Item.WHITE));
        assertThrows(IllegalArgumentException.class, () -> new GalleryFramePolicy.Palette(
                Item.WHITE, Item.BLACK, null, Item.ABSORB));
    }
}
