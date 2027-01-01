// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import static io.github.oshin.windowcapture.KeyboardBlurPolicy.requireField;
import static io.github.oshin.windowcapture.KeyboardBlurPolicy.requireMethod;

import android.graphics.BlendMode;
import android.graphics.BlendModeColorFilter;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Looper;
import android.text.TextPaint;
import android.view.View;

import io.github.libxposed.api.XposedInterface.Chain;
import io.github.libxposed.api.XposedModule;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Supplier;

/** Applies the current editor's palette only while the IME draws its own lettering. */
final class KeyboardCandidates {
    interface Colors {
        Integer pinyin();
        Integer candidate();
        Integer first();
    }

    private static final String INPUT = "com.oplus.keyboard.input.";
    private static final String VIEW = INPUT + "view.";
    private final KeyboardHost host;
    private final Supplier<Colors> colors;
    private final Set<View> views = Collections.newSetFromMap(new WeakHashMap<>());
    private final Tint letters = new Tint(), words = new Tint(), leading = new Tint();
    private volatile boolean pinyinReady, barReady, expandedReady;
    // The two scopes exist only on the main thread during the respective onDraw call.
    private Composition composition;
    private Row row;

    KeyboardCandidates(XposedModule module, ClassLoader loader, KeyboardHost host, Supplier<Colors> colors)
            throws ReflectiveOperationException {
        this.host = host;
        this.colors = colors;
        pinyinReady = install(() -> installPinyin(module, loader));
        barReady = install(() -> installBar(module, loader));
        expandedReady = install(() -> installExpanded(module, loader));
    }

    boolean pinyinReady() { return pinyinReady; }
    boolean barReady() { return barReady; }
    boolean expandedReady() { return expandedReady; }

    private interface Setup {
        void run() throws ReflectiveOperationException;
    }

    private static boolean install(Setup setup) {
        try {
            setup.run();
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            // Each path has its own readiness flag. Partial installations stay inert.
            return false;
        }
    }

    private record Composition(View owner, Paint paint, ColorFilter tint) {}

    private void installPinyin(XposedModule module, ClassLoader loader) throws ReflectiveOperationException {
        Class<?> head = Class.forName(VIEW + host.name("container.k", "container.l"), false, loader).asSubclass(View.class);
        Class<?> composing = Class.forName(VIEW + host.name("head.E", "head.S"), false, loader).asSubclass(View.class);
        Class<?> manager = Class.forName(INPUT + host.name("manager.y", "manager.D"), false, loader);
        Class<?> type = Class.forName("com.oplus.keyboard.base.enums.KeyboardType", false, loader);
        Field layout = requireField(manager, "W", true, type);
        Field scheme = requireField(manager, "X", true, type);
        Field fullKey = requireField(type, "QWERTY_PINYIN", true, type);
        Field nineKey = requireField(type, "T9_PINYIN", true, type);
        if (!fullKey.isEnumConstant() || !nineKey.isEnumConstant()) throw new NoSuchFieldException(type.getName());
        // Defer reading enum constants until the keyboard has initialized its own layout.

        Method drawLetters = requireMethod(composing, "onDraw", false, void.class, Canvas.class);
        Field letterPaint = requireField(composing, "b", false, Paint.class);
        Method normal = composing.getDeclaredMethod("getColorBlack");
        if (normal.getReturnType() != Integer.class || Modifier.isStatic(normal.getModifiers())
                || Modifier.isAbstract(normal.getModifiers())) throw new NoSuchMethodException(normal.getName());

        // E.onDraw draws the selected prefix first. Only the subsequent normal-color
        // lookup enables the tint. Keep the host's return value, null fallback and alpha.
        module.deoptimize(drawLetters);
        module.hook(normal).intercept(chain -> {
            Object result = chain.proceed();
            if (mainThread() && composition != null && composition.owner() == chain.getThisObject()) {
                composition.paint().setColorFilter(composition.tint());
            }
            return result;
        });
        module.hook(drawLetters).intercept(chain -> {
            if (!pinyinReady || !mainThread()) return chain.proceed();
            View view = (View) chain.getThisObject();
            if (!head.isInstance(view.getParent())) return chain.proceed();
            // X can keep the previous major scheme on a symbol or number layout.
            Object kind = layout.get(null);
            if (kind == null || (kind != fullKey.get(null) && kind != nineKey.get(null))
                    || scheme.get(null) != kind) return chain.proceed();
            Colors current = track(view);
            ColorFilter tint = current == null ? null : letters.get(current.pinyin());
            if (tint == null || !(letterPaint.get(view) instanceof Paint paint)) return chain.proceed();
            Composition previous = composition;
            ColorFilter original = paint.getColorFilter();
            composition = new Composition(view, paint, tint);
            try {
                return chain.proceed();
            } finally {
                composition = previous;
                paint.setColorFilter(original);
            }
        });
    }

