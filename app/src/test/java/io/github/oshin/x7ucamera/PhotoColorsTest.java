// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import static org.junit.Assert.*;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.Test;

public class PhotoColorsTest {
    private static final String PKG = "com.oplus.camera";
    private static final String REAR = "/com.oplus.camera_preferences_0";
    private static final List<String> TYPES = List.of("default", "original");
    private static final List<Integer> IDS = List.of(9, 10);
    private static final List<String> STREETS = StreetCatalog.ITEMS.stream().map(StreetCatalog.Item::type).toList();
    private static final List<Integer> NAMES = StreetCatalog.ITEMS.stream().map(StreetCatalog.Item::code).toList();

    private static StreetCatalog build(boolean street, boolean colors) {
        StreetCatalog base = street
                ? StreetCatalog.merge(TYPES, IDS, STREETS, NAMES, (item, id) -> id == item.code())
                : StreetCatalog.original(TYPES, IDS);
        return colors ? PhotoColors.append(base, color -> color.item().code()) : base;
    }

    @Test public void independentAndCombinedKeepOriginalAndStreetIndicesStable() {
        for (boolean street : List.of(false, true)) for (boolean colors : List.of(false, true)) {
            var catalog = build(street, colors);
            int offset = 2 + (street ? 7 : 0);
            assertEquals(offset + (colors ? 3 : 0), catalog.types().size());
            assertEquals(TYPES, catalog.types().subList(0, 2));
            assertEquals(IDS, catalog.titles().subList(0, 2));
            if (street) assertEquals(STREETS, catalog.types().subList(2, offset));
            for (var color : PhotoColors.COLORS) {
                var item = color.item();
                assertEquals(colors, catalog.added(item.type()));
                assertEquals(colors, catalog.intensity(item.intensity()));
                assertEquals(colors ? offset + item.code() - 71 : -1, catalog.types().indexOf(item.type()));
                if (colors) assertEquals(Integer.valueOf(item.code()), catalog.titles().get(offset + item.code() - 71));
            }
        }
    }

    @Test public void allResourceSubsetsAndRepeatedMerges() {
        for (int mask = 0; mask < 8; mask++) {
            final int flags = mask;
            var catalog = PhotoColors.append(build(true, false), c ->
                    (flags & (1 << (c.item().code() - 71))) == 0 ? 0 : c.item().code());
            assertEquals(7 + Integer.bitCount(mask), catalog.count());
            var complete = PhotoColors.append(catalog, c -> c.item().code());
            assertEquals(10, complete.count());
            assertSame(complete, PhotoColors.append(complete, c -> { throw new AssertionError(); }));
        }
    }

    @Test public void invalidGroupsNativeTypesAndDuplicateTitles() {
        assertNull(StreetCatalog.original(List.of("bad"), List.of(1)));
        assertNull(StreetCatalog.original(TYPES, List.of(9)));
        assertNull(StreetCatalog.original(List.of("default", "default"), IDS));
        assertNull(StreetCatalog.original(TYPES, List.of(1, -2)));
        assertNull(PhotoColors.append(null, c -> 0));
        var red = PhotoColors.COLORS.get(0).item();
        var nativeRed = StreetCatalog.original(List.of("default", red.type()), List.of(72, 71));
        var result = PhotoColors.append(nativeRed, c -> c.item().code());
        assertEquals(List.of(72, 71, 73), result.titles());
        assertFalse(result.added(red.type()));
        assertFalse(result.intensity(red.intensity()));
        assertSame(nativeRed, PhotoColors.append(nativeRed, c -> 71));
    }

    @Test public void exactMaximumOrReturnUnmodifiedCatalog() {
        for (int count = 98; count <= 101; count++) {
            var types = new ArrayList<>(IntStream.range(0, count).mapToObj(String::valueOf).toList());
            types.set(0, "default");
            var base = StreetCatalog.original(types, IntStream.range(110, 110 + count).boxed().toList());
            var result = PhotoColors.append(base, c -> c.item().code());
            if (count == 98) assertEquals(101, result.types().size());
            else assertSame(base, result);
        }
    }

    @Test public void isolatedKeysCannotCaptureOtherModesOrAStaleIndex() {
        for (boolean street : List.of(false, true)) for (String scheme : List.of("mmkv", "sp")) {
            var catalog = build(street, true);
            var restored = build(street, false);
            for (var color : PhotoColors.COLORS) {
                var item = color.item();
                int index = catalog.types().indexOf(item.type());
                assertTrue(catalog.owns(scheme, PKG, REAR, StreetCatalog.INDEX, index, true));
                assertTrue(catalog.owns(scheme, PKG, REAR, StreetCatalog.REMOTE, index, true));
                assertTrue(catalog.owns(scheme, PKG, REAR, StreetCatalog.PREVIOUS, item.type(), true));
                assertTrue(catalog.owns(scheme, PKG, "/" + scheme, item.intensity(), 50, true));
                assertFalse(catalog.owns(scheme, PKG, REAR, StreetCatalog.INDEX, index, false));
                assertFalse(catalog.owns(scheme, PKG, REAR + "1", StreetCatalog.INDEX, index, true));
                assertFalse(catalog.owns(scheme, PKG, REAR, item.intensity() + "x", 50, true));
                assertFalse(restored.owns(scheme, PKG, REAR, StreetCatalog.INDEX, index, true));
                assertFalse(restored.owns(scheme, PKG, REAR, StreetCatalog.PREVIOUS, item.type(), true));
                assertFalse(restored.owns(scheme, PKG, REAR, item.intensity(), 50, true));
            }
        }
        assertNull(CameraOption.PHOTO_COLORS.nativeFlag());
        assertFalse(CameraOption.PHOTO_COLORS.bundled());
        assertEquals(StreetCatalog.KEYS, CameraSessionKeys.forOption(CameraOption.PHOTO_COLORS));
    }

    @Test public void missingLocalFilesDeclineAndOptionalOfflineFirmwareMatches() {
        String root = System.getProperty("phy110.fixture");
        for (var color : PhotoColors.COLORS) {
            assertFalse(color.matches(new File("missing-photo-luts")));
            if (root != null) {
                var dir = new File(root);
                assertTrue(color.matches(dir));
                var other = PhotoColors.COLORS.get((color.item().code() - 70) % 3);
                assertFalse(new PhotoColors.Color(color.item(), other.rgb(), color.ms()).matches(dir));
                assertFalse(new PhotoColors.Color(color.item(), color.rgb(), other.ms()).matches(dir));
            }
        }
    }
}
