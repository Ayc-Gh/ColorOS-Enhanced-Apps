// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import android.content.Context;
import android.util.Size;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.error.XposedFrameworkError;
import io.github.oshin.windowcapture.InterfaceProbe;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.function.BooleanSupplier;

/** The camera drops the ordinary Live Photo flag while converting to bt.g. Check it upstream. */
final class HasselFrameScope {
    private static final String WATERMARK = "com.oplus.ocs.camera.ipuapi.process.watermark.";
    private static final Object EXCLUDED = new Object();
    private final ThreadLocal<Object> owner = new ThreadLocal<>();
    private final Method build, process, kind, capture;
    private final Field live, mode, tenBit, quick, stage;

    private static Class<?> host(ClassLoader loader, String name) throws ClassNotFoundException {
        Class<?> type = Class.forName(name, false, loader);
        if (type.getClassLoader() != loader) throw new ClassNotFoundException(name);
        return type;
    }

    HasselFrameScope(ClassLoader loader, Class<?> info, Class<?> hold)
            throws ReflectiveOperationException {
        Class<?> parameter = host(loader, WATERMARK + "entity.WatermarkProcessParameter");
        build = InterfaceProbe.method(host(loader, WATERMARK + "util.WatermarkUtil").getDeclaredMethod(
                "buildHold", parameter, info, Context.class, Size.class, Size.class, boolean.class), true, hold);
        process = InterfaceProbe.method(host(loader, WATERMARK + "WatermarkProcessUnit").getDeclaredMethod(
                "processImage", parameter, host(loader, "com.oplus.ocs.camera.ipuapi.process.ProcessConfig")),
                false, host(loader, WATERMARK + "result.WatermarkProcessResult"));
        kind = InterfaceProbe.method(parameter.getDeclaredMethod("getWatermarkType"), false, int.class);
        capture = InterfaceProbe.method(parameter.getDeclaredMethod("isCaptureModeType"), false, boolean.class);
        live = InterfaceProbe.field(parameter.getDeclaredField("mbIsLivePhotoOpen"), false, boolean.class);
        live.setAccessible(true);
        mode = InterfaceProbe.field(info.getField("e"), false, String.class);
        tenBit = InterfaceProbe.field(info.getField("n"), false, boolean.class);
        quick = InterfaceProbe.field(info.getField("h"), false, boolean.class);
        stage = InterfaceProbe.field(info.getField("Z"), false, int.class);
    }

    boolean owns(Object info) {
        return info != null && owner.get() == info;
    }

    XposedInterface.HookHandle install(XposedInterface module, BooleanSupplier armed) {
        module.deoptimize(process);
        return module.hook(build).intercept(chain -> {
            if (!armed.getAsBoolean()) return chain.proceed();
            Object parent = owner.get();
            Object allowed = EXCLUDED;
            try {
                Object request = chain.getArg(0);
                Object info = chain.getArg(1);
                if (parent == null && request != null && info != null && Boolean.FALSE.equals(chain.getArg(5))
                        && Integer.valueOf(HasselFramePolicy.MASTER).equals(kind.invoke(request))
                        && Boolean.TRUE.equals(capture.invoke(request))
                        && HasselFramePolicy.normal((String) mode.get(info), live.getBoolean(request),
                                tenBit.getBoolean(info), quick.getBoolean(info), stage.getInt(info))) {
                    allowed = info;
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError | XposedFrameworkError ignored) {
                // Unknown or incomplete input takes the unmodified OEM path.
            }
            owner.set(allowed);
            try {
                return chain.proceed();
            } finally {
                if (parent == null) owner.remove();
                else owner.set(parent);
            }
        });
    }
}
