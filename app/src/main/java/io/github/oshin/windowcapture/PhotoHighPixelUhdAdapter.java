// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import android.app.Activity;
import android.content.Context;
import android.hardware.HardwareBuffer;
import android.hardware.camera2.params.OutputConfiguration;
import android.os.Handler;
import android.util.Log;
import android.util.Size;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/** Selects native UHD Live Photo encoding for rear-main high-pixel sessions. */
final class PhotoHighPixelUhdAdapter {
    static final Size UHD = new Size(3840, 2160);
    private static final Size NATIVE_VIDEO = new Size(1920, 1080);
    private static final String TAG = "ColorOSEnhance-HighPixelUhd";

    private PhotoHighPixelUhdAdapter() { }

    static List<XposedInterface.HookHandle> install(XposedModule module, ClassLoader loader,
            BooleanSupplier active) throws ReflectiveOperationException {
        var highPixel = Class.forName("im.e0", false, loader);
        var baseMode = Class.forName("com.oplus.camera.module.BaseMode", false, loader);
        var camera = Class.forName("bb.r", false, loader);
        var presenter = Class.forName("gh.c2", false, loader);
        var encoder = Class.forName("gh.g2", false, loader);
        var dimensions = Class.forName("gh.v2", false, loader);
        var imageData = Class.forName("com.oplus.camera.feature.livephoto.data.ImageData", false, loader);
        var camera2 = Class.forName("com.oplus.ocs.camera.producer.device.Camera2Impl", false, loader);
        var request = Class.forName("com.oplus.ocs.camera.common.util.CameraRequestTag", false, loader);
        var parameter = Class.forName("com.oplus.ocs.camera.metadata.parameter.Parameter", false, loader);
        var surface = Class.forName("com.oplus.ocs.camera.common.surface.SurfaceWrapper", false, loader);

        var modeName = baseMode.getField("U0");
        var cameraId = baseMode.getDeclaredMethod("i1");
        var streamId = baseMode.getDeclaredMethod("F9");
        var cameraType = camera.getDeclaredMethod("c", int.class);
        var presenterMode = presenter.getField("a");
        var previewSize = presenter.getField("q1");
        var encodeSize = dimensions.getDeclaredMethod("m", Context.class, Size.class, int.class,
                Integer.class, boolean.class);
        var encoderInit = encoder.getDeclaredConstructor(Activity.class, presenter);
        var encoderPresenter = encoder.getField("B");
        var queueImage = encoder.getDeclaredMethod("k", imageData);
        var hardwareBuffer = imageData.getMethod("b");
        var startPreview = camera2.getDeclaredMethod("startPreview", request, parameter, Handler.class);
        var requestMode = request.getField("mCaptureMode");
        var requestCamera = request.getField("mCameraType");
        var outputConfigurations = camera2.getDeclaredField("mOutputConfigurationMap");
        outputConfigurations.setAccessible(true);
        var surfaceUsage = surface.getMethod("getSurfaceUsage");
        var halSize = surface.getMethod("getHalSurfaceSize");
        var appSize = surface.getMethod("getAppSurfaceSize");

        if (modeName.getType() != String.class || cameraId.getReturnType() != int.class
                || streamId.getReturnType() != int.class || cameraType.getReturnType() != String.class
                || previewSize.getType() != Size.class || !presenterMode.getType().isAssignableFrom(highPixel)
                || encoderPresenter.getType() != presenter || encodeSize.getReturnType() != Size.class
                || hardwareBuffer.getReturnType() != HardwareBuffer.class || queueImage.getReturnType() != void.class
                || startPreview.getReturnType() != boolean.class || halSize.getReturnType() != Size.class
                || appSize.getReturnType() != Size.class) {
            throw new NoSuchMethodException("High Pixel UHD interfaces changed");
        }

        module.deoptimize(encoderInit);
        module.deoptimize(encodeSize);
        module.deoptimize(queueImage);
        module.deoptimize(startPreview);
        Set<String> reported = ConcurrentHashMap.newKeySet();
        Predicate<Object> isHighPixelRearMain = owner -> {
            if (!active.getAsBoolean() || owner == null) return false;
            try {
                Object mode = presenterMode.get(owner);
                return highPixel.isInstance(mode) && "highPixel".equals(modeName.get(mode))
                        && ("rear_main".equals(cameraType.invoke(null, cameraId.invoke(mode)))
                        || "rear_main".equals(cameraType.invoke(null, streamId.invoke(mode))));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                logOnce(module, reported, "Unable to verify the high pixel presenter: " + error);
                return false;
            }
        };

        ThreadLocal<Boolean> encodingUhd = new ThreadLocal<>();
        var hooks = new ArrayList<XposedInterface.HookHandle>();
        try {
            hooks.add(module.hook(encodeSize).intercept(chain -> {
                Object nativeSize = chain.proceed();
                if (Boolean.TRUE.equals(encodingUhd.get()) && UHD.equals(chain.getArg(1))
                        && (NATIVE_VIDEO.equals(nativeSize) || UHD.equals(nativeSize))) {
                    logOnce(module, reported, "High Pixel UHD encoder input " + chain.getArg(1)
                            + ", native encoded size " + nativeSize + ", selected " + UHD);
                    return UHD;
                }
                return nativeSize;
            }));
            hooks.add(module.hook(encoderInit).intercept(chain -> {
                Object owner = chain.getArg(1);
                boolean selected = isHighPixelRearMain.test(owner) && UHD.equals(previewSize.get(owner));
                Boolean previous = encodingUhd.get();
                encodingUhd.set(selected);
                try {
                    return chain.proceed();
                } finally {
                    if (previous == null) encodingUhd.remove();
                    else encodingUhd.set(previous);
                }
            }));
            hooks.add(module.hook(queueImage).intercept(chain -> {
                try {
                    Object owner = encoderPresenter.get(chain.getThisObject());
                    if (isHighPixelRearMain.test(owner) && !reported.contains("live-buffer")) {
                        Object frame = chain.getArg(0);
                        if (frame != null && hardwareBuffer.invoke(frame) instanceof HardwareBuffer buffer) {
                            if (reported.add("live-buffer")) {
                                module.log(Log.INFO, TAG, "High Pixel Live source buffer "
                                        + buffer.getWidth() + "x" + buffer.getHeight()
                                        + ", format=" + buffer.getFormat() + ", presenter preview="
                                        + previewSize.get(owner));
                            }
                        }
                    }
                } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                    logOnce(module, reported, "Unable to inspect Live source buffer: " + error);
                }
                return chain.proceed();
            }));
            hooks.add(module.hook(startPreview).intercept(chain -> {
                Object result = chain.proceed();
                if (!active.getAsBoolean() || !Boolean.TRUE.equals(result)) return result;
                try {
                    Object tag = chain.getArg(0);
                    if (tag == null || !"high_pixel_mode".equals(requestMode.get(tag))
                            || !"rear_main".equals(requestCamera.get(tag))) return result;
                    Object configured = outputConfigurations.get(chain.getThisObject());
                    if (configured instanceof Map<?, ?> map) {
                        for (var entry : map.entrySet()) {
                            Object wrapper = entry.getKey();
                            String usage = (String) surfaceUsage.invoke(wrapper);
                            if (usage != null && usage.startsWith("surface_key_preview")
                                    && entry.getValue() instanceof OutputConfiguration output
                                    && output.getSurface() != null) {
                                logOnce(module, reported, "High Pixel Camera2 active " + usage + " app="
                                        + appSize.invoke(wrapper) + ", HAL=" + halSize.invoke(wrapper));
                            }
                        }
                    }
                } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                    logOnce(module, reported, "Unable to inspect Camera2 negotiated stream: " + error);
                }
                return result;
            }));
            return List.copyOf(hooks);
        } catch (RuntimeException | LinkageError error) {
            for (var hook : hooks) {
                try {
                    hook.unhook();
                } catch (RuntimeException | LinkageError cleanup) {
                    error.addSuppressed(cleanup);
                }
            }
            throw error;
        }
    }

    private static void logOnce(XposedModule module, Set<String> reported, String message) {
        if (reported.size() < 30 && reported.add(message)) module.log(Log.INFO, TAG, message);
    }
}
