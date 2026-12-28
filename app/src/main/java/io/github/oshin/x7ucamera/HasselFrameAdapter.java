// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import android.content.Context;
import android.graphics.Bitmap;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.error.XposedFrameworkError;
import io.github.oshin.windowcapture.InterfaceProbe;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Camera 7.006.432. Scope background reads to the OEM construction of a new hold. */
final class HasselFrameAdapter implements AutoCloseable {
    private static final String MASTER = "com.oplus.ocs.ipu.watermark.masterwatermark.MasterWatermark";
    private final XposedInterface module;
    private final ClassLoader loader;
    private final ThreadLocal<Attempt> active = new ThreadLocal<>();
    private XposedInterface.HookHandle getter, creator, builder;
    private volatile boolean enabled;
    private volatile String state = "inactive";

    private static final class Attempt {
        final Object info;
        final String style;
        Object selected;

        Attempt(Object info, String style) {
            this.info = info;
            this.style = style;
        }
    }

    HasselFrameAdapter(XposedInterface module, ClassLoader loader) {
        this.module = module;
        this.loader = loader;
    }

    String state() {
        return state;
    }

    private boolean armed() {
        String current = state;
        return enabled && ("waiting".equals(current) || "requested".equals(current));
    }

    private Class<?> type(String name) throws ClassNotFoundException {
        return Class.forName(name, false, loader);
    }

    private static Field field(Class<?> owner, String name, Class<?> result)
            throws ReflectiveOperationException {
        return InterfaceProbe.field(owner.getField(name), false, result);
    }

    private static Method read(Class<?> owner, String name, Class<?> result)
            throws ReflectiveOperationException {
        return InterfaceProbe.method(owner.getDeclaredMethod(name), false, result);
    }

    synchronized HasselFrameAdapter install() throws ReflectiveOperationException {
        if (!"inactive".equals(state)) throw new IllegalStateException("Already installed");
        Class<?> info = type("bt.g"), hold = type("bt.c"), params = type(MASTER + "CustomParams");
        Class<?> brand = type("com.oplus.ocs.ipu.watermark.WatermarkConstant$FrameWatermarkStyle");
        if (!brand.isEnum()) throw new NoSuchFieldException("Frame brand");
        HasselFrameScope scope = new HasselFrameScope(loader, info, hold);
        Method dispatch = InterfaceProbe.method(type("at.b").getDeclaredMethod("a", Context.class,
                info, int.class, boolean.class, type("bt.b")), true, hold);
        Method create = InterfaceProbe.method(type(MASTER + "Creator").getDeclaredMethod(
                "createWatermarkBitmapHold", Context.class, info), true, hold);
        Method background = read(params, "getBackgroundType", int.class);
        Method owner = read(params, "getYuvInfo", info);
        Method id = read(params, "getStyleId", String.class);
        Method color = read(params, "getBackgroundColor", String.class);
        Method path = read(params, "getBackgroundPath", String.class);
        Method card = read(params, "isColorEnable", boolean.class);
        Method layers = read(params, "getBitmapList", Bitmap[].class);
        Field frame = field(info, "A0", brand), style = field(info, "Q", String.class);
        Field capture = field(info, "P", boolean.class), gallery = field(info, "g", boolean.class);
        Field visual = field(info, "a", boolean.class), settings = field(info, "c", boolean.class);
        Field export = field(info, "N0", boolean.class), test = field(info, "X", String.class);
        Field kind = field(hold, "N", int.class), resultType = field(hold, "D", int.class);
        Field resultStyle = field(hold, "P", String.class);
        try {
            builder = scope.install(module, this::armed);
            module.deoptimize(dispatch);
            module.deoptimize(create);
            getter = module.hook(background).intercept(chain -> {
                Object original = chain.proceed();
                if (!armed()) return original;
                Attempt a = active.get();
                if (a == null || a.info == null
                        || !(original instanceof Integer value) || value != HasselFramePolicy.SOLID)
                    return original;
                Object target = chain.getThisObject();
                try {
                    // OEM diagnostic toString() can read the getter before the real copy.
                    if (target != null && (a.selected == null || a.selected == target)
                            && target.getClass() == params && owner.invoke(target) == a.info
                            && HasselFramePolicy.matches(a.style, (String) id.invoke(target), value,
                            (String) color.invoke(target), (String) path.invoke(target),
                            (boolean) card.invoke(target), (Object[]) layers.invoke(target)) && armed()) {
                        a.selected = target;
                        return HasselFramePolicy.BLUR;
                    }
                } catch (ReflectiveOperationException | RuntimeException | LinkageError
                        | XposedFrameworkError unavailable) {
                    state = "unavailable";
                }
                return original;
            });
            creator = module.hook(create).intercept(chain -> {
                if (!armed()) return chain.proceed();
                Attempt parent = active.get();
                Attempt attempt = new Attempt(null, null);
                try {
                    Object source = chain.getArg(1);
                    if (parent == null && scope.owns(source) && source.getClass() == info) {
                        String name = (String) style.get(source);
                        Enum<?> vendor = (Enum<?>) frame.get(source);
                        if (vendor != null && HasselFramePolicy.accepts(name, vendor.name(),
                                capture.getBoolean(source), gallery.getBoolean(source),
                                visual.getBoolean(source), settings.getBoolean(source),
                                export.getBoolean(source), test.get(source) != null))
                            attempt = new Attempt(source, name);
                    }
                } catch (ReflectiveOperationException | RuntimeException | LinkageError
                        | XposedFrameworkError unavailable) {
                    state = "unavailable";
                }
                // Nested calls cannot borrow the outer request, even with the same YUV owner.
                active.set(attempt);
                Object out;
                try {
                    out = chain.proceed();
                } finally {
                    if (parent == null) active.remove();
                    else active.set(parent);
                }
                if (attempt.selected != null && armed()) {
                    try {
                        if (out != null && out.getClass() == hold
                                && kind.getInt(out) == HasselFramePolicy.MASTER
                                && resultType.getInt(out) == HasselFramePolicy.BLUR
                                && attempt.style.equals(resultStyle.get(out))) state = "requested";
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError
                            | XposedFrameworkError unavailable) {
                        state = "unavailable";
                    }
                }
                return out;
            });
            state = "waiting";
            enabled = true;
            return this;
        } catch (RuntimeException | LinkageError | XposedFrameworkError failure) {
            close();
            throw new ReflectiveOperationException("Frame hook unavailable", failure);
        }
    }

    @Override public synchronized void close() {
        enabled = false;
        state = "closed";
        unhook(creator);
        unhook(getter);
        unhook(builder);
        getter = creator = builder = null;
    }

    private static void unhook(XposedInterface.HookHandle handle) {
        if (handle == null) return;
        try {
            handle.unhook();
        } catch (RuntimeException | LinkageError | XposedFrameworkError ignored) {
            // A surviving hook checks the inactive state before changing any return value.
        }
    }
}
