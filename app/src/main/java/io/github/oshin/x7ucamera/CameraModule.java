// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import android.content.SharedPreferences;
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
    private static volatile CameraFeatures.Report startup = CameraFeatures.Report.unavailable("pending");
    private static volatile CameraStorage storage;
    private static volatile VideoLut videoLut;
    private static volatile RearPalmGate rearPalm;
    private static volatile HasselFrameAdapter hasselBlur;
    private static volatile HasselVideoAdapter hasselXl;
    private String processName;
    private boolean started;

    private static final Map<String, NativeOptionGate> observations = new java.util.concurrent.ConcurrentHashMap<>();

    static void observe(String id, NativeOptionGate gate) { observations.put(id, gate); }

    public static Map<String, String> originalOptions() {
        var states = new java.util.LinkedHashMap<String, String>();
        observations.forEach((id, gate) -> states.put(id, gate.state()));
        CameraStorage current = storage;
        if (current != null) {
            for (var option : java.util.List.of(CameraOption.STREET, CameraOption.PHOTO_COLORS, CameraOption.VIDEO_COLORS,
                    CameraOption.DIRECTOR, CameraOption.DIRECTOR_VIDEO)) {
                String state = current.filterState(option);
                if (state != null) states.put(option.id(), state);
            }
        }
        RearPalmGate palm = rearPalm;
        if (palm != null) states.put(CameraOption.REAR_PALM.id(), palm.state());
        HasselFrameAdapter frame = hasselBlur;
        if (frame != null) states.put(CameraOption.HASSEL_BLUR.id(), frame.state());
        HasselVideoAdapter video = hasselXl;
        if (video != null) states.put(CameraOption.HASSEL_XL.id(), video.state());
        return Map.copyOf(states);
    }

    // The host caches completed overlays. Stop future overrides immediately on opt-out,
    // and install only on a clean process start, like the other independent camera options.
    private static final SharedPreferences.OnSharedPreferenceChangeListener watermarkListener =
            (prefs, key) -> {
                HasselFrameAdapter frame = hasselBlur;
                if (frame != null && (key == null || CameraOption.HASSEL_BLUR.key().equals(key))
                        && !CameraOption.HASSEL_BLUR.selected(prefs)) frame.close();
                HasselVideoAdapter video = hasselXl;
                if (video != null && (key == null || CameraOption.HASSEL_XL.key().equals(key))
                        && !CameraOption.HASSEL_XL.selected(prefs)) video.close();
            };

    private void observeWatermarks(SharedPreferences prefs) {
        if (hasselBlur == null && hasselXl == null) return;
        try {
            prefs.registerOnSharedPreferenceChangeListener(watermarkListener);
            watermarkListener.onSharedPreferenceChanged(prefs, null);
        } catch (RuntimeException | LinkageError unavailable) {
            log(Log.WARN, TAG, "Restart camera to apply watermark preferences");
        }
    }

    public static String startupState() { return startup.state(); }
    public static boolean requestedAtStartup() { return startup.enabled(); }
    public static Map<String, Boolean> requestedOptions() { return startup.requested(); }
    public static Map<String, String> features() { return startup.features(); }
    public static boolean lutMonitorInstalled() {
        VideoLut current = videoLut;
        return current != null && current.monitorReady();
    }
    public static boolean prepareVideoFormatStorage(Uri uri) {
        CameraStorage current = storage;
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
            startup = CameraFeatures.Report.unavailable("unsupported_device");
            return;
        }
        final SharedPreferences prefs;
        try {
            prefs = getRemotePreferences(Config.PREFS);
        } catch (RuntimeException | LinkageError error) {
            startup = CameraFeatures.Report.unavailable("failed");
            log(Log.ERROR, TAG, "Camera preferences unavailable", error);
            return;
        }
        try {
            var selection = CameraFeatures.Selection.read(prefs);
            var group = new CameraFeatures((name, error) ->
                    log(Log.WARN, TAG, "Camera interface unavailable: " + name, error));
            startup = group.install(selection, new Installer(param, selection));
            if (!selection.options().isEmpty()) log(Log.INFO, TAG, "Camera interfaces: " + startup.features());
            observeWatermarks(prefs);
        } catch (RuntimeException | LinkageError error) {
            startup = CameraFeatures.Report.unavailable("failed");
            log(Log.ERROR, TAG, "Camera enhancements unavailable", error);
        }
        // A broken option or unrelated photo preference must not mask the other group.
        try {
            var photos = CameraPhotoFeatures.requested(prefs);
            if (!photos.isEmpty()) CameraPhotoFeatures.install(this, param.getClassLoader(), photos);
        } catch (RuntimeException | LinkageError error) {
            log(Log.WARN, TAG, "Photo preferences unavailable", error);
        }
    }

    private final class Installer implements CameraFeatures.Installer {
        private final XposedModuleInterface.PackageReadyParam param;
        private final CameraFeatures.Selection selection;
        private NativeCapabilities capabilities;

        Installer(XposedModuleInterface.PackageReadyParam param, CameraFeatures.Selection selection) {
            this.param = param;
            this.selection = selection;
        }

        @Override public void storage() throws ReflectiveOperationException {
            var adapter = new CameraStorage(CameraModule.this, param.getClassLoader(), param.getApplicationInfo().dataDir);
            adapter.install(CameraSessionKeys.needsReadHook(selection.options()));
            storage = adapter;
        }

        @Override public void nativeConfig() throws ReflectiveOperationException {
            capabilities = new NativeCapabilities(CameraModule.this, param.getClassLoader());
            capabilities.install();
        }

        @Override public void preview() throws ReflectiveOperationException {
            var adapter = new VideoLut(CameraModule.this, param.getClassLoader());
            adapter.installPreview();
            videoLut = adapter;
        }

        @Override public void release(String support) {
            switch (support) {
                case "preview" -> {
                    videoLut.releasePreview();
                    videoLut = null;
                }
                case "native" -> capabilities.release();
                case "storage" -> {
                    storage.release();
                    storage = null;
                }
                default -> throw new IllegalArgumentException(support);
            }
        }

        @Override public void option(CameraOption option) throws Exception {
            switch (option) {
                case FILM -> new MasterFilm(CameraModule.this, param.getClassLoader()).install();
                case FPS24 -> capabilities.installProfessional();
                case LOCK_LENS, LOCK_WB -> {
                    capabilities.installVideoControl(option);
                    storage.installVideoSwitch(capabilities);
                }
                case HASSEL_XL -> {
                    hasselXl = new HasselVideoAdapter().install(CameraModule.this, param.getClassLoader());
                    return;
                }
                case HASSEL_BLUR -> {
                    hasselBlur = new HasselFrameAdapter(CameraModule.this, param.getClassLoader()).install();
                    return;
                }
                case REAR_PALM -> {
                    rearPalm = new RearPalmAdapter(CameraModule.this, param.getClassLoader()).install();
                    return;
                }
                case VIDEO_COLORS -> {
                    storage.installVideoColors();
                    return;
                }
                case DIRECTOR, DIRECTOR_VIDEO -> {
                    storage.installDirector(getRemotePreferences(Config.PREFS), option == CameraOption.DIRECTOR_VIDEO);
                    return;
                }
                case STREET, PHOTO_COLORS -> {
                    storage.installFilters(selection.options().contains(CameraOption.STREET),
                            selection.options().contains(CameraOption.PHOTO_COLORS));
                    return;
                }
                case CENTER -> storage.installCenter();
                case OPEN_GATE -> OpenGate.install(CameraModule.this, param.getClassLoader());
                case LUT -> videoLut.installMonitor();
                case PRESETS -> videoLut.installMonitorPresets();
                case GPU -> videoLut.installGpu();
                case NIGHT, EV_PORTRAIT, EV_HIGH_PIXEL, EV_VIDEO, TIME_LAPSE, BITRATE, MONITOR -> {
                    // Only the scoped configuration lookup is needed.
                }
            }
            // Publish configuration last. Failed probes never change the backing store or flags.
            if (!option.bundled()) {
                // Respect native support on other camera updates, including the original persistence path.
                capabilities.enableIfMissing(option, () -> storage.activate(option, null));
                return;
            }
            if (!CameraSessionKeys.forOption(option).isEmpty()) storage.activate(option, videoLut);
            if (option.nativeFlag() != null) capabilities.enable(option);
        }
    }

    void info(String message) {
        Log.i(TAG, message);
    }
}
