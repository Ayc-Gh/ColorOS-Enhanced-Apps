// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import static io.github.oshin.x7ucamera.StreetCatalog.*;
import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

public class StreetCatalogTest {
    private static final List<String> PHOTO = List.of("default", "original");
    private static final List<Integer> TITLES = List.of(10, 11);
    private static final List<String> STREET = ITEMS.stream().map(Item::type).toList();
    private static final List<Integer> IDS = ITEMS.stream().map(Item::code).toList();
    private static final Assets VALID = (item, id) -> id == item.code();
    private static final String PACKAGE = "com.oplus.camera";
    private static final String REAR = "/com.oplus.camera_preferences_0";
    private static final String GLOBAL = "/com.oplus.camera_preferences";
    private static StreetCatalog all() { return merge(PHOTO, TITLES, STREET, IDS, VALID); }

    @Test public void useStockPairsEvenWhenOemGroupIsReordered() {
        var street = new ArrayList<>(STREET);
        var labels = new ArrayList<>(IDS);
        Collections.reverse(street);
        Collections.reverse(labels);
        var value = merge(PHOTO, TITLES, street, labels, VALID);
        assertEquals(7, value.count());
        assertEquals(PHOTO, value.types().subList(0, 2));
        assertEquals(TITLES, value.titles().subList(0, 2));
        assertEquals(STREET, value.types().subList(2, 9));
        assertEquals(IDS, value.titles().subList(2, 9));
        assertEquals(Integer.valueOf(87), labels.get(0));
        assertEquals("DL_D_G4.cube.rgb.bin", street.get(0));
        labels.clear();
        assertEquals(9, value.titles().size());
        assertThrows(UnsupportedOperationException.class, () -> value.types().add("extra"));
    }

    @Test public void everySubsetHasPairedRowsAtTheActualAppendIndices() {
        for (int i = 0; i < 128; i++) {
            int mask = i;
            var result = merge(PHOTO, TITLES, STREET, IDS, (item, id) -> (mask & (1 << (id - 81))) != 0);
            assertEquals(Integer.bitCount(mask), result.count());
            assertEquals(result.types().size(), result.titles().size());
            for (int j = 0; j < ITEMS.size(); j++) {
                var item = ITEMS.get(j);
                boolean selected = (mask & (1 << j)) != 0;
                assertEquals(selected, result.added(item.type()));
                assertEquals(selected, result.owns("sp", PACKAGE, "/sp", item.intensity(), 86, true));
                if (selected) assertEquals(item.code(), (int) result.titles().get(result.types().indexOf(item.type())));
            }
            var again = merge(result.types(), result.titles(), STREET, IDS, (item, id) -> true);
            assertEquals(7 - Integer.bitCount(mask), again.count());
        }
    }

    @Test public void mismatchesDuplicatesAndCorruptTablesDoNotEscape() {
        assertNull(merge(List.of(), List.of(), STREET, IDS, VALID));
        assertNull(merge(PHOTO, List.of(10), STREET, IDS, VALID));
        assertNull(merge(List.of("not-default", "a"), TITLES, STREET, IDS, VALID));
        assertNull(merge(PHOTO, List.of(10, 0), STREET, IDS, VALID));
        assertNull(merge(PHOTO, TITLES, List.of("a", "a"), List.of(10, 11), VALID));
        assertNull(merge(PHOTO, TITLES, STREET, List.of(1), VALID));
        assertNull(merge(PHOTO, TITLES, List.of(123), List.of(10), VALID));
        assertNull(merge(PHOTO, TITLES, STREET, null, VALID));
        var reordered = new ArrayList<>(IDS);
        Collections.swap(reordered, 1, 4);
        var catalog = merge(PHOTO, TITLES, STREET, reordered, VALID);
        assertEquals(5, catalog.count());
        assertFalse(catalog.added(STREET.get(1)));
        assertFalse(catalog.added(STREET.get(4)));
        assertEquals(5, merge(List.of("default", STREET.get(0)), List.of(82, 11), STREET, IDS, VALID).count());
        assertEquals(0, merge(all().types(), all().titles(), STREET, IDS, VALID).count());
    }