    private void installBar(XposedModule module, ClassLoader loader) throws ReflectiveOperationException {
        Class<?> head = Class.forName(VIEW + host.name("container.k", "container.l"), false, loader).asSubclass(View.class);
        Class<?> bar = Class.forName(VIEW + host.name("head.y", "head.A"), false, loader).asSubclass(View.class);
        Class<?> word = Class.forName(VIEW + host.name("widget.k", "widget.l"), false, loader);
        Class<?> phrase = Class.forName(VIEW + "widget.g", false, loader);

        Method drawBar = requireMethod(bar, "onDraw", false, void.class, Canvas.class);
        Method drawItems = requireMethod(bar, "g", false, void.class, Canvas.class);
        Field renderers = requireField(bar, host.name("E", "F"), false, ArrayList.class);
        Field wordPaint = requireField(bar, host.name("x", "y"), false, Paint.class);
        Field tips = requireField(word, "o", false, Paint.class);
        Method drawWord = itemDraw(word);
        Method drawPhrase = itemDraw(phrase);

        // The bar dispatches to the word and phrase renderers inside g(Canvas).
        module.deoptimize(drawItems);
        module.hook(drawWord).intercept(chain -> drawItem(chain, tips));
        module.hook(drawPhrase).intercept(chain -> drawItem(chain, null));
        module.hook(drawBar).intercept(chain -> {
            if (!barReady || !mainThread()) return chain.proceed();
            View view = (View) chain.getThisObject();
            Row previous = row;
            // The route API also creates preview views outside the keyboard head.
            row = view.getParent() instanceof View parent && head.isInstance(parent.getParent())
                    ? beginRow(view, (Canvas) chain.getArg(0), renderers, wordPaint) : null;
            try {
                return chain.proceed();
            } finally {
                row = previous;
            }
        });
    }

    private Method itemDraw(Class<?> type) throws NoSuchMethodException {
        // Market build b draws the text. Its sibling c only paints the pressed background.
        return requireMethod(type, host.name("a", "b"), false, void.class, Canvas.class, RectF.class, Paint.class);
    }

    private record Row(Canvas canvas, Paint paint, Object firstRenderer, ColorFilter normal, ColorFilter first) {}

    private Row beginRow(View view, Canvas canvas, Field renderers, Field wordPaint) throws IllegalAccessException {
        Colors current = track(view);
        if (current == null) return null;
        ColorFilter normal = words.get(current.candidate());
        ColorFilter first = leading.get(current.first());
        if (normal == null && first == null) return null;
        // Slot zero can be offscreen. Pressed items are highlighted too,
        // so never infer position from color.
        ArrayList<?> items = (ArrayList<?>) renderers.get(view);
        if (items == null || items.isEmpty()) return null;
        return new Row(canvas, (Paint) wordPaint.get(view), items.get(0), normal, first);
    }

    private Object drawItem(Chain chain, Field tips) throws Throwable {
        if (!mainThread() || row == null || chain.getArg(0) != row.canvas()
                || chain.getArg(2) != row.paint()) return chain.proceed();
        Object renderer = chain.getThisObject();
        ColorFilter filter = renderer == row.firstRenderer() ? row.first() : row.normal();
        if (filter == null) return chain.proceed();
        return draw(chain, filter, row.paint(), tips == null ? null : (Paint) tips.get(renderer));
    }

