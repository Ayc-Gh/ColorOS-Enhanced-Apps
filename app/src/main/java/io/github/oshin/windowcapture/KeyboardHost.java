// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import static io.github.oshin.windowcapture.KeyboardBlurPolicy.requireMethod;

import android.view.inputmethod.EditorInfo;

import java.lang.reflect.Method;

/** OEM IME layouts verified on 1.9.25.17-os and 1.10.24.17-mkt respectively. */
enum KeyboardHost {
    SYSTEM, MARKET;

    // Resolve one complete input path before installing anything. Several old names
    // still exist in the market build, but now refer to unrelated classes or fields.
    record Input(KeyboardHost host, Method apply, Method supportsBlur, Method updateEditor, Method updateInput) {}

    static Input resolve(ClassLoader loader) throws ReflectiveOperationException {
        try {
            return MARKET.input(loader);
        } catch (ClassNotFoundException | NoSuchMethodException | LinkageError marketMissing) {
            try {
                return SYSTEM.input(loader);
            } catch (ClassNotFoundException | NoSuchMethodException | LinkageError systemMissing) {
                systemMissing.addSuppressed(marketMissing);
                throw systemMissing;
            }
        }
    }

    private Input input(ClassLoader loader) throws ClassNotFoundException, NoSuchMethodException {
        Class<?> manager = loader.loadClass("com.oplus.keyboard.input.manager." + name("v", "A"));
        Method apply = requireMethod(manager, "a", true, void.class, EditorInfo.class, boolean.class);
        Method editor = requireMethod(manager, "h", true, void.class, EditorInfo.class);
        Method input = requireMethod(manager, "l", true, void.class, boolean.class, boolean.class);
        Class<?> appInfo = loader.loadClass(name("com.oplus.drs.core.db.a", "com.oplus.keyboard.security.d"));
        Method supportsBlur = requireMethod(appInfo, name("D", "G"), true, boolean.class, EditorInfo.class);
        return new Input(this, apply, supportsBlur, editor, input);
    }

    Class<?> colors(ClassLoader loader) throws ClassNotFoundException {
        return loader.loadClass(name("com.bumptech.glide.d", "c.a.c.i.obf.L"));
    }

    String name(String system, String market) {
        return this == SYSTEM ? system : market;
    }
}
