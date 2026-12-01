// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import android.graphics.ImageFormat;
import android.util.ArraySet;
import android.util.Log;
import android.util.Size;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** Keeps the negotiated full-size still target when rear-main High Pixel uses Live Photo. */
final class PhotoHighPixelStillSize {
    private static final String TAG = "ColorOSEnhance-HighPixelLive";
    private static final String SDK = "com.oplus.ocs.camera.";
    private static final String MODE = "high_pixel_mode";
    private static final String REAR_MAIN = "rear_main";
    private static final String PICTURE = "surface_key_picture";
    private static final Size NATIVE_FULL = new Size(8192, 6144);
    private static final Size LIVE_DEFAULT = new Size(4096, 3072);
    private static final int APS_FEATURE_TURBO_RAW = 48;

    private PhotoHighPixelStillSize() { }

    static List<XposedInterface.HookHandle> install(XposedModule module, ClassLoader loader,
            BooleanSupplier active) throws ReflectiveOperationException {
        var device = Class.forName(SDK + "producer.device.Camera2Impl", false, loader);
        var request = Class.forName(SDK + "common.util.CameraRequestTag", false, loader);
        var wrapper = Class.forName(SDK + "common.surface.SurfaceWrapper", false, loader);
        var surfaceKey = Class.forName(SDK + "common.surface.SurfaceKey", false, loader);
        var config = Class.forName(SDK + "producer.info.CameraConfigHelper", false, loader);
        var configBase = Class.forName(SDK + "common.util.CameraConfigBase", false, loader);
        var configKey = Class.forName(SDK + "common.util.CameraConfigBase$Key", false, loader);
        var updateTarget = device.getDeclaredMethod("updateBuilderTarget", request, wrapper, surfaceKey);
        var captureTargets = device.getDeclaredMethod("getCaptureSurface", request, HashMap.class, ArraySet.class);
        var lookup = config.getDeclaredMethod("getConfigValue", configKey, Object.class);
        var stillSizeKey = configBase.getField("KEY_HIGH_LIVE_PHOTO_PICTURE_SIZE");
        var requestMode = request.getField("mCaptureMode");
        var requestCamera = request.getField("mCameraType");
        var liveOn = request.getField("mbIsLivePhotoOn");
        var feature = request.getField("mApsDecisionFeatureType");
        var requestFormat = request.getField("mRequestFormat");
        var sensorModes = request.getField("mRequestSensorModeList");
        var targetCamera = surfaceKey.getMethod("getCameraType");
        var usage = wrapper.getMethod("getSurfaceUsage");
        var format = wrapper.getMethod("getFormat");
        var appSize = wrapper.getMethod("getAppSurfaceSize");
        var halSize = wrapper.getMethod("getHalSurfaceSize");
        if (updateTarget.getReturnType() != void.class || captureTargets.getReturnType() != void.class
                || lookup.getReturnType() != Object.class || stillSizeKey.getType() != configKey
                || requestMode.getType() != String.class || requestCamera.getType() != String.class
                || liveOn.getType() != boolean.class || targetCamera.getReturnType() != String.class
                || appSize.getReturnType() != Size.class || halSize.getReturnType() != Size.class
                || feature.getType() != int.class || requestFormat.getType() != int.class
                || sensorModes.getType() != int[].class || format.getReturnType() != int.class
                || usage.getReturnType() != String.class) {
            throw new NoSuchMethodException("High Pixel still target interface changed");
        }

        Object nativeKey = stillSizeKey.get(null);
        module.deoptimize(updateTarget);
        module.deoptimize(captureTargets);
        var fullTarget = new ThreadLocal<Size>();
        var reportedRestore = new AtomicBoolean();
        var reportedFailure = new AtomicBoolean();
        var configHook = module.hook(lookup).intercept(chain -> {
            Object nativeSize = chain.proceed();
            Size fullSize = fullTarget.get();
            Object fallback = chain.getArg(1);
            if (fullSize != null && chain.getArg(0) == nativeKey && nativeSize == fallback
                    && LIVE_DEFAULT.equals(fallback)) {
                // A configured size is parsed into a different object, even when its dimensions match.
                if (reportedRestore.compareAndSet(false, true)) {
                    module.log(Log.INFO, TAG, "High Pixel Live keeps the native still target " + fullSize);
                }
                return fullSize;
            }
            return nativeSize;
        });

        try {
            var targetHook = module.hook(updateTarget).intercept(chain -> {
                Size previous = fullTarget.get();
                Size selected = null;
                try {
                    Object tag = chain.getArg(0);
                    if (active.getAsBoolean() && MODE.equals(requestMode.get(tag)) && liveOn.getBoolean(tag)
                            && REAR_MAIN.equals(requestCamera.get(tag))
                            && REAR_MAIN.equals(targetCamera.invoke(chain.getArg(2)))) {
                        Object surface = chain.getArg(1);
                        Size application = (Size) appSize.invoke(surface);
                        Size hardware = (Size) halSize.invoke(surface);
                        // The stock Turbo RAW pipeline produces full-size stills from this RAW input.
                        if (NATIVE_FULL.equals(application) && (NATIVE_FULL.equals(hardware)
                                || (LIVE_DEFAULT.equals(hardware) && PICTURE.equals(usage.invoke(surface))
                                && ImageFormat.RAW_SENSOR == (Integer) format.invoke(surface)
                                && ImageFormat.RAW_SENSOR == requestFormat.getInt(tag)
                                && APS_FEATURE_TURBO_RAW == feature.getInt(tag)
                                && usesStockSensorMode((int[]) sensorModes.get(tag))))) {
                            selected = application;
                        }
                    }
                } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                    if (reportedFailure.compareAndSet(false, true)) {
                        module.log(Log.WARN, TAG, "Could not determine the High Pixel Live still target", error);
                    }
                }
                if (selected == null && previous == null) return chain.proceed();
                if (selected == null) fullTarget.remove();
                else fullTarget.set(selected);
                try {
                    return chain.proceed();
                } finally {
                    if (previous == null) fullTarget.remove();
                    else fullTarget.set(previous);
                }
            });
            return List.of(configHook, targetHook);
        } catch (RuntimeException | LinkageError error) {
            try {
                configHook.unhook();
            } catch (RuntimeException | LinkageError cleanup) {
                error.addSuppressed(cleanup);
            }
            throw error;
        }
    }

    private static boolean usesStockSensorMode(int[] modes) {
        if (modes == null || modes.length == 0) return false;
        for (int mode : modes) {
            if (mode != 0) return false;
        }
        return true;
    }
}
