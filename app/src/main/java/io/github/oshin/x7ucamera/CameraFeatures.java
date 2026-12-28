// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import android.content.SharedPreferences;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

/** Per-process discovery. Only dependencies that guard the same native state are shared. */
final class CameraFeatures {
    @FunctionalInterface interface Install { void run() throws Exception; }
    interface Installer {
        void storage() throws Exception;
        void nativeConfig() throws Exception;
        void preview() throws Exception;
        void option(CameraOption option) throws Exception;
        void release(String support);
    }

    record Selection(boolean enabled, Set<CameraOption> options) {
        Selection {
            options = enabled ? Set.copyOf(options) : Set.of();
        }

        static Selection read(SharedPreferences prefs) {
            boolean enabled = Boolean.TRUE.equals(CameraOption.masterForStatus(prefs));
            var selected = EnumSet.noneOf(CameraOption.class);
            for (var option : CameraOption.values()) {
                if ((enabled || !option.bundled()) && option.selected(prefs)) selected.add(option);
            }
            return new Selection(enabled || !selected.isEmpty(), selected);
        }

        Map<String, Boolean> requested() {
            var requests = new LinkedHashMap<String, Boolean>();
            for (var option : CameraOption.values()) requests.put(option.id(), options.contains(option));
            return Map.copyOf(requests);
        }
    }

    record Report(String state, boolean enabled, Map<String, Boolean> requested, Map<String, String> features) {
        static Report unavailable(String state) {
            return new Report(state, false, Map.of(), Map.of());
        }
    }

    private final Map<String, String> results = new LinkedHashMap<>();
    private final BiConsumer<String, Throwable> failure;

    CameraFeatures(BiConsumer<String, Throwable> failure) {
        this.failure = failure;
    }

    Report install(Selection selection, Installer installer) {
        int ready = 0;
        boolean keepStorage = false, keepNative = false, keepPreview = false;
        for (CameraOption option : CameraOption.values()) {
            if (!selection.options().contains(option)) {
                results.put(option.id(), "off");
                continue;
            }
            if (option.dependency() != null && !requires(option.id(), option.dependency().id())) continue;
            boolean storage = !CameraSessionKeys.forOption(option).isEmpty();
            boolean nativeConfig = option.nativeFlag() != null;
            boolean preview = option == CameraOption.LUT || option == CameraOption.PRESETS;
            if (storage && !support(option, "storage", installer::storage)) continue;
            if (nativeConfig && !support(option, "native", installer::nativeConfig)) continue;
            if (preview && !support(option, "preview", installer::preview)) continue;
            if (install(option.id(), () -> installer.option(option))) {
                ready++;
                keepStorage |= storage;
                keepNative |= nativeConfig;
                keepPreview |= preview;
            }
        }
        // If all consumers of a shared hook failed their own probes, remove the hook too.
        if (!keepPreview) release("preview", installer);
        if (!keepNative) release("native", installer);
        if (!keepStorage) release("storage", installer);
        int requested = selection.options().size();
        // A ready helper is not evidence of any user-visible feature being available.
        String status;
        if (!selection.enabled()) status = "off";
        else if (requested == 0) status = "empty";
        else if (ready == 0) status = "failed";
        else status = ready == requested ? "ready" : "partial";
        return new Report(status, selection.enabled(), selection.requested(), snapshot());
    }

    private void release(String key, Installer installer) {
        if (!"ready".equals(results.get(key))) return;
        try {
            installer.release(key);
            results.put(key, "off");
        } catch (RuntimeException | LinkageError error) {
            results.put(key, "unavailable");
            failure.accept(key, error);
        }
    }

    private boolean support(CameraOption option, String key, Install action) {
        if (!results.containsKey(key)) install(key, action);
        return requires(option.id(), key);
    }

    private boolean requires(String key, String dependency) {
        if ("ready".equals(results.get(dependency))) return true;
        results.put(key, "requires:" + dependency);
        return false;
    }

    boolean install(String key, Install action, String... dependencies) {
        for (String dependency : dependencies) {
            if (!requires(key, dependency)) return false;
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
