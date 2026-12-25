// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import io.github.oshin.x7ucamera.CameraModule;
import android.app.Activity;
import android.content.Context;
import android.util.Log;
import android.util.Size;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

/** Enables 4K Live Photo on the verified PHY110 16:9 rear camera path. */
final class PhotoNormalLiveAdapter {
    private static final String TAG = "ColorOSEnhance-LivePhoto";
    private static final Size NATIVE_PREVIEW = new Size(2136, 1200);
    private static final Size NATIVE_VIDEO = new Size(1920, 1080);
    private static final Size UHD = new Size(3840, 2160);

    private PhotoNormalLiveAdapter() { }

    static void install(CameraModule module, ClassLoader loader) throws ReflectiveOperationException {
        CameraProfile.resolve(api -> prepare(api, module, loader)).install();
    }

    private static CameraProfile.Installation prepare(CameraProfile api, CameraModule module, ClassLoader loader) throws ReflectiveOperationException {
        var photoMode = Class.forName(api.pick("gm.t2", "gm.e3"), false, loader);
        var baseMode = Class.forName("com.oplus.camera.module.BaseMode", false, loader);
        var camera = Class.forName(api.pick("bb.r", "fb.t"), false, loader);
        var presenter = Class.forName(api.pick("gh.c2", "jh.q1"), false, loader);
        var encoder = Class.forName(api.pick("gh.g2", "jh.w1"), false, loader);
        var dimensions = Class.forName(api.pick("gh.v2", "jh.l2"), false, loader);
        var dataManager = Class.forName("com.oplus.camera.data.DataManager", false, loader);
        var dataKey = Class.forName("com.oplus.camera.data.DataKey", false, loader);
        var cameraOptions = Class.forName(api.pick("n9.e", "r9.e"), false, loader);
        var photoOptions = Class.forName(api.pick("wd.d", "zd.c"), false, loader);
        var cameraProfile = Class.forName(api.pick("bb.l1", "fb.i1"), false, loader);

        var previewSize = photoMode.getDeclaredMethod(api.pick("E2", "M2"));
        var configurePreview = photoMode.getDeclaredMethod("ca", cameraProfile);
        var fallbackPreview = baseMode.getDeclaredMethod("ca", cameraProfile);
        var previewRatio = baseMode.getDeclaredMethod("Fa", cameraProfile);
        var modeName = baseMode.getField(api.pick("U0", "T0"));
        var streamCameraId = baseMode.getDeclaredMethod("F9");
        var cameraId = baseMode.getDeclaredMethod(api.pick("i1", "getCameraId"));
        var cameraType = camera.getDeclaredMethod("c", int.class);
        var activeMode = presenter.getField("a");
        var negotiatedPreview = presenter.getField(api.pick("q1", "r1"));
        var encoderInit = encoder.getDeclaredConstructor(Activity.class, presenter);
        var encodeSize = dimensions.getDeclaredMethod("m", Context.class, Size.class, int.class,
                Integer.class, boolean.class);
        var settings = dataManager.getDeclaredMethod("getInstance");
        var readSetting = dataManager.getDeclaredMethod("b", dataKey, Object.class);
        var livePhotoOption = cameraOptions.getField("M");
        var photoRatioOption = photoOptions.getField("b");
        if (previewSize.getReturnType() != Size.class || encodeSize.getReturnType() != Size.class
                || configurePreview.getReturnType() != Size.class || fallbackPreview.getReturnType() != Size.class
                || negotiatedPreview.getType() != Size.class || modeName.getType() != String.class
                || previewRatio.getReturnType() != double.class || streamCameraId.getReturnType() != int.class
                || cameraId.getReturnType() != int.class || cameraType.getReturnType() != String.class
                || !activeMode.getType().isAssignableFrom(photoMode) || livePhotoOption.getType() != dataKey
                || photoRatioOption.getType() != dataKey || settings.getReturnType() != dataManager) {
            throw new NoSuchMethodException("4K Live Photo interfaces changed");
        }

        InterfaceProbe.method(cameraType, true, String.class);
        InterfaceProbe.method(encodeSize, true, Size.class);
        InterfaceProbe.method(settings, true, dataManager);
        InterfaceProbe.method(readSetting, false, Object.class);
        InterfaceProbe.field(livePhotoOption, true, dataKey);
        InterfaceProbe.field(photoRatioOption, true, dataKey);
        InterfaceProbe.method(previewSize, false, Size.class);
        InterfaceProbe.method(cameraId, false, int.class);
        InterfaceProbe.method(streamCameraId, false, int.class);
        if (!baseMode.isAssignableFrom(photoMode)) throw new NoSuchMethodException("Photo mode hierarchy");

        return () -> {
            module.deoptimize(previewSize);
            module.deoptimize(configurePreview);
            module.deoptimize(fallbackPreview);
            module.deoptimize(encoderInit);
            module.deoptimize(encodeSize);

            AtomicBoolean reportedLookupFailure = new AtomicBoolean();
            Predicate<Object> isRearPhoto = mode -> {
                if (!photoMode.isInstance(mode)) return false;
                try {
                    String name = (String) modeName.get(mode);
                    if (!"common".equals(name)) return false;
                    int id = (int) cameraId.invoke(mode);
                    int stream = (int) streamCameraId.invoke(mode);
                    return api.supportsOrdinaryLive(name, id, (String) cameraType.invoke(null, id),
                            stream, (String) cameraType.invoke(null, stream));
                } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                    logFallback(module, reportedLookupFailure, error);
                    return false;
                }
            };

            ThreadLocal<Boolean> encodingUhd = new ThreadLocal<>();
            AtomicBoolean reportedPreview = new AtomicBoolean();
            AtomicBoolean reportedFallback = new AtomicBoolean();
            AtomicBoolean reportedEncode = new AtomicBoolean();
            var hooks = new ArrayList<XposedInterface.HookHandle>();
            try {
                hooks.add(module.hook(encodeSize).intercept(chain -> {
                    Object nativeSize = chain.proceed();
                    if (Boolean.TRUE.equals(encodingUhd.get()) && UHD.equals(chain.getArg(1))
                            && NATIVE_VIDEO.equals(nativeSize)) {
                        if (reportedEncode.compareAndSet(false, true)) {
                            module.log(Log.INFO, TAG, "Ordinary 16:9 Live Photo encoding at 3840×2160");
                        }
                        return UHD;
                    }
                    return nativeSize;
                }));
                hooks.add(module.hook(encoderInit).intercept(chain -> {
                    Object owner = chain.getArg(1);
                    boolean useUhd = false;
                    if (owner != null) {
                        try {
                            // The presenter receives the size negotiated by the camera session.
                            useUhd = UHD.equals(negotiatedPreview.get(owner))
                                    && isRearPhoto.test(activeMode.get(owner))
                                    && "on".equals(readSetting.invoke(settings.invoke(null), livePhotoOption.get(null), "off"));
                        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                            logFallback(module, reportedLookupFailure, error);
                        }
                    }
                    Boolean previous = encodingUhd.get();
                    encodingUhd.set(useUhd);
                    try {
                        return chain.proceed();
                    } finally {
                        if (previous == null) encodingUhd.remove();
                        else encodingUhd.set(previous);
                    }
                }));
                hooks.add(module.hook(previewSize).intercept(chain -> {
                    Object nativeSize = chain.proceed();
                    if (!isRearPhoto.test(chain.getThisObject())) return nativeSize;
                    if (!NATIVE_PREVIEW.equals(nativeSize)) {
                        if (nativeSize != null && !NATIVE_VIDEO.equals(nativeSize)) return nativeSize;
                        try {
                            if (!"16_9".equals(readSetting.invoke(settings.invoke(null), photoRatioOption.get(null), "standard"))) {
                                return nativeSize;
                            }
                        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                            logFallback(module, reportedLookupFailure, error);
                            return nativeSize;
                        }
                    }
                    // Stock Photo keeps this prepared preview when Live is turned on in the same aspect ratio.
                    if (reportedPreview.compareAndSet(false, true)) {
                        module.log(Log.INFO, TAG, "Ordinary 16:9 Live Photo preview requested at 3840×2160, native=" + nativeSize);
                    }
                    return UHD;
                }));
                hooks.add(module.hook(fallbackPreview).intercept(chain -> {
                    Object nativeSize = chain.proceed();
                    Object mode = chain.getThisObject();
                    Object profile = chain.getArg(0);
                    if ((!NATIVE_PREVIEW.equals(nativeSize) && !NATIVE_VIDEO.equals(nativeSize))
                            || profile == null || !isRearPhoto.test(mode)) return nativeSize;
                    try {
                        if ((Double) previewRatio.invoke(mode, profile) != 16d / 9d) return nativeSize;
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                        logFallback(module, reportedLookupFailure, error);
                        return nativeSize;
                    }
                    // CommonCapMode caches this size before applying any native beauty or makeup preview rules.
                    if (reportedFallback.compareAndSet(false, true)) {
                        module.log(Log.INFO, TAG, "Ordinary 16:9 camera fallback preview requested at 3840×2160, native=" + nativeSize);
                    }
                    return UHD;
                }));
            } catch (RuntimeException | LinkageError error) {
                for (var hook : hooks) {
                    try {
                        hook.unhook();
                    } catch (RuntimeException | LinkageError unhookFailure) {
                        error.addSuppressed(unhookFailure);
                    }
                }
                throw error;
            }
        };
    }

    private static void logFallback(XposedModule module, AtomicBoolean reported, Throwable error) {
        if (reported.compareAndSet(false, true)) {
            module.log(Log.WARN, TAG, "Native Live Photo retained after 4K sizing lookup failed", error);
        }
    }
}
