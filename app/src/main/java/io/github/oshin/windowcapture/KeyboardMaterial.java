// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import static io.github.oshin.windowcapture.KeyboardBlurPolicy.requireMethod;

import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Method;
import java.util.function.Supplier;

/** The keyboard's main blur renderer and its detached floating panels share a color factory. */
final class KeyboardMaterial {
    private final Method factory, apply;
    private final ThreadLocal<KeyboardStyle> scope = new ThreadLocal<>();
    private volatile boolean installed;

    KeyboardMaterial(XposedModule module, ClassLoader loader, KeyboardHost host, Class<?> root,
                     Supplier<KeyboardStyle> pending) throws ReflectiveOperationException {
        Class<?> colors = host.colors(loader);
        Class<?> builder = host == KeyboardHost.SYSTEM ? colors : loader.loadClass("com.oplus.keyboard.security.d");
        Class<?> mode = Class.forName("com.oplus.keyboard.base.theme.enums.ThemeCompatMode", false, loader);
        Class<?> params = Class.forName("com.oplus.graphics.OplusBlurParam", false, loader);
        factory = requireMethod(builder, host.name("s", "j"), true, params);
        apply = requireMethod(root, "setBlurParams", false, void.class, params);
        Method value = requireMethod(colors, host.name("P", "J"), true, Integer.class, String.class, mode);
        module.deoptimize(factory);
        module.hook(value).intercept(chain -> {
            Object nativeColor = chain.proceed();
            KeyboardStyle style = scope.get();
            if (!installed || style == null || !style.material() || !(nativeColor instanceof Integer color)
                    || !"bgKeyboardBlur".equals(chain.getArg(0))
                    || !(chain.getArg(1) instanceof Enum<?> theme) || !"FOLLOW".equals(theme.name()))
                return nativeColor;
            return KeyboardDrawing.material(color, style);
        });
        module.hook(factory).intercept(chain -> {
            KeyboardStyle style = pending.get();
            if (style == null || !style.material()) return chain.proceed();
            KeyboardStyle previous = scope.get();
            scope.set(style);
            try { return chain.proceed(); }
            finally { restore(previous); }
        });
        installed = true;
    }

    // Re-query the active theme. Never cache a light/dark color or overwrite a theme file.
    void refresh(Object root, KeyboardStyle style) throws ReflectiveOperationException {
        KeyboardStyle previous = scope.get();
        Object params;
        scope.set(style);
        try { params = factory.invoke(null); }
        finally { restore(previous); }
        if (params != null) apply.invoke(root, params);
    }

    private void restore(KeyboardStyle previous) {
        if (previous == null) scope.remove();
        else scope.set(previous);
    }
}
