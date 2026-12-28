// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import android.content.Context;
import android.graphics.Bitmap;
import android.util.Size;
import android.widget.TextView;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.error.XposedFrameworkError;
import io.github.oshin.windowcapture.InterfaceProbe;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.json.JSONObject;

/** One video-watermark generation call, never the camera preferences, selector or saved JSON. */
final class HasselVideoAdapter implements AutoCloseable {
    private static final String MASTER = "com.oplus.ocs.ipu.watermark.masterwatermark.MasterWatermark";
    private final ThreadLocal<Frame> stack = new ThreadLocal<>();
    private XposedInterface.HookHandle creator, reader;
    private volatile boolean enabled;
    private volatile String state = "inactive";

    String state() { return state; }

    private static final class Frame {
        final Object owner;
        Frame(Object owner) { this.owner = owner; }
        boolean entered;
        boolean changed;
        String stage = "pending";
        boolean ready;
    }

    private record Api(Method generate, Method traverse, Method caller, Method factoryCaller,
                       Method getStyle, Method getYuv, Method getBitmaps, Field capture, Field source,
                       Field style, Field brand, Field gallery, Field visual, Field settings,
                       Field export, Field testPath, Field outputType, Field outputStyle) {
        boolean accepts(Object owner) throws IllegalAccessException {
            if (owner == null || owner.getClass() != source.getDeclaringClass()) return false;
            Enum<?> badge = (Enum<?>) brand.get(owner);
            return badge != null && HasselVideoPolicy.accepts((String) style.get(owner), badge.name(),
                    capture.getBoolean(owner), gallery.getBoolean(owner), visual.getBoolean(owner),
                    settings.getBoolean(owner), export.getBoolean(owner), testPath.get(owner) != null,
                    (JSONObject) source.get(owner));
        }
    }

    private static Class<?> type(ClassLoader loader, String name) throws ClassNotFoundException {
        Class<?> t = Class.forName(name, false, loader);
        if (t.getClassLoader() != loader) throw new ClassNotFoundException(name);
        return t;
    }

    private static Method instance(Class<?> owner, String name, Class<?> result, Class<?>... args)
            throws ReflectiveOperationException {
        return InterfaceProbe.method(owner.getDeclaredMethod(name, args), false, result);
    }

    private static Field field(Class<?> owner, String name, Class<?> value)
            throws ReflectiveOperationException {
        Field f = InterfaceProbe.field(owner.getDeclaredField(name), false, value);
        f.setAccessible(true);
        return f;
    }

    private static Api resolve(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> yuv = type(loader, "bt.g");
        Class<?> holder = type(loader, "bt.c");
        Class<?> brand = type(loader, "com.oplus.ocs.ipu.watermark.WatermarkConstant$FrameWatermarkStyle");
        if (!brand.isEnum()) throw new NoSuchFieldException("Frame brand");
        Class<?> params = type(loader, MASTER + "CustomParams");
        Class<?> reader = type(loader, MASTER + "JsonReader");
        Method generate = InterfaceProbe.method(type(loader, MASTER + "Creator").getDeclaredMethod(
                "createWatermarkBitmapHold", Context.class, yuv), true, holder);
        Method factoryCaller = InterfaceProbe.method(type(loader, "at.b").getDeclaredMethod("a",
                Context.class, yuv, int.class, boolean.class, type(loader, "bt.b")), true, holder);
        Method traverse = instance(reader, "traverseElements", void.class, Context.class, params,
                JSONObject.class, Size.class);
        Method caller = instance(reader, "traverseBitmapArray", void.class, Context.class, params, Size.class);
        InterfaceProbe.method(type(loader, MASTER + "ElementProcessor").getDeclaredMethod(
                "setTextPaint", Context.class, params, TextView.class, JSONObject.class, int.class),
                true, void.class);
        return new Api(generate, traverse, caller, factoryCaller,
                instance(params, "getStyleId", String.class), instance(params, "getYuvInfo", yuv),
                instance(params, "getBitmapList", Bitmap[].class), field(yuv, "P", boolean.class),
                field(yuv, "z0", JSONObject.class), field(yuv, "Q", String.class),
                field(yuv, "A0", brand), field(yuv, "g", boolean.class), field(yuv, "a", boolean.class),
                field(yuv, "c", boolean.class), field(yuv, "N0", boolean.class), field(yuv, "X", String.class),
                field(holder, "N", int.class), field(holder, "P", String.class));
    }

