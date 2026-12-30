// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import java.util.LinkedHashMap;
import java.util.Map;
import android.content.SharedPreferences;
import org.json.JSONException;
import org.json.JSONObject;

/** Compare what the manager saved with the authenticated host's own view. */
public final class HostConfiguration {
    private HostConfiguration() {}

    public static Map<String, ?> managerValues() {
        try {
            var prefs = SettingsBridge.prefs;
            return prefs == null ? null : prefs.getAll();
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    // A diagnostics read has three states. Only a successful read can mean "off".
    static Boolean readSwitch(SharedPreferences prefs, String key) {
        try {
            return prefs == null ? null : prefs.getBoolean(key, false);
        } catch (RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    // The details callback must use the same sample for the header and the feature.
    static boolean reportSwitch(JSONObject report, Boolean sample) throws JSONException {
        var adapter = report.getJSONObject("adapter");
        adapter.remove("enabled");
        if (!"ready".equals(adapter.optString("state"))) return false;
        if (sample == null) {
            report.put("configurationRead", "failed");
            return false;
        }
        adapter.put("enabled", sample.booleanValue());
        return true;
    }

    // Never send the IME selection, identifiers, log preferences or unknown keys.
    static Map<String, Object> windowSnapshot(Map<String, ?> values) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (String key : Config.WINDOW_KEYS) {
            Object value = values.get(key);
            switch (key) {
                case Config.RATIO, Config.COUNT, Config.EDGE_COUNT, Config.CORNER,
                        Config.SHADOW_FOCUS, Config.SHADOW_BLUR -> {
                    if (value instanceof Number n && Double.isFinite(n.doubleValue())
                            && n.doubleValue() >= 0) {
                        // Remote preferences use floats, JSON decoders can return doubles.
                        if (key.equals(Config.RATIO)) result.put(key, n.floatValue());
                        else result.put(key, n.intValue());
                    }
                }
                default -> result.put(key, Boolean.TRUE.equals(value));
            }
        }
        result.put(Config.CAPTURE, Boolean.TRUE.equals(values.get(Config.CAPTURE)));
        return result;
    }

    public static int changedWindowCount(Map<String, ?> saved, Map<String, ?> active) {
        var left = windowSnapshot(saved);
        var right = windowSnapshot(active);
        int changed = 0;
        for (String key : Config.WINDOW_KEYS) {
            if (!java.util.Objects.equals(left.get(key), right.get(key))) changed++;
        }
        return changed;
    }

    public static String toggleKey(String host) {
        return switch (host) {
            case "com.oplus.gesture" -> Config.AIR_GESTURE;
            case "com.oplus.gleanerservice" -> Config.AIMEMORY_WECHAT_BILL;
            case "com.oplus.keyboard" -> Config.KEYBOARD_BLUR_ENABLED;
            case NetworkPolicy.HOST -> NetworkPolicy.KEY;
            default -> null;
        };
    }
}
