// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import java.util.Map;
import java.util.Set;

/** Classify optional reports independently of the decision to run a feature. */
final class FeatureReadiness {
    private static final String WM = "com.android.server.wm.";
    private static final String LEGACY_SURFACE = WM + "WindowSurfaceController#setSecure";
    static final Set<String> CAPTURE_REQUIRED = Set.of(WM + "WindowState#isSecureLocked",
            WM + "WindowManagerService#addWindow", WM + "WindowManagerService#relayoutWindow");

    enum Issue { CLASS_ABSENT, LOOKUP_FAILED, SIGNATURE_MISMATCH, REGISTRATION_FAILED, UNAVAILABLE }

    static boolean ready(Map<String,Boolean> paths, Set<String> required) {
        return !paths.isEmpty() && paths.containsValue(true)
                && required.stream().allMatch(key -> Boolean.TRUE.equals(paths.get(key)));
    }

    // A pre-Android-17 alternative is inapplicable only if the class itself
    // is absent and *all* modern paths are available on this supported build.
    // A missing method, class linkage error or registration failure is real.
    static boolean legacyNotApplicable(String feature, int sdk, String path, Issue issue,
                                       Map<String,Boolean> paths) {
        return sdk == 37 && "Window.Capture".equals(feature) && LEGACY_SURFACE.equals(path)
                && issue == Issue.CLASS_ABSENT && Boolean.FALSE.equals(paths.get(path))
                && ready(paths, CAPTURE_REQUIRED)
                && Boolean.TRUE.equals(paths.get(WM + "WindowState#setSecureLocked"))
                && Boolean.TRUE.equals(paths.get(WM + "Task#setSecure"));
    }

    private FeatureReadiness() {}
}
