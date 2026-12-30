// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class SettingsUpgradeTest {
    @Test public void upgradeKeepsTheExistingNamespaceAndIndependentKeys() {
        assertEquals("window_capture", Config.PREFS);
        var values = new HashMap<String,Object>();
        values.put("custom_ratio", 1.875f);
        values.put("edge_count", 3);
        values.put("window_count", 6);
        values.put("corner", 0);
        values.put("shadow_focus", 10);
        values.put("shadow_blur", 0);
        values.put("keyboard_blur_packages", Set.of("example.one"));
        values.put("keyboard_blur_launcher_uids", Set.of("example.one:10234"));
        values.put("keyboard_blur_radius", 170);
        for (String key : List.of("unlock_flexible", "unlock_split", "force_multi_mode", "jump",
                "notification", "launcher", "exclude_system", "hide_bottom", "hide_top", "remember",
                "foreground", "log", "capture", "air_gesture_entries", "aimemory_wechat_bill",
                "network_options", "sound_mss_apps", "keyboard_blur_enabled")) values.put(key, true);

        assertTrue(RetiredSettings.presentKeys(values.keySet()).isEmpty());
        assertEquals(17, Set.of(Config.WINDOW_KEYS).size());
        assertTrue(values.keySet().containsAll(List.of(Config.WINDOW_KEYS)));
        var running = HostConfiguration.windowSnapshot(values);
        assertEquals(1.875f, running.get(Config.RATIO));
        assertEquals(0, running.get(Config.CORNER));
        assertEquals(6, running.get(Config.COUNT));
        assertEquals(3, running.get(Config.EDGE_COUNT));
        assertEquals(0, HostConfiguration.changedWindowCount(values, running));

        for (String key : Config.WINDOW_KEYS) values.remove(key);
        assertEquals(Set.of(Config.LOG, Config.CAPTURE, Config.AIR_GESTURE, Config.AIMEMORY_WECHAT_BILL,
                Config.KEYBOARD_BLUR_ENABLED, Config.KEYBOARD_BLUR_PACKAGES, Config.KEYBOARD_BLUR_IDENTITIES,
                Config.KEYBOARD_BLUR_RADIUS, NetworkPolicy.KEY, SoundPolicy.KEY), values.keySet());
    }
}
