// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import static org.junit.Assert.*;

import android.content.SharedPreferences;
import io.github.oshin.windowcapture.Config;
import java.lang.reflect.Proxy;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;

public class CameraOptionTest {
    private final Map<String, Object> values = new HashMap<>();
    private final Set<String> reads = new HashSet<>();
    private final SharedPreferences prefs = (SharedPreferences) Proxy.newProxyInstance(
            CameraOptionTest.class.getClassLoader(), new Class<?>[]{SharedPreferences.class},
            (proxy, method, args) -> {
                assertEquals("getBoolean", method.getName());
                String key = (String) args[0];
                reads.add(key);
                return (Boolean) values.getOrDefault(key, args[1]);
            });

    @Test public void diagnosticReadsDoNotTurnFailuresIntoAnOffReport() {
        assertNull(CameraOption.masterForStatus(null));
        assertEquals(false, CameraOption.masterForStatus(prefs));
        values.put(Config.CAMERA_X7U_ENHANCEMENTS, "unavailable");
        Boolean missing = CameraOption.masterForStatus(prefs);
        assertNull(missing);
        reads.clear();
        for (CameraOption o : CameraOption.values()) {
            if (!o.bundled()) continue;
            assertNull(o.requestedForStatus(prefs, missing));
            assertEquals(false, o.requestedForStatus(prefs, false));
        }
        assertTrue(reads.isEmpty());
        values.put(Config.CAMERA_X7U_ENHANCEMENTS, true);
        values.put(CameraOption.FPS24.key(), 1);
        assertTrue(CameraOption.masterForStatus(prefs));
        assertNull(CameraOption.FPS24.requestedForStatus(prefs, true));
        assertFalse(CameraOption.FPS24.requested(prefs));
        assertTrue(CameraOption.OPEN_GATE.requestedForStatus(prefs, true));
    }

