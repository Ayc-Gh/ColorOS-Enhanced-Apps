// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import static io.github.oshin.windowcapture.KeyboardBlurPolicy.requireField;
import static io.github.oshin.windowcapture.KeyboardBlurPolicy.requireMethod;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import io.github.libxposed.api.XposedModule;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Supplier;

/** Tint only the OEM short-press preview. The symbol menu shares its background class. */
final class KeyboardPopup {
    private final Set<View> views = Collections.newSetFromMap(new WeakHashMap<>());
    private ColorFilter textFilter;
    private int textColor = KeyboardStyle.NATIVE;
    private volatile boolean installed;

    KeyboardPopup(XposedModule module, ClassLoader loader, KeyboardHost host, Supplier<KeyboardStyle> current)
            throws ReflectiveOperationException {
        String views = "com.oplus.keyboard.input.view.";
        Class<?> bubble = loader.loadClass(views + "custom.b").asSubclass(View.class);
        Class<?> background = loader.loadClass(views + "custom.h").asSubclass(View.class);
        Class<?> letter = loader.loadClass(views + "CenterCOUITextView").asSubclass(TextView.class);
        Field fill = requireField(background, "a", false, Paint.class);
        // In 1.10 the old v slot holds the bitmap itself. Only expire the String key.
        Field cache = requireField(background, host.name("v", "w"), false, String.class);
        Method shape = requireMethod(background, "onDraw", false, void.class, Canvas.class);
        Method caption = requireMethod(letter, "onDraw", false, void.class, Canvas.class);
        module.hook(shape).intercept(chain -> {
            if (!(chain.getThisObject() instanceof View view) || !preview(view, bubble)) return chain.proceed();
            KeyboardStyle style = current.get();
            if (!style.hasPopupFill()) return chain.proceed();
            Paint paint;
            try { paint = (Paint) fill.get(view); }
            catch (ReflectiveOperationException | RuntimeException ignored) { paint = null; }
            if (paint == null || !expire(cache, view)) return chain.proceed();
            long original = paint.getColorLong();
            try {
                paint.setColor(style.popupFill(paint.getColor()));
                return chain.proceed();
            } finally {
                paint.setColor(original);
                // Do not let a reused preview carry an override into the next editor.
                expire(cache, view);
            }
        });
        module.hook(caption).intercept(chain -> {
            if (!(chain.getThisObject() instanceof TextView view) || !preview(view, bubble)) return chain.proceed();
            int rgb = current.get().popupText();
            if (rgb == KeyboardStyle.NATIVE) return chain.proceed();
            if (rgb != textColor) {
                textFilter = KeyboardDrawing.tint(rgb);
                textColor = rgb;
            }
            try (var tint = new KeyboardDrawing.TextTint(view.getPaint(), textFilter)) {
                return chain.proceed();
            }
        });
        installed = true;
    }

    private boolean preview(View view, Class<?> bubble) {
        if (!installed || Looper.myLooper() != Looper.getMainLooper() || !bubble.isInstance(view.getParent()))
            return false;
        views.add(view);
        return true;
    }

    void refresh() {
        for (View view : views.toArray(new View[0])) if (view != null) view.invalidate();
    }

    private static boolean expire(Field cache, View background) {
        try {
            cache.set(background, "");
            return true;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return false;
        }
    }
}
