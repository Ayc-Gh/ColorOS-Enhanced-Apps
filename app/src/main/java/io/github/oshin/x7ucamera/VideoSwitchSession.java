// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** The settings screen and the recorder use different APIs for the same two strings. */
final class VideoSwitchSession {
    static final String LENS = "pref_video_lock_lens_key";
    static final String WB = "pref_video_lock_wb_key";
    private final Map<String,String> current = new ConcurrentHashMap<>();

    static CameraOption owner(String key) {
        if (LENS.equals(key)) return CameraOption.LOCK_LENS;
        if (WB.equals(key)) return CameraOption.LOCK_WB;
        return null;
    }

    void activate(CameraOption owner) {
        String key = switch (owner) {
            case LOCK_LENS -> LENS;
            case LOCK_WB -> WB;
            default -> throw new IllegalArgumentException("Unknown video switch");
        };
        // Exposing an option must never enable the actual recording effect.
        current.putIfAbsent(key, "off");
    }

    String read(String key) { return key == null ? null : current.get(key); }

    boolean update(String key, Object value) {
        if (key == null) return false;
        if (value == null) value = "off";
        if (!"on".equals(value) && !"off".equals(value)) return current.containsKey(key);
        return current.replace(key, (String) value) != null;
    }
}
