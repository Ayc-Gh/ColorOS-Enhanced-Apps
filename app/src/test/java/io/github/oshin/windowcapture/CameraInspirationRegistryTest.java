// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import com.oplus.ocs.camera.configure.ProtobufFeatureConfig.*;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

public class CameraInspirationRegistryTest {
    private static final String NAME = "com.oplus.camera.feature.ai_composition";
    private static final String KEY = "key_ai_composition";
    private static final List<String> POOL = List.of("common", "rear_main", "rear_wide", "rear_tele",
            "rear_sat", "rear_ultra_tele", "rear_unknown", "front_main", "other", NAME, KEY,
            "[on,off]", "off", "main_menu", "string", "main_menu,watch", "rear_main");
    private static final Feature ORIGINAL = new Feature(8, 8, 11, 12, 13, 14);
    private static final Feature NATIVE = new Feature(9, 10, 11, 12, 15, 14);
    private static final CameraTypeFeatureTable EMPTY = new CameraTypeFeatureTable(List.of(ORIGINAL));

    private static FeatureTable table(Map<Integer,CameraTypeFeatureTable> roles) {
        var mode = new ModeFeatureTable(roles);
        return new FeatureTable(POOL, new CameraFeatureTable(Map.of("photo_mode", mode,
                "master_video_mode", mode, "video_mode", mode)));
    }

    private static CameraInspirationRegistryPatch.Result apply(FeatureTable table) throws Exception {
        return CameraInspirationRegistryPatch.apply(table, CameraInspirationRegistryTest.class.getClassLoader());
    }

    private static ModeFeatureTable mode(FeatureTable table, String mode) {
        return table.getCameraFeatureTable().getModeFeatureTablesMap().get(mode);
    }

    private static CameraTypeFeatureTable type(Feature... features) {
        return new CameraTypeFeatureTable(List.of(features));
    }

    @Test public void onlyListedRearRolesInPhotoAndNothingElse() throws Exception {
        Map<Integer,CameraTypeFeatureTable> roles = new LinkedHashMap<>();
        for (int id = 0; id < 8; id++) roles.put(id, EMPTY);
        var original = table(roles);
        var result = apply(original);
        assertEquals(5, result.added());
        assertTrue(result.moduleOnly());
        var edited = (FeatureTable) result.table();
        assertSame(mode(original, "video_mode"), mode(edited, "video_mode"));
        assertSame(mode(original, "master_video_mode"), mode(edited, "master_video_mode"));
        assertEquals(POOL, edited.getStrPoolList());
        var types = mode(edited, "photo_mode").getCameraTypeFeatureTablesMap();
        assertEquals(roles.keySet(), types.keySet());
        for (int id : roles.keySet()) {
            var rows = types.get(id).getFeatureListList();
            if (id >= 1 && id <= 5) {
                assertEquals(List.of(ORIGINAL, new Feature(9, 10, 11, 12, 13, 14)), rows);
            } else assertSame(EMPTY, types.get(id));
        }
        assertEquals(roles, mode(original, "photo_mode").getCameraTypeFeatureTablesMap());
        assertSame(edited, apply(edited).table());
        assertEquals(5, apply(edited).existing());
    }

    @Test public void emptyNativePoolCanGrowWithoutChangingExistingIndices() throws Exception {
        var original = new FeatureTable(POOL.subList(0, 9), table(Map.of(4, EMPTY)).getCameraFeatureTable());
        var edited = (FeatureTable) apply(original).table();
        assertEquals(POOL.subList(0, 15), edited.getStrPoolList());
        assertEquals(9, original.getStrPoolList().size());
        assertSame(edited, apply(edited).table());
    }

    @Test public void noAdditionalRowsOrOverrideForAMissingCamera() throws Exception {
        var original = table(Map.of(6, EMPTY, 7, EMPTY));
        var result = apply(original);
        assertSame(original, result.table());
        assertFalse(result.usable());
    }

    @Test public void useActualRoleIndexAndRejectAmbiguousTables() throws Exception {
        var original = table(Map.of(16, EMPTY));
        var edited = (FeatureTable) apply(original).table();
        assertEquals(2, mode(edited, "photo_mode").getCameraTypeFeatureTablesMap()
                .get(16).getFeatureListList().size());
        assertThrows(IllegalStateException.class, () -> apply(table(Map.of(1, EMPTY, 16, EMPTY))));
    }

    @Test public void existingCommonRowNeverShadowed() throws Exception {
        var original = table(Map.of(0, type(NATIVE), 1, EMPTY, 4, EMPTY));
        var result = apply(original);
        assertSame(original, result.table());
        assertEquals(2, result.existing());
        assertFalse(result.moduleOnly());
        assertFalse(apply(table(Map.of(0, type(NATIVE), 1, type(NATIVE)))).usable());
    }

    @Test public void sameNameKeyOrInvalidContractNeverOverwritten() throws Exception {
        for (Feature f : List.of(new Feature(8,10,11,12,13,14), new Feature(9,8,11,12,13,14),
                new Feature(9,10,11,8,13,14), new Feature(9,10,11,12,8,14))) {
            var original = table(Map.of(4, type(f)));
            var result = apply(original);
            assertSame(original, result.table());
            assertEquals(1, result.conflicts());
            assertFalse(result.usable());
            assertFalse(apply(table(Map.of(0, type(f), 4, EMPTY))).usable());
        }
        assertFalse(apply(table(Map.of(4, type(NATIVE, NATIVE)))).usable());
    }

    @Test public void corruptedIndexAbortsBeforePublishingAnyChange() {
        var original = table(Map.of(1, EMPTY, 3, type(new Feature(8,999,11,12,13,14))));
        assertThrows(IndexOutOfBoundsException.class, () -> apply(original));
        assertSame(EMPTY, mode(original, "photo_mode").getCameraTypeFeatureTablesMap().get(1));
    }

    @Test public void photoAndLogUseOnePoolInEitherOrder() throws Exception {
        var src = table(Map.of(1, EMPTY, 4, EMPTY));
        var loader = getClass().getClassLoader();
        for (boolean logFirst : List.of(false, true)) {
            var edited = (FeatureTable) (logFirst
                    ? apply((FeatureTable) CameraLogRegistryPatch.apply(src, loader)).table()
                    : CameraLogRegistryPatch.apply(apply(src).table(), loader));
            assertSame(edited, CameraLogRegistryPatch.apply(edited, loader));
            assertSame(edited, apply(edited).table());
            for (int id : List.of(1,4)) {
                assertEquals(4, mode(edited, "master_video_mode").getCameraTypeFeatureTablesMap()
                        .get(id).getFeatureListList().size());
                assertEquals(2, mode(edited, "photo_mode").getCameraTypeFeatureTablesMap()
                        .get(id).getFeatureListList().size());
            }
        }
    }

    @Test public void globalSupportCannotBeAddedToMixedOwners() throws Exception {
        for (var existing : List.of(NATIVE, new Feature(8,10,11,12,13,14))) {
            var original = table(Map.of(4, EMPTY, 3, type(existing)));
            var outcome = apply(original);
            assertSame(original, outcome.table());
            assertFalse(outcome.moduleOnly());
            assertFalse(outcome.usable());
            assertEquals(0, outcome.added());
            assertTrue(outcome.conflicts() > 0);
        }
    }
}