    private void installExpanded(XposedModule module, ClassLoader loader) throws ReflectiveOperationException {
        Class<?> page = Class.forName(VIEW + "head.CandMoreView", false, loader).asSubclass(View.class);
        Class<?> cell = Class.forName(VIEW + host.name("widget.i", "widget.j"), false, loader).asSubclass(View.class);
        Class<?> recycler = Class.forName("androidx.recyclerview.widget.RecyclerView", false, loader)
                .asSubclass(View.class);
        Class<?> baseAdapter = Class.forName(recycler.getName() + "$Adapter", false, loader);
        Class<?> adapter = Class.forName(INPUT + host.name("adapter.M", "adapter.N"), false, loader).asSubclass(baseAdapter);
        Method getAdapter = requireMethod(recycler, "getAdapter", false, baseAdapter);
        Method position = requireMethod(recycler, "getChildAdapterPosition", false, int.class, View.class);
        Field text = requireField(cell, host.name("b", "v"), false, TextPaint.class);
        Field tips = requireField(cell, host.name("c", "w"), false, Paint.class);
        Method onDraw = requireMethod(cell, "onDraw", false, void.class, Canvas.class);
        module.hook(onDraw).intercept(chain -> {
            if (!expandedReady || !mainThread()) return chain.proceed();
            View view = (View) chain.getThisObject();
            // Cells can appear directly or wrapped alongside a separate debug label.
            View item = view;
            while (item.getParent() instanceof View parent && !recycler.isInstance(parent)) item = parent;
            if (!(item.getParent() instanceof View list) || !recycler.isInstance(list)
                    || !page.isInstance(list.getParent())) {
                return chain.proceed();
            }
            Colors current = track(view);
            if (current == null || (current.first() == null && current.candidate() == null)) return chain.proceed();
            int index;
            try {
                index = adapter.isInstance(getAdapter.invoke(list)) ? (int) position.invoke(list, item) : -1;
            } catch (ReflectiveOperationException | RuntimeException unavailable) {
                index = -1;
            }
            if (index < 0) return chain.proceed();
            ColorFilter filter = index == 0 ? leading.get(current.first()) : words.get(current.candidate());
            return draw(chain, filter, (Paint) text.get(view), (Paint) tips.get(view));
        });
    }

    // Opaque SRC_IN replaces RGB while retaining each native glyph's alpha. In particular
    // the composing view changes color twice and candidate cells reuse the color for badges.
    // Leave both those operations and the original colors completely intact.
    private static final class Tint {
        private BlendModeColorFilter cached;

        ColorFilter get(Integer rgb) {
            if (rgb == null) return null;
            int color = 0xff000000 | rgb;
            if (cached == null || cached.getColor() != color) {
                cached = new BlendModeColorFilter(color, BlendMode.SRC_IN);
            }
            return cached;
        }
    }

    private static Object draw(Chain chain, ColorFilter filter, Paint text, Paint tips) throws Throwable {
        if (filter == null || text == null) return chain.proceed();
        ColorFilter oldText = text.getColorFilter();
        ColorFilter oldTips = tips == null ? null : tips.getColorFilter();
        try {
            text.setColorFilter(filter);
            if (tips != null) tips.setColorFilter(filter);
            return chain.proceed();
        } finally {
            // Tips can be shared by multiple rows or recycled cells.
            try {
                if (tips != null) tips.setColorFilter(oldTips);
            } finally {
                text.setColorFilter(oldText);
            }
        }
    }

    private static boolean mainThread() {
        return Looper.myLooper() == Looper.getMainLooper();
    }

    private Colors track(View view) {
        views.add(view); // Include previously uncolored views so enabling also re-records their display lists.
        try {
            return colors.get();
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    void refresh() {
        if (!mainThread()) return;
        for (View view : views) view.invalidate();
    }
}