    @Test public void neverExceedSdkMaximumIndex() {
        List<String> types = new ArrayList<>(PHOTO);
        List<Integer> names = new ArrayList<>(TITLES);
        while (types.size() < 94) {
            names.add(1000 + types.size());
            types.add("item-" + types.size());
        }
        assertEquals(101, merge(types, names, STREET, IDS, VALID).types().size());
        types.add("excess");
        names.add(4096);
        assertNull(merge(types, names, STREET, IDS, VALID));
    }

    @Test public void intensityUsesDerivedDataKeyStoreAndOnlyIssuedRearKeys() {
        var s = all();
        var key = ITEMS.get(1).intensity();
        assertTrue(s.owns("mmkv", PACKAGE, "/mmkv", key, 90, true));
        assertTrue(s.owns("sp", PACKAGE, "/sp", key, 0, true));
        assertFalse(s.owns("sp", PACKAGE, "/mmkv", key, 55, true));
        assertFalse(s.owns("mmkv", PACKAGE, "/sp", key, 70, true));
        assertFalse(s.owns("mmkv", PACKAGE, "/mmkv", key, 100, false));
        assertFalse(s.owns("sp", PACKAGE, "/sp", key.replace("common", "street"), 70, true));
        assertFalse(s.owns("mmkv", PACKAGE, "/mmkv", key.replace("rear", "front"), 45, true));
        assertFalse(s.owns("mmkv", PACKAGE, "/mmkv", key, "90", true));
        for (var k : KEYS) assertFalse(s.owns("mmkv", PACKAGE, "/mmkv", k, 3, true));
    }

    @Test public void shadowOnlyScopedRearValues() {
        var s = all();
        assertTrue(s.owns("mmkv", PACKAGE, REAR, INDEX, 8, true));
        assertFalse(s.owns("sp", PACKAGE, REAR, INDEX, 8, false));
        assertTrue(s.owns("sp", PACKAGE, REAR, INDEX, 1, true));
        assertTrue(s.owns("mmkv", PACKAGE, REAR, REMOTE, 2, true));
        assertFalse(s.owns("mmkv", PACKAGE, GLOBAL, REMOTE, 2, true));
        assertFalse(s.owns("mmkv", PACKAGE, REAR, REMOTE, 2, false));
        assertTrue(s.owns("sp", PACKAGE, REAR, PREVIOUS, STREET.get(3), true));
        for (var path : List.of("/", GLOBAL + "_1", GLOBAL + "_from_other_app", GLOBAL + "_00", GLOBAL + "/0"))
            assertFalse(s.owns("mmkv", PACKAGE, path, INDEX, 8, true));
        assertFalse(s.owns("mmkv", PACKAGE, GLOBAL, INDEX, 8, true));
        assertFalse(s.owns("mmkv", PACKAGE, REAR, INDEX, 1, false));
        assertFalse(s.owns("mmkv", PACKAGE, REAR, INDEX, -1, true));
        assertFalse(s.owns("mmkv", PACKAGE, REAR, INDEX, 9, true));
        assertFalse(s.owns("mmkv", PACKAGE, REAR, INDEX, "2", true));
        assertFalse(s.owns("mmkv", PACKAGE, REAR, PREVIOUS, "default", true));
        assertFalse(s.owns("mmkv", PACKAGE, REAR, "key_street_filter_index", 2, true));
        assertFalse(s.owns("content", PACKAGE, REAR, INDEX, 2, true));
        assertFalse(s.owns("mmkv", "other", REAR, INDEX, 2, true));
        assertFalse(s.owns("mmkv", PACKAGE, REAR, null, null, true));
        assertFalse(s.owns("sp", PACKAGE, REAR, ITEMS.get(0).intensity() + "_front", 100, true));
    }
}
