// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import static io.github.oshin.windowcapture.KeyboardBlurPolicy.requireField;
import static io.github.oshin.windowcapture.KeyboardBlurPolicy.requireMethod;
import static io.github.oshin.windowcapture.KeyboardStyle.Option.*;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.widget.TextView;
import io.github.libxposed.api.XposedModule;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Supplier;

/** OEM body.t.f draws a key into either the full buffer or a single dirty rectangle. */
final class KeyboardKeys {
    private static final String BASE = "com.oplus.keyboard.";
    private static final String TAG = "ColorOSEnhance-KeyboardBlur";
    private final XposedModule module;
    private final Supplier<KeyboardStyle> current;
    private final ThreadLocal<Pass> key = new ThreadLocal<>();
    private final Map<View, KeyboardStyle> rendered = new WeakHashMap<>();
    private final Method dirty;
    private volatile boolean installed;
    private ColorFilter textFilter;
    private int textColor = KeyboardStyle.NATIVE;
    boolean capReady, iconReady, textReady, popupReady;
    final KeyboardEdges edges;

    private static final class Pass {
        final View owner;
        final KeyboardStyle style;
        boolean cap;
        Drawable icon;
        Pass(View owner, KeyboardStyle style) { this.owner = owner; this.style = style; }
    }

    KeyboardKeys(XposedModule module, ClassLoader loader, Supplier<KeyboardStyle> current)
            throws ReflectiveOperationException {
        this.module = module;
        this.current = current;
        Class<?> body = Class.forName(BASE + "input.view.body.t", false, loader);
        Class<?> entity = Class.forName(BASE + "base.entity.f", false, loader);
        if (!View.class.isAssignableFrom(body)) throw new NoSuchMethodException("Keyboard body");
        dirty = requireMethod(body, "r", false, void.class);
        Method render = requireMethod(body, "onDraw", false, void.class, Canvas.class);
        Method drawKey = requireMethod(body, "f", false, void.class, Canvas.class, entity);
        module.deoptimize(render);
        module.deoptimize(drawKey);
        module.deoptimize(requireMethod(body, "drawBufferedContent", false, void.class, Canvas.class));
        module.deoptimize(requireMethod(body, "E", false, void.class, entity));
        edges = new KeyboardEdges(module, loader);
        try {
            installCaps(loader, body, entity);
            capReady = true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            module.log(Log.WARN, TAG, "Optional key face adapter unavailable", unavailable);
        }
        try {
            installIcons(loader, entity);
            iconReady = true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            module.log(Log.WARN, TAG, "Optional key icon adapter unavailable", unavailable);
        }
        try {
            installPopup(loader);
            popupReady = true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            module.log(Log.WARN, TAG, "Optional key preview adapter unavailable", unavailable);
        }
        Field main = null, secondary = null;
        try {
            main = requireField(body, "h", false, Paint.class);
            secondary = requireField(body, "i", false, Paint.class);
            textReady = true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            module.log(Log.WARN, TAG, "Optional key text adapter unavailable", unavailable);
        }
        Field letters = main, alternate = secondary;
        module.hook(render).intercept(chain -> {
            if (!installed || Looper.myLooper() != Looper.getMainLooper()
                    || !(chain.getThisObject() instanceof View view)) return chain.proceed();
            KeyboardStyle style = current.get();
            KeyboardStyle last = rendered.put(view, style);
            if ((style.keys() || last != null && last.keys()) && !style.equals(last)) invalidate(view);
            if (!style.edges() || !(chain.getArg(0) instanceof Canvas canvas))
                return chain.proceed();
            KeyboardEdges.Frame previous = edges.enter(canvas, style);
            try { return chain.proceed(); }
            finally { edges.exit(previous); }
        });
        module.hook(drawKey).intercept(chain -> {
            if (!installed || Looper.myLooper() != Looper.getMainLooper()
                    || !(chain.getThisObject() instanceof View view)) return chain.proceed();
            KeyboardStyle style = current.get();
            if (!style.keys()) return chain.proceed();
            Pass previous = key.get();
            key.set(new Pass(view, style));
            try {
                if (!textReady || !style.has(TEXT)) return chain.proceed();
                int color = style.get(TEXT);
                if (textColor != color) {
                    textFilter = KeyboardDrawing.tint(color);
                    textColor = color;
                }
                try (var normal = text(letters, view); var other = text(alternate, view)) {
                    return chain.proceed();
                }
            } finally {
                if (previous == null) key.remove();
                else key.set(previous);
            }
        });
        installed = true;
    }

