// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Exact declarations only. No lookup through fallback or parent loaders. */
final class GalleryFrameAccess {
    private GalleryFrameAccess() {}

    static Class<?> host(String name, ClassLoader loader) throws ClassNotFoundException {
        Class<?> result = Class.forName(name, false, loader);
        if (result.getClassLoader() != loader) throw new ClassNotFoundException(name);
        return result;
    }

    static Field field(Class<?> cls, String name, Class<?> type) throws NoSuchFieldException {
        Field f = InterfaceProbe.field(cls.getDeclaredField(name), false, type);
        f.setAccessible(true);
        return f;
    }

    static Method query(Class<?> type, String name, Class<?> result, Class<?>... params)
            throws NoSuchMethodException {
        Method m = InterfaceProbe.method(type.getDeclaredMethod(name, params), true, result);
        m.setAccessible(true);
        return m;
    }
}