    synchronized HasselVideoAdapter install(XposedInterface module, ClassLoader loader)
            throws ReflectiveOperationException {
        if (!"inactive".equals(state)) throw new IllegalStateException("Already installed");
        Api api = resolve(loader);
        try {
            module.deoptimize(api.factoryCaller());
            module.deoptimize(api.caller());
            reader = module.hook(api.traverse()).intercept(chain -> traverse(chain, api));
            creator = module.hook(api.generate()).intercept(chain -> generate(chain, api));
            state = "waiting";
            enabled = true;
            return this;
        } catch (RuntimeException | LinkageError | XposedFrameworkError error) {
            close();
            throw new ReflectiveOperationException("Watermark hook unavailable", error);
        }
    }

    private Object generate(XposedInterface.Chain chain, Api api) throws Throwable {
        if (!enabled) return chain.proceed();
        Frame before = stack.get();
        Frame next = null;
        try {
            Object owner = chain.getArg(1);
            if (before == null && api.accepts(owner)) next = new Frame(owner);
        } catch (Exception | LinkageError | XposedFrameworkError ignored) { state = "unavailable"; }
        // Mask all nested creations, including a second call with the same metadata.
        stack.set(next != null ? next : new Frame(null));
        try {
            Object result = chain.proceed();
            if (next != null && enabled) {
                try {
                    boolean rendered = result != null && next.ready && next.changed
                            && api.outputType().getInt(result) == 9
                            && api.style().get(next.owner).equals(api.outputStyle().get(result));
                    state = rendered ? "rendered" : next.stage;
                } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                    state = "unavailable";
                }
            }
            return result;
        } finally {
            if (before == null) stack.remove(); else stack.set(before);
        }
    }

    private Object traverse(XposedInterface.Chain chain, Api api) throws Throwable {
        if (!enabled) return chain.proceed();
        Frame frame = stack.get();
        if (frame == null || frame.owner == null || frame.entered) return chain.proceed();
        Object[] replacement = null;
        Object params = chain.getArg(1);
        try {
            Object yuv = api.getYuv().invoke(params);
            if (yuv != frame.owner) throw new IllegalStateException("Unrelated watermark");
            frame.entered = true;
            var plan = HasselVideoPolicy.inspect(api.capture().getBoolean(yuv),
                    (String) api.getStyle().invoke(params), (JSONObject) api.source().get(yuv),
                    (JSONObject) chain.getArg(2));
            frame.stage = plan.stage().name();
            if (plan.replacement() != null) {
                Object[] args = chain.getArgs().toArray();
                args[2] = plan.replacement();
                replacement = args;
            }
        } catch (Exception | LinkageError | XposedFrameworkError ignored) { frame.stage = "unavailable"; }
        // Invoke the host once, including when its own code throws. No retry after a partial draw.
        frame.changed = replacement != null && enabled;
        Object result = frame.changed ? chain.proceed(replacement) : chain.proceed();
        try {
            Bitmap[] list = (Bitmap[]) api.getBitmaps().invoke(params);
            frame.ready = list != null && list.length > 4 && list[4] != null && !list[4].isRecycled();
        } catch (Exception | LinkageError ignored) { frame.ready = false; }
        return result;
    }

    @Override public synchronized void close() {
        enabled = false;
        state = "closed";
        unhook(creator);
        unhook(reader);
        creator = reader = null;
    }

    private static void unhook(XposedInterface.HookHandle hook) {
        if (hook == null) return;
        try { hook.unhook(); }
        catch (RuntimeException | LinkageError | XposedFrameworkError ignored) {
            // A retained callback always checks enabled before applying a replacement.
        }
    }
}