    private KeyboardDrawing.TextTint text(Field field, View view) {
        try {
            return field.get(view) instanceof Paint paint ? new KeyboardDrawing.TextTint(paint, textFilter) : null;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    // The stock press preview covers the key face. The long-press menu shares
    // this background class, so match the short-press parent on both views.
    private void installPopup(ClassLoader loader) throws ReflectiveOperationException {
        String views = BASE + "input.view.";
        Class<?> bubble = Class.forName(views + "custom.b", false, loader).asSubclass(View.class);
        Class<?> background = Class.forName(views + "custom.h", false, loader).asSubclass(View.class);
        Class<?> letter = Class.forName(views + "CenterCOUITextView", false, loader).asSubclass(TextView.class);
        Field fill = requireField(background, "a", false, Paint.class);
        Field cache = requireField(background, "v", false, String.class);
        Method shape = requireMethod(background, "onDraw", false, void.class, Canvas.class);
        Method caption = requireMethod(letter, "onDraw", false, void.class, Canvas.class);
        module.hook(shape).intercept(chain -> {
            if (!installed || !popupReady || Looper.myLooper() != Looper.getMainLooper()
                    || !(chain.getThisObject() instanceof View view) || !bubble.isInstance(view.getParent()))
                return chain.proceed();
            int rgb = current.get().get(PRESSED);
            if (rgb == KeyboardStyle.NATIVE) return chain.proceed();
            Paint paint;
            try { paint = (Paint) fill.get(view); }
            catch (ReflectiveOperationException | RuntimeException ignored) { paint = null; }
            if (paint == null || !expirePopup(cache, view)) return chain.proceed();
            int original = paint.getColor();
            try {
                paint.setColor(KeyboardStyle.rgb(original, rgb));
                return chain.proceed();
            } finally {
                paint.setColor(original);
                // Do not let an unselected editor reuse the tinted bitmap.
                expirePopup(cache, view);
            }
        });
        module.hook(caption).intercept(chain -> {
            if (!installed || !popupReady || Looper.myLooper() != Looper.getMainLooper()
                    || !(chain.getThisObject() instanceof TextView view) || !bubble.isInstance(view.getParent()))
                return chain.proceed();
            int rgb = current.get().get(TEXT);
            if (rgb == KeyboardStyle.NATIVE) return chain.proceed();
            try (var tint = new KeyboardDrawing.TextTint(view.getPaint(), KeyboardDrawing.tint(rgb))) {
                return chain.proceed();
            }
        });
    }

    // h.c resets this bitmap cache key to the empty string on each new press.
    private static boolean expirePopup(Field cache, View background) {
        try {
            cache.set(background, "");
            return true;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return false;
        }
    }

    private void installCaps(ClassLoader loader, Class<?> body, Class<?> entity) throws ReflectiveOperationException {
        Class<?> theme = Class.forName(BASE + "base.theme.b", false, loader);
        Method provider = requireMethod(body, "h", true, Drawable.class, entity, boolean.class);
        Method opacity = requireMethod(theme, "t", false, Float.class);
        module.hook(provider).intercept(chain -> {
            Object stock = chain.proceed();
            Pass pass = key.get();
            if (pass == null || !capReady || !(stock instanceof Drawable face)) return stock;
            pass.cap = false;
            try {
                Drawable copy = KeyboardDrawing.cap(face, pass.owner.getResources(), pass.style,
                        Boolean.TRUE.equals(chain.getArg(1)));
                if (copy != null) {
                    pass.cap = true;
                    return copy;
                }
            } catch (RuntimeException | LinkageError ignored) {
                // A new OEM drawable shape does not affect other visual controls.
            }
            return stock;
        });
        module.hook(opacity).intercept(chain -> {
            Object stock = chain.proceed();
            Pass pass = key.get();
            if (pass == null || !pass.cap) return stock;
            pass.cap = false;
            return pass.style.has(OPACITY) ? Float.valueOf(pass.style.get(OPACITY) / 100f) : stock;
        });
    }

    private void installIcons(ClassLoader loader, Class<?> entity) throws ReflectiveOperationException {
        Class<?> theme = Class.forName("com.bumptech.glide.d", false, loader);
        Method provider = requireMethod(entity, "b", false, Drawable.class);
        Method tint = requireMethod(theme, "m", true, void.class, Drawable.class, Integer.class, Float.class);
        module.hook(provider).intercept(chain -> {
            return isolateIcon(chain.proceed());
        });
        module.hook(tint).intercept(chain -> {
            Pass pass = key.get();
            if (pass == null || pass.icon == null || pass.icon != chain.getArg(0)) return chain.proceed();
            int nativeColor = chain.getArg(1) instanceof Integer color ? color : 0xff000000;
            int rgb = KeyboardStyle.rgb(nativeColor, pass.style.get(ICON));
            return chain.proceed(new Object[]{pass.icon, rgb, chain.getArg(2)});
        });
        try {
            Class<?> mode = Class.forName(BASE + "base.theme.enums.ThemeCompatMode", false, loader);
            Method language = requireMethod(theme, "S", true, Drawable.class, String.class, mode);
            Class<?> body = Class.forName(BASE + "input.view.body.t", false, loader);
            module.deoptimize(requireMethod(body, "e", false, void.class, Canvas.class, entity));
            module.hook(language).intercept(chain -> {
                Object result = chain.proceed();
                Object role = chain.getArg(0);
                return "icLangKeyGlobe".equals(role) || "icLangKeyConnector".equals(role)
                        ? isolateIcon(result) : result;
            });
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
            // Other keyboard versions may not use the separate language key resources.
        }
    }

    private Object isolateIcon(Object stock) {
        Pass pass = key.get();
        if (pass == null || !iconReady || !pass.style.has(ICON) || !(stock instanceof Drawable icon))
            return stock;
        try {
            pass.icon = KeyboardDrawing.copy(icon, pass.owner.getResources());
            if (pass.icon != null) {
                // The stock tint utility is skipped on themes with a null icon color.
                pass.icon.setTint(0xff000000 | pass.style.get(ICON));
                return pass.icon;
            }
        } catch (RuntimeException | LinkageError ignored) {
            pass.icon = null;
        }
        return stock;
    }

    // Clear the OEM bitmap dirty region. A plain invalidate() would reuse the tinted image.
    void refresh() {
        for (View view : rendered.keySet().toArray(new View[0])) if (view != null) invalidate(view);
        rendered.replaceAll((view, previous) -> current.get());
    }

    private void invalidate(View view) {
        try { dirty.invoke(view); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { view.invalidate(); }
    }
}
