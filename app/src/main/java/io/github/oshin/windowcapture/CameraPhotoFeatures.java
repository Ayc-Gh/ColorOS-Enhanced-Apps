// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import android.content.SharedPreferences;
import android.util.Log;
import io.github.oshin.x7ucamera.CameraModule;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** Installs independently selected photo features after checking their own native interfaces. */
public final class CameraPhotoFeatures {
    private static final String TAG = "ColorOSEnhance-Photo";
    private static final List<String> HIGH_PIXEL_PRIORITY = List.of(
            Config.CAMERA_HIGH_PIXEL_LIVE, Config.CAMERA_HASSELBLAD_STATIC);
    private static volatile Set<String> attempted = Set.of();
    private static volatile Set<String> loaded = Set.of();
    private static volatile BooleanSupplier highPixelLiveAvailable = () -> false;

    private CameraPhotoFeatures() { }

    public static Set<String> requested(SharedPreferences prefs) {
        var keys = new HashSet<String>();
        for (String key : Config.CAMERA_PHOTO_KEYS) {
            if (prefs.getBoolean(key, false)) keys.add(key);
        }
        return Set.copyOf(keys);
    }

    public static boolean loaded(String key) {
        return loaded.contains(key) && !unavailable(key);
    }

    static boolean unavailable(String key) {
        if (loaded.contains(key))
            return Config.CAMERA_HIGH_PIXEL_LIVE.equals(key) && !highPixelLiveAvailable.getAsBoolean();
        return attempted.contains(key) && supersededBy(key).isEmpty();
    }

    static String supersededBy(String key) {
        int priority = HIGH_PIXEL_PRIORITY.indexOf(key);
        if (priority <= 0) return "";
        Set<String> active = loaded;
        for (int index = 0; index < priority; index++) {
            String higher = HIGH_PIXEL_PRIORITY.get(index);
            if (active.contains(higher) && !unavailable(higher)) return higher;
        }
        return "";
    }

    public static void install(CameraModule module, ClassLoader loader, Set<String> requested) {
        var installed = new HashSet<String>();
        if (requested.contains(Config.CAMERA_NORMAL_LIVE_UHD)) {
            try {
                PhotoNormalLiveAdapter.install(module, loader);
                installed.add(Config.CAMERA_NORMAL_LIVE_UHD);
                module.log(Log.INFO, TAG, "Ordinary 16:9 4K Live Photo adapter loaded");
            } catch (Exception | LinkageError error) {
                module.log(Log.WARN, TAG, "Ordinary 16:9 4K Live Photo adapter unavailable", error);
            }
        }
        String highPixel = installHighPixel(module, loader, requested);
        if (!highPixel.isEmpty()) installed.add(highPixel);
        var scenes = new HashSet<>(requested);
        scenes.remove(Config.CAMERA_NORMAL_LIVE_UHD);
        scenes.removeAll(HIGH_PIXEL_PRIORITY);
        if (!scenes.isEmpty()) {
            try {
                PhotoSceneAdapter.install(module, loader, scenes);
                installed.addAll(scenes);
                module.log(Log.INFO, TAG, "Manual camera scene presets loaded: " + scenes.size());
            } catch (Exception | LinkageError error) {
                module.log(Log.WARN, TAG, "Manual camera scene presets unavailable", error);
            }
        }
        loaded = Set.copyOf(installed);
        attempted = Set.copyOf(requested);
    }

    private static String installHighPixel(CameraModule module, ClassLoader loader, Set<String> requested) {
        for (String mode : HIGH_PIXEL_PRIORITY) {
            if (!requested.contains(mode)) continue;
            try {
                String label;
                switch (mode) {
                    case Config.CAMERA_HIGH_PIXEL_LIVE -> {
                        highPixelLiveAvailable = PhotoHighPixelLiveAdapter.install(module, loader);
                        PhotoHighPixelNightRecovery.install(module, loader, highPixelLiveAvailable);
                        PhotoHighPixelShutterDeferral.install(module, loader, highPixelLiveAvailable);
                        label = "50 MP Live Photo";
                    }
                    case Config.CAMERA_HASSELBLAD_STATIC -> {
                        PhotoHasselbladStaticAdapter.install(module, loader);
                        label = "Hasselblad static 50 MP";
                    }
                    default -> throw new IllegalStateException("Unknown high-pixel mode " + mode);
                }
                module.log(Log.INFO, TAG, label + " adapter loaded");
                return mode;
            } catch (Exception | LinkageError error) {
                module.log(Log.WARN, TAG, "High-pixel adapter unavailable for " + mode, error);
            }
        }
        return "";
    }
}
