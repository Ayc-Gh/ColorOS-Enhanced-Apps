// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import static io.github.oshin.windowcapture.KeyboardBlurPolicy.requireField;
import static io.github.oshin.windowcapture.KeyboardBlurPolicy.requireMethod;
import static io.github.oshin.windowcapture.KeyboardStyle.Option.*;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.Log;
import io.github.libxposed.api.XposedModule;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/** Only the two separate OEM passes around the buffered keys. Never the whole input view. */
final class KeyboardEdges {
    private static final String COUI = "com.coui.appcompat.shadowedge.";
    private static final String BASE = "com.oplus.keyboard.base.util.";
    private final ThreadLocal<Frame> active = new ThreadLocal<>();
    private Paint layer;
    private int lastGain;
    boolean lightReady, shadowReady;

    record Frame(Canvas canvas, KeyboardStyle style) {}

    Frame enter(Canvas canvas, KeyboardStyle style) {
        Frame previous = active.get();
        active.set(new Frame(canvas, style));
        return previous;
    }
    void exit(Frame previous) {
        if (previous == null) active.remove();
        else active.set(previous);
    }

    KeyboardEdges(XposedModule module, ClassLoader loader, KeyboardHost host) {
        try {
            highlights(module, loader, host);
            lightReady = true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            module.log(Log.WARN, "CTOOL-KeyboardBlur", "Key edge unavailable", unavailable);
        }
        try {
            shadows(module, loader, host);
            shadowReady = true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            module.log(Log.WARN, "CTOOL-KeyboardBlur", "Key shadow unavailable", unavailable);
        }
    }

    private static Method draw(Class<?> owner) throws NoSuchMethodException {
        return requireMethod(owner, "b", true, void.class, Canvas.class, List.class, boolean.class);
    }

    private void shadows(XposedModule module, ClassLoader loader, KeyboardHost host) throws ReflectiveOperationException {
        Class<?> outer = Class.forName(BASE + host.name("r", "s"), false, loader);
        Field finalPaint = requireField(outer, "d", true, Paint.class);
        module.hook(draw(outer)).intercept(chain -> {
            Frame frame = active.get();
            if (frame == null || frame.canvas() != chain.getArg(0) || !Boolean.TRUE.equals(chain.getArg(2)))
                return chain.proceed();
            int gain = frame.style().or(SHADOW, 100);
            if (gain == 100) return chain.proceed();
            if (gain < 100) {
                Paint ink;
                try { ink = (Paint) finalPaint.get(null); }
                catch (IllegalAccessException | LinkageError | RuntimeException error) { return chain.proceed(); }
                if (ink == null) return chain.proceed();
                int before = ink.getAlpha();
                try {
                    ink.setAlpha(Math.round(before * gain / 100f));
                    return chain.proceed();
                } finally { ink.setAlpha(before); }
            }
            // Source masks are ALPHA_8. Increase their composed coverage without changing the cache.
            Canvas canvas = frame.canvas();
            if (layer == null || lastGain != gain) {
                layer = KeyboardDrawing.shadowLayer(gain);
                lastGain = gain;
            }
            int mark;
            try { mark = canvas.saveLayer(null, layer); }
            catch (RuntimeException failure) { return chain.proceed(); }
            try { return chain.proceed(); }
            finally { canvas.restoreToCount(mark); }
        });
    }

    private void highlights(XposedModule module, ClassLoader loader, KeyboardHost host) throws ReflectiveOperationException {
        Class<?> edges = Class.forName(BASE + host.name("s", "t"), false, loader);
        Class<?> drawable = Class.forName(COUI + "COUIShadowEdgeDrawable", false, loader);
        Class<?> shader = Class.forName(COUI + "ShadowEdgeShader", false, loader);
        Field shared = requireField(edges, "a", true, drawable);
        Field program = requireField(drawable, "mShader", false, shader);
        Field alpha = requireField(shader, "mLineAlpha", false, float.class);
        Method set = requireMethod(shader, "setLineAlpha", false,
                Class.forName(COUI + "IShadowEdgeEffect", false, loader), float.class);
        module.hook(draw(edges)).intercept(chain -> {
            Frame frame = active.get();
            if (frame == null || frame.canvas() != chain.getArg(0)
                    || !Boolean.TRUE.equals(chain.getArg(2)) || !frame.canvas().isHardwareAccelerated())
                return chain.proceed();
            int gain = frame.style().or(HIGHLIGHT, 100);
            if (gain == 100 || !lightReady) return chain.proceed();
            Object target;
            float before;
            try {
                target = program.get(shared.get(null));
                before = alpha.getFloat(target);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return chain.proceed();
            }
            if (!Float.isFinite(before)) return chain.proceed();
            try {
                try { set.invoke(target, before * gain / 100f); }
                catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { /* Stock draw. */ }
                return chain.proceed();
            } finally {
                try { set.invoke(target, before); }
                catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                    lightReady = false;
                }
            }
        });
    }
}
