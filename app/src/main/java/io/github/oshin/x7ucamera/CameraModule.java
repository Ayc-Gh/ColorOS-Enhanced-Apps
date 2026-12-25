// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import android.net.Uri;
import android.os.Build;
import android.util.Log;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;
import io.github.oshin.windowcapture.CameraPhotoFeatures;
import io.github.oshin.windowcapture.CompatibilityPolicy;
import io.github.oshin.windowcapture.Config;
import java.util.Map;

public final class CameraModule extends XposedModule {
    static final String TAG = "X7UCameraUnlock";
    private static final String CAMERA = "com.oplus.camera";
    private static volatile Map<String, String> features = Map.of();
    public static Map<String, String> features() { return features; }
    private static volatile String startupState = "pending";
    private static volatile VideoLut videoLut;
    private String processName;
    private boolean started;

    public static String startupState() { return startupState; }
    public static boolean lutMonitorInstalled() { return videoLut != null && videoLut.monitorReady(); }
    public static boolean prepareVideoFormatStorage(Uri uri) {
        VideoLut current = videoLut;
        return current == null || current.prepareVideoFormatStorage(uri);
    }
    public static String gpuState() {
        VideoLut current = videoLut;
        return current == null ? "unavailable" : current.gpuState();
    }

    @Override
    public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param) {
        processName = param.getProcessName();
    }

    @Override
    public synchronized void onPackageReady(XposedModuleInterface.PackageReadyParam param) {
        if (!CAMERA.equals(param.getPackageName()) || !CAMERA.equals(processName)
                || !param.isFirstPackage() || started) return;
        started = true;
        if (!CompatibilityPolicy.device(Build.MODEL)) {
            startupState = "unsupported_device";
            return;
        }
        final boolean enhancements;
        final java.util.Set<String> photoFeatures;
        try {
            var prefs = getRemotePreferences(Config.PREFS);
            enhancements = prefs.getBoolean(Config.CAMERA_X7U_ENHANCEMENTS, false);
            photoFeatures = CameraPhotoFeatures.requested(prefs);
        } catch (RuntimeException | LinkageError error) {
            startupState = "failed";
            log(Log.ERROR, TAG, "Camera preferences unavailable", error);
            return;
        }
        if (!enhancements) startupState = "off";
        else {
            try {
                installFeatures(param.getClassLoader());
            } catch (RuntimeException | LinkageError error) {
                startupState = "failed";
                log(Log.ERROR, TAG, "Camera enhancements unavailable", error);
            }
        }
        if (!photoFeatures.isEmpty()) CameraPhotoFeatures.install(this, param.getClassLoader(), photoFeatures);
    }

    private void installFeatures(ClassLoader loader) {
        var group = new CameraFeatures((name, error) ->
                log(Log.WARN, TAG, "Camera interface unavailable: " + name, error));
        group.install("film", () -> new MasterFilm(this, loader).install());
        var adapter = new VideoLut(this, loader);
        boolean storage = group.install("storage", adapter::installStorage);
        if (storage) videoLut = adapter;
        var capabilities = new NativeCapabilities(this, loader, storage);
        group.install("native", capabilities::install);
        group.install("fps24", capabilities::installProfessional, "storage", "native");
        group.install("center", () -> {
            adapter.installCenter();
            capabilities.enableCenter();
        }, "storage", "native");
        group.install("openGate", () -> OpenGate.install(this, loader), "storage");
        group.install("lut", adapter::installMonitor, "storage");
        group.install("presets", adapter::installMonitorPresets, "lut");
        group.install("gpu", adapter::installGpu, "lut");
        features = group.snapshot();
        startupState = group.state();
        log(Log.INFO, TAG, "Camera interfaces: " + features);
    }

    void info(String message) {
        Log.i(TAG, message);
    }
}
