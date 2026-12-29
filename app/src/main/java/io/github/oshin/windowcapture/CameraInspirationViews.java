// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.view.View;
import android.widget.FrameLayout;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/** Optional, single-use UI observations. Never consume a click or inspect an item. */
final class CameraInspirationViews {
    private static final String PREFIX = "com.oplus.camera.feature.aicomposition.";

    static Method listUpdate(Class<?> selector) throws NoSuchMethodException {
        InterfaceProbe.method(selector.getDeclaredMethod("getImageCardCount"), false, int.class);
        return uniqueMethod(selector, int.class, List.class, boolean.class);
    }

    private static Method uniqueMethod(Class<?> owner, Class<?>... args) throws NoSuchMethodException {
        Method target = null;
        for (Method method : owner.getDeclaredMethods()) {
            if (!Arrays.equals(method.getParameterTypes(), args)) continue;
            if (target != null) throw new NoSuchMethodException("Ambiguous view method");
            target = InterfaceProbe.method(method, false, void.class);
        }
        if (target == null) throw new NoSuchMethodException("Missing view method");
        return target;
    }

    private static void stop(AtomicReference<XposedInterface.HookHandle> ref) {
        var handle = ref.getAndSet(null);
        if (handle != null) handle.unhook();
    }

    static void observe(XposedModule module, ClassLoader loader, CameraInspirationStatus status) {
        try {
            Class<?> button = Class.forName(PREFIX + "view.AICompositionEnterButton", false, loader)
                    .asSubclass(View.class);
            Method draw = InterfaceProbe.method(button.getDeclaredMethod("onDraw", Canvas.class), false, void.class);
            var once = new AtomicReference<XposedInterface.HookHandle>();
            once.set(module.hook(draw).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    if (chain.getThisObject() instanceof View v && v.isShown() && v.getAlpha() > 0
                            && v.getWindowVisibility() == View.VISIBLE && v.getGlobalVisibleRect(new Rect())) {
                        if (status.buttonDrawn()) stop(once);
                    }
                } catch (RuntimeException | LinkageError ignored) { /* Diagnostics only. */ }
                return result;
            }));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // A different view contract does not disable the native feature.
        }
        try {
            Class<?> selector = Class.forName(PREFIX + "inspiration.ui.InspirationHorizontalImageSelectorView",
                    false, loader).asSubclass(FrameLayout.class);
            Method update = listUpdate(selector);
            // The native counter excludes placeholders, More and cards without a usable image.
            Method count = selector.getDeclaredMethod("getImageCardCount");
            var once = new AtomicReference<XposedInterface.HookHandle>();
            once.set(module.hook(update).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    if (count.invoke(chain.getThisObject()) instanceof Integer n && n > 0) {
                        if (status.listPopulated()) stop(once);
                    }
                } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                    // Do not replace an OEM return value or mistake a cleared list for an empty response.
                }
                return result;
            }));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // Leave list state unknown.
        }
        observeHints(module, loader, status);
    }

    private static void observeHints(XposedModule module, ClassLoader loader, CameraInspirationStatus status) {
        // Match the original, localized hint resources. Several different service outcomes
        // use the same hint. Do not retain text, error strings, response bodies or identifiers.
        try {
            Class<?> owner = Class.forName(PREFIX + "view.CompositionViewDelegate", false, loader);
            Class<?> resources = Class.forName(PREFIX + "R$string", false, loader);
            var hint = uniqueMethod(owner, int.class, Context.class, String.class, String.class,
                    boolean.class, boolean.class);
            int empty = stringId(resources, "ai_composition_inspiration_invalid_result");
            int network = stringId(resources, "camera_ai_composition_inspiration_network_failed");
            int portrait = stringId(resources, "ai_composition_inspiration_invalid_result_2");
            int portraitAlt = stringId(resources, "ai_composition_inspiration_invalid_result_3");
            module.hook(hint).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    if ("ai_composition_transient_hint".equals(chain.getArg(3))
                            && chain.getArg(1) instanceof Context context
                            && CameraInspirationPolicy.HOST.equals(context.getPackageName())) {
                        Object text = chain.getArg(2);
                        if (context.getString(empty).equals(text)) status.hint(CameraInspirationStatus.Hint.EMPTY);
                        else if (context.getString(network).equals(text)) status.hint(CameraInspirationStatus.Hint.NETWORK);
                        else if (context.getString(portrait).equals(text) || context.getString(portraitAlt).equals(text))
                            status.hint(CameraInspirationStatus.Hint.PORTRAIT);
                    }
                } catch (RuntimeException | LinkageError ignored) { /* OEM hint already handled. */ }
                return result;
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // No diagnosis for an unknown or incomplete hint contract.
        }
    }

    private static int stringId(Class<?> resources, String name) throws ReflectiveOperationException {
        int id = InterfaceProbe.field(resources.getField(name), true, int.class).getInt(null);
        if (id == 0) throw new NoSuchFieldException(name);
        return id;
    }

    private CameraInspirationViews() {}
}
