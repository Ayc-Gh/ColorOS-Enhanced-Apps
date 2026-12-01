// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import android.graphics.ImageFormat;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.OutputConfiguration;
import android.media.ImageReader;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.Size;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

/** Stages the first rear-main UHD preview burst before arming the native Live vendor key. */
final class PhotoHighPixelUhdStartup {
    private static final String TAG = "ColorOSEnhance-High4kStartup";
    private static final String SDK = "com.oplus.ocs.camera.";
    private static final String PREVIEW = "surface_key_preview";
    private static final int WARMUP_FRAMES = 3;
    private static final long STABLE_PREVIEW_NANOS = 1_000_000_000L;

    private PhotoHighPixelUhdStartup() { }

    @SuppressWarnings("unchecked")
    static List<XposedInterface.HookHandle> install(XposedModule module, ClassLoader loader,
            BooleanSupplier active) throws ReflectiveOperationException {
        var camera = Class.forName(SDK + "producer.device.Camera2Impl", false, loader);
        var tag = Class.forName(SDK + "common.util.CameraRequestTag", false, loader);
        var parameter = Class.forName(SDK + "metadata.parameter.Parameter", false, loader);
        var builder = Class.forName(SDK + "metadata.parameter.CaptureRequestBuilderProxy", false, loader);
        var consumer = Class.forName(SDK + "consumer.ConsumerImpl", false, loader);
        var surface = Class.forName(SDK + "common.surface.SurfaceWrapper", false, loader);
        var surfaceKey = Class.forName(SDK + "common.surface.SurfaceKey", false, loader);
        var metadataKey = Class.forName(SDK + "producer.device.CameraMetadataKey", false, loader);
        var callback = Class.forName(camera.getName() + "$6", false, loader);
        var deviceCallback = Class.forName(camera.getName() + "$2", false, loader);

        var start = method(camera, "startPreview", tag, parameter, Handler.class);
        var stop = method(camera, "stopPreview", boolean.class);
        var close = method(camera, "beforeCloseSession");
        var setParameter = method(builder, "setParameter", CaptureRequest.Key.class, Object.class);
        var requestRepeating = method(camera, "requestRepeating", Handler.class);
        var previewImage = method(consumer, "onPreviewImageArrived", tag, ImageReader.class, surfaceKey);
        var markArrival = method(consumer, "markPreviewHalArrival", long.class);
        var complete = method(callback, "onCaptureCompleted", CameraCaptureSession.class,
                CaptureRequest.class, TotalCaptureResult.class);
        var onError = method(deviceCallback, "onError", CameraDevice.class, int.class);
        var onDisconnected = method(deviceCallback, "onDisconnected", CameraDevice.class);
        var mode = tag.getField("mCaptureMode");
        var lens = tag.getField("mCameraType");
        var live = tag.getField("mbIsLivePhotoOn");
        var sessionField = field(camera, "mCaptureSession");
        var hardwareField = field(camera, "mCameraDevice");
        var builderField = field(camera, "mPreviewBuilder");
        var outputs = field(camera, "mOutputConfigurationMap");
        var usage = surface.getMethod("getSurfaceUsage");
        var appSize = surface.getMethod("getAppSurfaceSize");
        var halSize = surface.getMethod("getHalSurfaceSize");
        var keyUsage = surfaceKey.getMethod("getUsage");
        var keySize = surfaceKey.getMethod("getHalSurfaceSize");
        var liveKey = (CaptureRequest.Key<Integer>) metadataKey.getField("KEY_LIVE_PHOTO_ENABLE").get(null);
        if (liveKey == null || !"com.oplus.camera.livephoto.enable".equals(liveKey.getName())
                || start.getReturnType() != boolean.class || setParameter.getReturnType() != boolean.class
                || sessionField.getType() != CameraCaptureSession.class || builderField.getType() != builder
                || live.getType() != boolean.class) {
            throw new NoSuchMethodException("High-pixel UHD startup interface changed");
        }

        for (var m : List.of(start, setParameter, requestRepeating, previewImage, markArrival, complete)) {
            module.deoptimize(m);
        }
        var current = new AtomicReference<Preview>();
        var incoming = new ThreadLocal<Preview>();
        var hooks = new ArrayList<XposedInterface.HookHandle>();
        try {
            hooks.add(module.hook(start).intercept(chain -> {
                var previous = current.get();
                Object device = chain.getThisObject();
                Object requestTag = chain.getArg(0);
                Object session = sessionField.get(device);
                Object previewBuilder = builderField.get(device);
                Looper looper = Looper.myLooper();
                boolean target = active.getAsBoolean() && requestTag != null && session != null
                        && previewBuilder != null && looper != null && "high_pixel_mode".equals(mode.get(requestTag))
                        && "rear_main".equals(lens.get(requestTag))
                        && hasUhdPreview(outputs.get(device), usage, appSize, halSize);
                if (!target) {
                    if (previous != null && previous.device == device) current.compareAndSet(previous, null);
                    return chain.proceed();
                }
                Preview preview = previous;
                if (previous == null || previous.session != session || previous.builder != previewBuilder) {
                    preview = new Preview(device, hardwareField.get(device), session, previewBuilder, requestTag, new Handler(looper),
                            (Handler) chain.getArg(2), live.getBoolean(requestTag));
                    current.set(preview);
                    module.log(Log.INFO, TAG, "High4k startup gate session=" + preview.id()
                            + " requestedLive=" + preview.requestedLive);
                } else {
                    preview.tag = requestTag;
                }
                try {
                    Object result = chain.proceed();
                    if (!Boolean.TRUE.equals(result)) current.compareAndSet(preview, null);
                    return result;
                } catch (Throwable error) {
                    current.compareAndSet(preview, null);
                    throw error;
                }
            }));
            hooks.add(module.hook(setParameter).intercept(chain -> {
                Preview preview = current.get();
                if (preview != null && preview.builder == chain.getThisObject() && liveKey.equals(chain.getArg(0))
                        && chain.getArg(1) instanceof Integer requested && !preview.ready
                        && (requested == 0 || requested == 1)) {
                    preview.requestedLive = requested == 1;
                    if (requested == 1) {
                        if (preview.held.compareAndSet(false, true)) {
                            module.log(Log.INFO, TAG, "High4k cold Live held session=" + preview.id());
                        }
                        return chain.proceed(new Object[] {chain.getArg(0), 0});
                    }
                }
                return chain.proceed();
            }));
            hooks.add(module.hook(previewImage).intercept(chain -> {
                Preview preview = current.get();
                if (preview == null || preview.ready || preview.tag != chain.getArg(0)) return chain.proceed();
                var reader = (ImageReader) chain.getArg(1);
                Object key = chain.getArg(2);
                var uhd = PhotoHighPixelUhdAdapter.UHD;
                if (reader.getWidth() != uhd.getWidth() || reader.getHeight() != uhd.getHeight()
                        || reader.getImageFormat() != ImageFormat.YUV_420_888 || !PREVIEW.equals(keyUsage.invoke(key))
                        || !uhd.equals(keySize.invoke(key))) return chain.proceed();
                incoming.set(preview);
                try {
                    return chain.proceed();
                } finally {
                    incoming.remove();
                }
            }));
            hooks.add(module.hook(markArrival).intercept(chain -> {
                Object result = chain.proceed();
                Preview preview = incoming.get();
                if (preview != null && preview == current.get() && active.getAsBoolean()
                        && preview.previewIsStable((long) chain.getArg(0))) {
                    module.log(Log.INFO, TAG, "High4k startup preview buffers session=" + preview.id()
                            + " count=" + preview.frames + " stableMs=" + preview.stableMillis()
                            + " size=3840x2160 format=35");
                    boolean queued = preview.control.post(() -> {
                        try {
                            if (!active.getAsBoolean() || preview != current.get()
                                    || preview.session != sessionField.get(preview.device)
                                    || preview.builder != builderField.get(preview.device)) return;
                            preview.ready = true;
                            if (!preview.requestedLive) return;
                            if (Boolean.TRUE.equals(setParameter.invoke(preview.builder, liveKey, 1))) {
                                requestRepeating.invoke(preview.device, preview.callback);
                            } else {
                                module.log(Log.WARN, TAG, "High4k Live parameter refused session=" + preview.id());
                            }
                        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                            module.log(Log.WARN, TAG, "High4k deferred Live request failed session=" + preview.id(), error);
                        }
                    });
                    if (!queued) current.compareAndSet(preview, null);
                }
                return result;
            }));
            hooks.add(module.hook(complete).intercept(chain -> {
                Object result = chain.proceed();
                Preview preview = current.get();
                if (preview == null || !preview.ready || preview.accepted.get()
                        || preview.session != chain.getArg(0)) return result;
                var request = (CaptureRequest) chain.getArg(1);
                var captured = (TotalCaptureResult) chain.getArg(2);
                try {
                    Long timestamp = captured.get(CaptureResult.SENSOR_TIMESTAMP);
                    if (timestamp != null && timestamp > 0 && request.getTag() == preview.tag
                            && Integer.valueOf(1).equals(request.get(liveKey))
                            && preview.accepted.compareAndSet(false, true)) {
                        module.log(Log.INFO, TAG, "High4k warm Live request accepted session=" + preview.id()
                                + " frame=" + captured.getFrameNumber());
                    }
                } catch (IllegalArgumentException | IllegalStateException error) {
                    if (preview.metadataWarning.compareAndSet(false, true)) {
                        module.log(Log.WARN, TAG, "High4k request metadata unavailable session=" + preview.id(), error);
                    }
                }
                return result;
            }));
            XposedInterface.Hooker cancel = chain -> {
                Preview preview = current.get();
                if (preview != null && preview.device == chain.getThisObject()) current.compareAndSet(preview, null);
                return chain.proceed();
            };
            hooks.add(module.hook(stop).intercept(cancel));
            hooks.add(module.hook(close).intercept(cancel));
            XposedInterface.Hooker cancelDevice = chain -> {
                Preview preview = current.get();
                if (preview != null && preview.hardware == chain.getArg(0)) current.compareAndSet(preview, null);
                return chain.proceed();
            };
            hooks.add(module.hook(onError).intercept(cancelDevice));
            hooks.add(module.hook(onDisconnected).intercept(cancelDevice));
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

    private static boolean hasUhdPreview(Object configurations, Method usage, Method app, Method hal)
            throws ReflectiveOperationException {
        if (!(configurations instanceof Map<?, ?> map)) return false;
        Size uhd = PhotoHighPixelUhdAdapter.UHD;
        for (var item : map.entrySet()) {
            Object wrapper = item.getKey();
            if (item.getValue() instanceof OutputConfiguration
                    && PREVIEW.equals(usage.invoke(wrapper)) && uhd.equals(app.invoke(wrapper))
                    && uhd.equals(hal.invoke(wrapper))) return true;
        }
        return false;
    }

    private static Field field(Class<?> owner, String name) throws NoSuchFieldException {
        var field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static Method method(Class<?> owner, String name, Class<?>... types) throws NoSuchMethodException {
        var method = owner.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method;
    }

    private static final class Preview {
        final Object device;
        final Object hardware;
        final Object session;
        final Object builder;
        final Handler control;
        final Handler callback;
        final AtomicBoolean held = new AtomicBoolean();
        final AtomicBoolean accepted = new AtomicBoolean();
        final AtomicBoolean metadataWarning = new AtomicBoolean();
        volatile Object tag;
        volatile boolean requestedLive;
        volatile boolean ready;
        private long firstTimestamp;
        private long latestTimestamp;
        private int frames;
        private boolean stable;

        Preview(Object device, Object hardware, Object session, Object builder, Object tag, Handler control,
                Handler callback, boolean requestedLive) {
            this.device = device;
            this.hardware = hardware;
            this.session = session;
            this.builder = builder;
            this.tag = tag;
            this.control = control;
            this.callback = callback;
            this.requestedLive = requestedLive;
        }

        synchronized boolean previewIsStable(long timestamp) {
            if (stable || timestamp <= latestTimestamp) return false;
            if (frames == 0) firstTimestamp = timestamp;
            latestTimestamp = timestamp;
            stable = ++frames >= WARMUP_FRAMES && timestamp - firstTimestamp >= STABLE_PREVIEW_NANOS;
            return stable;
        }

        long stableMillis() {
            return (latestTimestamp - firstTimestamp) / 1_000_000L;
        }

        String id() {
            return Integer.toHexString(System.identityHashCode(session));
        }
    }
}
