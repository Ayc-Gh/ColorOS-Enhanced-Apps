// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiConsumer;

/** Per-process discovery. Only dependencies that guard the same native state are shared. */
final class CameraFeatures {
    @FunctionalInterface interface Install { void run() throws Exception; }

    private final Map<String, String> results = new LinkedHashMap<>();
    private final BiConsumer<String, Throwable> failure;

    CameraFeatures(BiConsumer<String, Throwable> failure) {
        this.failure = failure;
    }

    boolean install(String key, Install action, String... dependencies) {
        for (String dependency : dependencies) {
            if (!"ready".equals(results.get(dependency))) {
                results.put(key, "requires:" + dependency);
                return false;
            }
        }
        try {
            action.run();
            results.put(key, "ready");
            return true;
        } catch (Exception | LinkageError error) {
            results.put(key, "unavailable");
            failure.accept(key, error);
            return false;
        }
    }

    Map<String, String> snapshot() { return Map.copyOf(results); }

    String state() {
        if (!results.containsValue("ready")) return "failed";
        return results.values().stream().allMatch("ready"::equals) ? "ready" : "partial";
    }
}
