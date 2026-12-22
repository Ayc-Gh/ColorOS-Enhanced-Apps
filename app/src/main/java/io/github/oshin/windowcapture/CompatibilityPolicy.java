// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import java.util.regex.Pattern;

/** Admission to interface checks only. Each adapter must validate its own contract before use. */
public final class CompatibilityPolicy {
    public static final String ROM = "PHY110_17.0.0.100(CN01)";
    public static final String ROM_300 = "PHY110_17.0.2.300(CN01)";
    private static final Pattern CN17 = Pattern.compile(
            "PHY110_17\\.(0|[1-9][0-9]?)\\.(0|[1-9][0-9]?)\\.([1-9][0-9]{2,3})\\(CN01\\)");
    private static final Pattern CAMERA = Pattern.compile("7\\.006\\.[0-9]{3,4}");
    private static final Pattern SYSTEM_APP = Pattern.compile("17\\.[0-9]{1,4}(?:\\.[0-9]{1,5}){1,3}");
    public static boolean rom(String model, int sdk, String display) {
        return "PHY110".equals(model) && sdk == 37 && display != null && CN17.matcher(display).matches();
    }
    public static boolean verifiedRom(String display) {
        return ROM.equals(display) || ROM_300.equals(display);
    }
    /** Exact baselines, retained for diagnostics and legacy profiles. */
    public static boolean host(String host, long code) {
        if (host == null) return false;
        return switch (host) {
            case "com.oplus.gesture" -> code == 8600;
            case "com.oplus.trafficmonitor" -> code == 17003005 || code == 17007001;
            case "com.oplus.gleanerservice" -> code == 17008000 || code == 17010000;
            case "com.coloros.gallery3d" -> code == 17010066 || code == GalleryPolicy.EDITOR_17_24_84 || code == 17031014;
            case "com.oplus.camera" -> code == 60000;
            case "com.oplus.audio.effectcenter" -> code == 17000018 || code == 17000025;
            case "com.android.systemui" -> code == 179902;
            case "com.oplus.aod" -> code == 170010021 || code == 170010026;
            case "com.oplus.keyboard" -> code == 1519025;
            default -> false;
        };
    }
    public static boolean candidate(String host, long code, String name) {
        if (host == null || code <= 0 || name == null || name.isEmpty()) return false;
        if ("com.oplus.camera".equals(host))
            return code == 60000 && CAMERA.matcher(name).matches();
        // Some OEM packages keep a versionCode across incompatible APK revisions.
        // A known code never overrides a missing or cross-family versionName.
        if ("com.oplus.keyboard".equals(host))
            return code >= 1519025 && code < 1520000 && name.matches("1\\.9\\.[0-9]+(?:\\.[0-9]+)*(?:-mkt)?");
        if ("com.oplus.gesture".equals(host))
            return code >= 8600 && code < 9000 && name.matches("8\\.[0-9]+\\.[0-9]+");
        if (!SYSTEM_APP.matcher(name).matches()) return false;
        if (host(host, code)) return true;
        return switch (host) {
            case "com.android.systemui" -> code > 179902 && code < 180000;
            case "com.oplus.aod" -> code > 170010026 && code < 180000000;
            case "com.oplus.trafficmonitor" -> code > 17007001 && code < 18000000;
            case "com.oplus.gleanerservice" -> code > 17010000 && code < 18000000;
            case "com.coloros.gallery3d" -> code > 17031014 && code < 18000000;
            case "com.oplus.audio.effectcenter" -> code > 17000025 && code < 18000000;
            default -> false;
        };
    }
    private CompatibilityPolicy() {}
}
