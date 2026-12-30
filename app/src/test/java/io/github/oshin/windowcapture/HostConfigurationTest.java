// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import java.util.Map;
import java.util.Set;
import org.junit.Test;
import static org.junit.Assert.*;

public final class HostConfigurationTest {
    @Test public void sendsOnlyKnownWindowSettings() {
        var snapshot = HostConfiguration.windowSnapshot(Map.of(Config.CAPTURE, true,
                Config.COUNT, 2, Config.KEYBOARD_BLUR_PACKAGES, Set.of("org.example"),
                Config.KEYBOARD_BLUR_IDENTITIES, Set.of("org.example:10123"), Config.LOG, true, "other", 1));
        assertEquals(true, snapshot.get(Config.CAPTURE));
        assertEquals(2, snapshot.get(Config.COUNT));
        assertFalse(snapshot.containsKey(Config.KEYBOARD_BLUR_PACKAGES));
        assertFalse(snapshot.containsKey(Config.KEYBOARD_BLUR_IDENTITIES));
        assertFalse(snapshot.containsKey(Config.LOG));
        assertFalse(snapshot.containsKey("other"));
    }

    @Test public void absentFalseAndJsonNumbersAreNormalized() {
        assertEquals(0, HostConfiguration.changedWindowCount(Map.of(Config.RATIO, 1.31f),
                Map.of(Config.LAUNCHER, false, Config.RATIO, 1.31d)));
        assertEquals(0, HostConfiguration.changedWindowCount(Map.of(), Map.of(Config.COUNT, -1)));
        assertEquals(1, HostConfiguration.changedWindowCount(Map.of(), Map.of(Config.SHADOW_FOCUS, 0)));
    }

    @Test public void captureIsReportedSeparatelyFromWindowChanges() {
        var before = Map.of(Config.JUMP, true, Config.COUNT, 5, Config.CAPTURE, true);
        var after = Map.of(Config.COUNT, 2, Config.CAPTURE, false);
        assertEquals(2, HostConfiguration.changedWindowCount(before, after));
        assertEquals(2, HostConfiguration.changedWindowCount(after, before));
        assertEquals(0, HostConfiguration.changedWindowCount(Map.of(), Map.of(Config.CAPTURE, true)));
    }

    @Test public void unknownAndMultiFeatureHostsHaveNoSingleToggle() {
        assertEquals(Config.AIR_GESTURE, HostConfiguration.toggleKey("com.oplus.gesture"));
        assertEquals(Config.AIMEMORY_WECHAT_BILL, HostConfiguration.toggleKey("com.oplus.gleanerservice"));
        assertNull(HostConfiguration.toggleKey("android"));
        assertNull(HostConfiguration.toggleKey("other"));
    }

    @Test public void failedSwitchReadNeverBecomesAnOffSample() throws Exception {
        var adapter = new org.json.JSONObject().put("state", "ready").put("enabled", false);
        var report = new org.json.JSONObject().put("adapter", adapter);
        assertFalse(HostConfiguration.reportSwitch(report, HostConfiguration.readSwitch(null, Config.AIR_GESTURE)));
        assertFalse(adapter.has("enabled"));
        assertEquals("failed", report.getString("configurationRead"));
    }

    @Test public void unavailableHostsReportNoSwitchEvenWithASavedPreference() throws Exception {
        for (String state : new String[]{"loading", "failed", "unsupported"}) {
            var adapter = new org.json.JSONObject().put("state", state);
            var report = new org.json.JSONObject().put("adapter", adapter);
            assertFalse(HostConfiguration.reportSwitch(report, true));
            assertFalse(adapter.has("enabled"));
            assertFalse(report.has("configurationRead"));
        }
    }

    @Test public void readableOffAndOnAreBothRealSamples() throws Exception {
        for (boolean sample : new boolean[]{false, true}) {
            var adapter = new org.json.JSONObject().put("state", "ready");
            var report = new org.json.JSONObject().put("adapter", adapter);
            assertTrue(HostConfiguration.reportSwitch(report, sample));
            assertEquals(sample, adapter.getBoolean("enabled"));
            assertFalse(report.has("configurationRead"));
        }
    }
}
