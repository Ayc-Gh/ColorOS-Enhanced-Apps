// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import android.content.res.Resources;
import android.util.Log;
import android.util.Size;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/** Exposes the native rear-main 50 MP Live Photo route with the selected motion resolution. */
final class PhotoHighPixelLiveAdapter {
    private static final String TAG = "ColorOSEnhance-HighPixelLive";
    private static final String MODE = "high_pixel_mode";
    private static final String REAR_MAIN = "rear_main";
    private static final String FEATURE = "com.oplus.camera.feature.live_photo";
    private static final String OPTION = "pref_live_photo_key";
    private static final String SUPPORT = "com.oplus.camera.high.pixel.mode.4k.live.support";
    private static final String PREVIEW_SIZE = "com.oplus.high.livephoto.back.previewsize";
    private static final Size STOCK_PREVIEW = new Size(1920, 1440);
    private static final String PROTOBUF = "com.oplus.ocs.camera.configure.ProtobufFeatureConfig$";

    private PhotoHighPixelLiveAdapter() { }

    static void install(XposedModule module, ClassLoader loader) throws ReflectiveOperationException {
        install(module, loader, false);
    }

    static void install(XposedModule module, ClassLoader loader, boolean useUhd)
            throws ReflectiveOperationException {
        var config = Class.forName("com.oplus.camera.configure.CameraConfig", false, loader);
        var baseMode = Class.forName("com.oplus.camera.module.BaseMode", false, loader);
        var highPixel = Class.forName("im.e0", false, loader);
        var configure = Class.forName("com.oplus.ocs.camera.configure.CameraConfigure", false, loader);
        var featureTable = Class.forName(PROTOBUF + "FeatureTable", false, loader);
        var feature = Class.forName(PROTOBUF + "Feature", false, loader);
        var cameraTypeTable = Class.forName(PROTOBUF + "CameraTypeFeatureTable", false, loader);
        var modeTable = Class.forName(PROTOBUF + "ModeFeatureTable", false, loader);
        var cameraFeatureTable = Class.forName(PROTOBUF + "CameraFeatureTable", false, loader);
        var strings = Class.forName("com.oplus.camera.R$string", false, loader);
        var arrays = Class.forName("com.oplus.camera.R$array", false, loader);

        var lookup = config.getDeclaredMethod("d", String.class, boolean.class, boolean.class);
        var booleanValue = config.getDeclaredMethod("getConfigBooleanValue", String.class);
        var sizeLookup = config.getDeclaredMethod("x", String.class);
        var highPixelGate = baseMode.getDeclaredMethod("Zi");
        var supports = highPixel.getDeclaredMethod("getSupportFunction", String.class);
        var preview = highPixel.getDeclaredMethod("E2");
        var fallbackPreview = highPixel.getDeclaredMethod("ha", Size.class);
        var registry = configure.getDeclaredMethod("initFeatureTable", featureTable);
        var getText = Resources.class.getDeclaredMethod("getText", int.class);
        var obtainArray = Resources.class.getDeclaredMethod("obtainTypedArray", int.class);
        int highPixelHint = strings.getField("camera_high_pixel_live_photo").getInt(null);
        int liveHint = strings.getField("camera_live_photo").getInt(null);
        var normalIcons = Map.of(
                arrays.getField("live_photo_icons_4k").getInt(null), arrays.getField("live_photo_icons").getInt(null),
                arrays.getField("livephoto_lottie_animation_icons_4k").getInt(null),
                arrays.getField("livephoto_lottie_animation_icons").getInt(null));
        if (lookup.getReturnType() != boolean.class || booleanValue.getReturnType() != boolean.class
                || highPixelGate.getReturnType() != boolean.class || supports.getReturnType() != boolean.class
                || sizeLookup.getReturnType() != Size.class || preview.getReturnType() != Size.class
                || fallbackPreview.getReturnType() != Size.class) {
            throw new NoSuchMethodException("High-pixel Live Photo interface changed");
        }

        for (var method : new Method[]{lookup, booleanValue, sizeLookup, highPixelGate, supports, preview,
                fallbackPreview}) {
            module.deoptimize(method);
        }

        var installed = new AtomicBoolean();
        var registryAvailable = new AtomicBoolean(true);
        var registryLogged = new AtomicBoolean();
        // Keep the native dynamic reconfigure setting and supply the selected preview only when absent.
        XposedInterface.Hooker flags = chain -> {
            Object key = chain.getArg(0);
            if (installed.get() && registryAvailable.get() && SUPPORT.equals(key)) {
                return true;
            }
            return chain.proceed();
        };

        var hooks = new ArrayList<XposedInterface.HookHandle>();
        try {
            hooks.add(module.hook(lookup).intercept(flags));
            hooks.add(module.hook(booleanValue).intercept(flags));
            hooks.add(module.hook(sizeLookup).intercept(chain -> {
                Object nativeSize = chain.proceed();
                if (installed.get() && registryAvailable.get() && nativeSize == null
                        && PREVIEW_SIZE.equals(chain.getArg(0))) {
                    return useUhd ? PhotoHighPixelUhdAdapter.UHD : STOCK_PREVIEW;
                }
                return nativeSize;
            }));
            // The native high-pixel Live branch uses 4K labels and icons for every stream size.
            hooks.add(module.hook(getText).intercept(chain -> {
                if (!useUhd && installed.get() && registryAvailable.get() && Integer.valueOf(highPixelHint).equals(chain.getArg(0))
                        && cameraResource((Resources) chain.getThisObject(), highPixelHint)) {
                    return chain.proceed(new Object[]{liveHint});
                }
                return chain.proceed();
            }));
            hooks.add(module.hook(obtainArray).intercept(chain -> {
                int id = (Integer) chain.getArg(0);
                Integer replacement = normalIcons.get(id);
                if (!useUhd && replacement != null && installed.get() && registryAvailable.get()
                        && cameraResource((Resources) chain.getThisObject(), id)) {
                    return chain.proceed(new Object[]{replacement});
                }
                return chain.proceed();
            }));
            hooks.add(module.hook(registry).intercept(chain -> {
                if (!installed.get() || !registryAvailable.get()) return chain.proceed();
                Object original = chain.getArg(0);
                if (original == null) return chain.proceed();
                Object patched;
                try {
                    patched = addRearMainRows(original, feature, cameraTypeTable, modeTable, cameraFeatureTable);
                } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                    if (registryAvailable.getAndSet(false)) {
                        module.log(Log.WARN, TAG, "High-pixel Live Photo feature table unavailable", error);
                    }
                    return chain.proceed();
                }
                if (registryLogged.compareAndSet(false, true)) {
                    module.log(Log.INFO, TAG, "High-pixel rear-main Live Photo feature table ready");
                }
                return patched == original ? chain.proceed() : chain.proceed(new Object[]{patched});
            }));
            hooks.addAll(PhotoHighPixelStillSize.install(module, loader,
                    () -> installed.get() && registryAvailable.get()));
            if (useUhd) {
                hooks.addAll(PhotoHighPixelUhdAdapter.install(module, loader,
                        () -> installed.get() && registryAvailable.get()));
                hooks.addAll(PhotoHighPixelUhdStartup.install(module, loader,
                        () -> installed.get() && registryAvailable.get()));
            }
            installed.set(true);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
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

    private static boolean cameraResource(Resources resources, int id) {
        try {
            return "com.oplus.camera".equals(resources.getResourcePackageName(id));
        } catch (Resources.NotFoundException error) {
            return false;
        }
    }

    private static Object addRearMainRows(Object original, Class<?> feature, Class<?> cameraTypeTable,
            Class<?> modeTable, Class<?> cameraFeatureTable) throws ReflectiveOperationException {
        Object builder = call(original, "toBuilder");
        var pool = new ArrayList<Object>((List<?>) call(original, "getStrPoolList"));
        Object camera = call(original, "getCameraFeatureTable");
        Object mode = ((Map<?, ?>) call(camera, "getModeFeatureTablesMap")).get(MODE);
        int rearId = pool.indexOf(REAR_MAIN);
        if (mode == null || rearId < 0) throw new IllegalStateException("High Pixel rear_main is absent");
        Object rear = ((Map<?, ?>) call(mode, "getCameraTypeFeatureTablesMap")).get(rearId);
        if (rear == null) throw new IllegalStateException("High Pixel rear_main table is absent");

        var nativeRows = (List<?>) call(rear, "getFeatureListList");
        var existingKeys = new HashSet<>();
        for (Object row : nativeRows) {
            existingKeys.add(pool.get((Integer) call(row, "getFeatureKeyNameIndex")));
        }
        Object rearBuilder = call(rear, "toBuilder");
        int added = 0;
        for (String key : List.of(FEATURE, OPTION)) {
            if (existingKeys.contains(key)) continue;
            Object row = feature.getMethod("newBuilder").invoke(null);
            set(row, "FeatureName", FEATURE, builder, pool);
            set(row, "FeatureKeyName", key, builder, pool);
            set(row, "FeatureValueRange", "[on,off]", builder, pool);
            set(row, "FeatureDefaultValue", "off", builder, pool);
            set(row, "EntryType", "main_menu", builder, pool);
            set(row, "FeatureValueType", "string", builder, pool);
            call(rearBuilder, "addFeatureList", new Class<?>[]{feature}, call(row, "build"));
            added++;
        }
        if (added == 0) return original;

        Object rearResult = call(rearBuilder, "build");
        var resultRows = (List<?>) call(rearResult, "getFeatureListList");
        if (resultRows.size() != nativeRows.size() + added
                || !resultRows.subList(0, nativeRows.size()).equals(nativeRows)) {
            throw new IllegalStateException("Native High Pixel rear_main rows changed");
        }
        Object modeBuilder = call(mode, "toBuilder");
        call(modeBuilder, "putCameraTypeFeatureTables", new Class<?>[]{int.class, cameraTypeTable},
                rearId, rearResult);
        Object cameraBuilder = call(camera, "toBuilder");
        call(cameraBuilder, "putModeFeatureTables", new Class<?>[]{String.class, modeTable},
                MODE, call(modeBuilder, "build"));
        call(builder, "setCameraFeatureTable", new Class<?>[]{cameraFeatureTable}, call(cameraBuilder, "build"));
        return call(builder, "build");
    }

    private static void set(Object row, String field, String value, Object builder, List<Object> pool)
            throws ReflectiveOperationException {
        int index = pool.indexOf(value);
        if (index < 0) {
            index = pool.size();
            call(builder, "addStrPool", new Class<?>[]{String.class}, value);
            pool.add(value);
        }
        call(row, "set" + field + "Index", new Class<?>[]{int.class}, index);
    }

    private static Object call(Object receiver, String method) throws ReflectiveOperationException {
        return call(receiver, method, new Class<?>[0]);
    }

    private static Object call(Object receiver, String method, Class<?>[] args, Object... values)
            throws ReflectiveOperationException {
        return receiver.getClass().getMethod(method, args).invoke(receiver, values);
    }
}
