// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import static io.github.oshin.x7ucamera.CameraOption.*;
import static org.junit.Assert.*;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import org.junit.Test;

/** Tests exercise the same scheduler used by the camera process, without host hooks. */
public class CameraFeaturePlanTest {
    private static final Set<CameraOption> NATIVE = EnumSet.of(NIGHT, MONITOR, TIME_LAPSE,
            BITRATE, EV_VIDEO, EV_PORTRAIT, EV_HIGH_PIXEL, CENTER, FPS24, LOCK_LENS, LOCK_WB);
    private static final Set<CameraOption> STORAGE = EnumSet.complementOf(EnumSet.of(FILM, NIGHT, GPU, REAR_PALM, HASSEL_BLUR, HASSEL_XL));

    private static final class RecordingInstaller implements CameraFeatures.Installer {
        final Set<String> calls = new HashSet<>();
        final Set<String> released = new HashSet<>();
        final Set<String> failures = new HashSet<>();
        final Set<String> missing;

        RecordingInstaller(String... missing) { this.missing = Set.of(missing); }

        private void invoke(String id) throws NoSuchMethodException {
            assertTrue("Repeated install " + id, calls.add(id));
            if (missing.contains(id)) throw new NoSuchMethodException();
        }

        @Override public void storage() throws Exception { invoke("storage"); }
        @Override public void nativeConfig() throws Exception { invoke("native"); }
        @Override public void preview() throws Exception { invoke("preview"); }
        @Override public void option(CameraOption option) throws Exception { invoke(option.id()); }
        @Override public void release(String key) {
            assertTrue(calls.contains(key));
            assertTrue(released.add(key));
        }

        CameraFeatures.Report start(boolean master, Set<CameraOption> options) {
            var features = new CameraFeatures((key, error) -> failures.add(key));
            var report = features.install(new CameraFeatures.Selection(master, options), this);
            assertEquals(missing, failures);
            return report;
        }
    }

    @Test public void allSelectionCombinationsInstallOnlyRequiredInterfaces() {
        var options = CameraOption.values();
        for (int mask = 0; mask < (1 << options.length); mask++) {
            var selected = EnumSet.noneOf(CameraOption.class);
            for (int i = 0; i < options.length; i++) {
                if ((mask & (1 << i)) != 0) selected.add(options[i]);
            }
            var installer = new RecordingInstaller();
            var report = installer.start(true, selected);
            var expected = new HashSet<String>();
            boolean missingLut = selected.contains(GPU) && !selected.contains(LUT);
            for (var option : options) {
                boolean requested = selected.contains(option);
                assertEquals(requested, report.requested().get(option.id()));
                String value = report.features().get(option.id());
                if (!requested) assertEquals("off", value);
                else if (option == GPU && missingLut) assertEquals("requires:lut", value);
                else {
                    assertEquals("ready", value);
                    expected.add(option.id());
                    if (NATIVE.contains(option)) expected.add("native");
                    if (STORAGE.contains(option)) expected.add("storage");
                    if (option == LUT || option == PRESETS) expected.add("preview");
                }
            }
            assertEquals(expected, installer.calls);
            assertTrue(installer.released.isEmpty());
            String expectedState = selected.isEmpty() ? "empty"
                    : !missingLut ? "ready" : selected.size() == 1 ? "failed" : "partial";
            assertEquals(expectedState, report.state());
        }
    }

    @Test public void disabledMasterPreventsAllProbesAndReportsNoEffectiveRequest() {
        var installer = new RecordingInstaller();
        var report = installer.start(false, EnumSet.allOf(CameraOption.class));
        assertTrue(installer.calls.isEmpty());
        assertFalse(report.enabled());
        assertEquals("off", report.state());
        assertFalse(report.requested().containsValue(true));
        assertTrue(report.features().values().stream().allMatch("off"::equals));
        assertThrows(UnsupportedOperationException.class, () -> report.features().clear());
    }

    @Test public void lostStorageLeavesNightAndFilmAlone() {
        var installer = new RecordingInstaller("storage");
        var report = installer.start(true, EnumSet.allOf(CameraOption.class));
        assertEquals("partial", report.state());
        assertEquals(Set.of("storage", "film", "native", "night", "rearPalm", "hasselBlur", "hasselXl"), installer.calls);
        assertEquals("unavailable", report.features().get("storage"));
        for (var option : STORAGE) assertEquals("requires:storage", report.features().get(option.id()));
        assertEquals("requires:lut", report.features().get("gpu"));
    }

    @Test public void missingBooleanInterfaceDoesNotBlockIndependentVideoAndFilm() {
        var installer = new RecordingInstaller("native");
        var report = installer.start(true, EnumSet.allOf(CameraOption.class));
        for (var option : NATIVE) assertEquals("requires:native", report.features().get(option.id()));
        for (var option : EnumSet.of(FILM, OPEN_GATE, LUT, GPU, PRESETS)) {
            assertEquals("ready", report.features().get(option.id()));
        }
    }

    @Test public void failedPickerCannotSuppressPresetsOrOpenGate() {
        var installer = new RecordingInstaller("lut");
        var report = installer.start(true, EnumSet.of(LUT, GPU, PRESETS, OPEN_GATE));
        assertEquals("partial", report.state());
        assertEquals("unavailable", report.features().get("lut"));
        assertEquals("requires:lut", report.features().get("gpu"));
        assertEquals("ready", report.features().get("presets"));
        assertEquals("ready", report.features().get("openGate"));
        assertFalse(installer.calls.contains("gpu"));
    }

    @Test public void failedPreviewDoesNotAffectWaveformOrEv() {
        var installer = new RecordingInstaller("preview");
        var report = installer.start(true, EnumSet.of(LUT, PRESETS, GPU, MONITOR, EV_VIDEO));
        assertEquals("requires:preview", report.features().get("lut"));
        assertEquals("requires:preview", report.features().get("presets"));
        assertEquals("requires:lut", report.features().get("gpu"));
        assertEquals("ready", report.features().get("monitor"));
        assertEquals("ready", report.features().get("evVideo"));
    }

    @Test public void helperSuccessAloneNeverReportsPartialOrReady() {
        var installer = new RecordingInstaller("fps24", "center");
        var report = installer.start(true, EnumSet.of(FPS24, CENTER));
        assertTrue(installer.calls.containsAll(Set.of("native", "storage")));
        assertEquals(Set.of("native", "storage"), installer.released);
        assertEquals("failed", report.state());
    }

    @Test public void unusedPreviewIsReleasedButCenterKeepsStorage() {
        var installer = new RecordingInstaller("lut", "presets");
        var report = installer.start(true, EnumSet.of(LUT, PRESETS, CENTER));
        assertEquals(Set.of("preview"), installer.released);
        assertEquals("off", report.features().get("preview"));
        assertEquals("ready", report.features().get("storage"));
        assertEquals("ready", report.features().get("center"));
    }

    @Test public void everyLeafFailureIsLocalExceptForExplicitDependents() {
        for (var missing : CameraOption.values()) {
            var installer = new RecordingInstaller(missing.id());
            var report = installer.start(true, EnumSet.allOf(CameraOption.class));
            assertEquals("partial", report.state());
            for (var option : CameraOption.values()) {
                String expected = option == missing ? "unavailable"
                        : option == GPU && missing == LUT ? "requires:lut" : "ready";
                assertEquals(expected, report.features().get(option.id()));
            }
        }
    }
}