    @Test public void disconnectedServiceGivesUnknownStatusAndNoNewRequest() {
        SharedPreferences unavailable = (SharedPreferences) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{SharedPreferences.class},
                (proxy, method, args) -> { throw new IllegalStateException("disconnected"); });
        assertNull(CameraOption.masterForStatus(unavailable));
        for (CameraOption o : CameraOption.values()) {
            assertNull(o.requestedForStatus(unavailable, true));
            assertFalse(o.requested(unavailable));
            assertFalse(o.selected(unavailable));
        }
    }

    @Test public void stableUniqueKeysAndProtocolNames() {
        var keys = new HashSet<String>();
        var flags = new HashSet<String>();
        assertEquals(List.of("film", "night", "evPortrait", "evHighPixel", "evVideo", "center",
                        "timeLapse", "bitrate", "fps24", "openGate", "monitor", "lut", "presets", "gpu", "lockLens", "lockWb", "street", "rearPalm", "hasselBlur", "hasselXl", "photoColors", "videoColors", "directorPhotos", "directorVideo"),
                java.util.Arrays.stream(CameraOption.values()).map(CameraOption::id).toList());
        for (var option : CameraOption.values()) {
            assertTrue(keys.add(option.key()));
            assertTrue(option.key().matches("camera_x7u_[a-z0-9_]+"));
            assertNotEquals(Config.CAMERA_X7U_ENHANCEMENTS, option.key());
            assertFalse(option.title().isBlank());
            assertFalse(option.summary().isBlank());
            if (option.nativeFlag() != null) assertTrue(flags.add(option.nativeFlag()));
            if (option == CameraOption.GPU) assertSame(CameraOption.LUT, option.dependency());
            else assertNull(option.dependency());
        }
        assertEquals(11, flags.size());
    }

    @Test public void masterIsOptInAndReadsNoChildrenWhenOff() {
        var selection = CameraFeatures.Selection.read(prefs);
        assertFalse(selection.enabled());
        assertTrue(selection.options().isEmpty());
        assertEquals(Set.of("camera_x7u_enhancements", CameraOption.LOCK_LENS.key(), CameraOption.LOCK_WB.key(), CameraOption.STREET.key(), CameraOption.REAR_PALM.key(), CameraOption.HASSEL_BLUR.key(), CameraOption.HASSEL_XL.key(), CameraOption.PHOTO_COLORS.key(), CameraOption.VIDEO_COLORS.key(), CameraOption.DIRECTOR.key(), CameraOption.DIRECTOR_VIDEO.key()), reads);
        for (var option : CameraOption.values()) {
            assertFalse(option.requested(prefs));
            assertFalse(option.selected(null));
            assertFalse(option.requested(null));
        }
        assertTrue(values.isEmpty());
    }

    @Test public void oldEnabledMasterRetainsTheEntireBundleWithoutWritingPreferences() {
        values.put(Config.CAMERA_X7U_ENHANCEMENTS, true);
        var original = EnumSet.range(CameraOption.FILM, CameraOption.GPU);
        assertEquals(14, original.size());
        assertEquals(original, CameraFeatures.Selection.read(prefs).options());
        for (var option : CameraOption.values()) {
            assertEquals(original.contains(option), option.selected(prefs));
            assertEquals(original.contains(option), option.requested(prefs));
        }
        assertEquals(Map.of(Config.CAMERA_X7U_ENHANCEMENTS, true), values);
    }

    @Test public void masterTogglePreservesChildrenAndRunningSnapshot() {
        values.put(Config.CAMERA_X7U_ENHANCEMENTS, true);
        values.put(CameraOption.LUT.key(), false);
        var original = CameraFeatures.Selection.read(prefs);
        assertFalse(original.options().contains(CameraOption.LUT));
        assertTrue(original.options().contains(CameraOption.GPU));
        assertTrue(CameraOption.GPU.requested(prefs));
        values.put(Config.CAMERA_X7U_ENHANCEMENTS, false);
        assertTrue(CameraFeatures.Selection.read(prefs).options().isEmpty());
        assertFalse(CameraOption.GPU.requested(prefs));
        assertTrue(CameraOption.GPU.selected(prefs));
        assertFalse(CameraOption.LUT.selected(prefs));
        values.put(Config.CAMERA_X7U_ENHANCEMENTS, true);
        assertEquals(original, CameraFeatures.Selection.read(prefs));
        values.put(CameraOption.LUT.key(), true);
        assertFalse(original.requested().get("lut"));
        assertTrue(CameraOption.LUT.requested(prefs));
        assertThrows(UnsupportedOperationException.class, () -> original.options().clear());
        assertThrows(UnsupportedOperationException.class, () -> original.requested().clear());
    }

    @Test public void independentControlsNeverOptIntoOtherFeatures() {
        for (var item : EnumSet.of(CameraOption.LOCK_LENS, CameraOption.LOCK_WB, CameraOption.STREET, CameraOption.REAR_PALM, CameraOption.HASSEL_BLUR, CameraOption.HASSEL_XL, CameraOption.PHOTO_COLORS, CameraOption.VIDEO_COLORS, CameraOption.DIRECTOR, CameraOption.DIRECTOR_VIDEO)) {
            values.clear();
            values.put(item.key(), true);
            var selection = CameraFeatures.Selection.read(prefs);
            assertTrue(selection.enabled());
            assertEquals(Set.of(item), selection.options());
            assertTrue(item.requested(prefs));
            assertEquals(Map.of(item.key(), true), values);
            values.put(item.key(), "wrong-type");
            assertNull(item.requestedForStatus(prefs, false));
            assertTrue(CameraFeatures.Selection.read(prefs).options().isEmpty());
        }
    }

    @Test public void corruptMasterCannotMaskValidIndependentRequests() {
        values.put(Config.CAMERA_X7U_ENHANCEMENTS, "invalid");
        values.put(CameraOption.NIGHT.key(), true);
        values.put(CameraOption.LOCK_WB.key(), true);
        values.put(CameraOption.STREET.key(), true);
        var selection = CameraFeatures.Selection.read(prefs);
        assertEquals(Set.of(CameraOption.LOCK_WB, CameraOption.STREET), selection.options());
        assertTrue(selection.enabled());
        assertNull(CameraOption.masterForStatus(prefs));
        assertTrue(CameraFeatures.Selection.read(null).options().isEmpty());
    }

    @Test public void masterControlsOnlyLegacyFeaturesInAllCombinations() {
        var independent = List.of(CameraOption.LOCK_LENS, CameraOption.LOCK_WB, CameraOption.STREET, CameraOption.REAR_PALM, CameraOption.HASSEL_BLUR, CameraOption.HASSEL_XL, CameraOption.PHOTO_COLORS, CameraOption.VIDEO_COLORS, CameraOption.DIRECTOR, CameraOption.DIRECTOR_VIDEO);
        int masterMask = 1 << independent.size();
        for (int mask = 0; mask < (masterMask << 1); mask++) {
            values.clear();
            boolean legacy = (mask & masterMask) != 0;
            values.put(Config.CAMERA_X7U_ENHANCEMENTS, legacy);
            var expected = legacy ? EnumSet.range(CameraOption.FILM, CameraOption.GPU)
                    : EnumSet.noneOf(CameraOption.class);
            for (int i = 0; i < independent.size(); i++) if ((mask & (1 << i)) != 0) {
                values.put(independent.get(i).key(), true);
                expected.add(independent.get(i));
            }
            assertEquals(expected, CameraFeatures.Selection.read(prefs).options());
        }
    }

    @Test public void malformedChildFailsClosedWithoutDisablingOtherChildren() {
        values.put(Config.CAMERA_X7U_ENHANCEMENTS, true);
        values.put(CameraOption.CENTER.key(), "true");
        var expected = EnumSet.range(CameraOption.FILM, CameraOption.GPU);
        expected.remove(CameraOption.CENTER);
        assertEquals(expected, CameraFeatures.Selection.read(prefs).options());
        assertFalse(CameraOption.CENTER.selected(prefs));
        assertFalse(CameraOption.CENTER.requested(prefs));
        assertTrue(CameraOption.EV_VIDEO.requested(prefs));
    }
}
