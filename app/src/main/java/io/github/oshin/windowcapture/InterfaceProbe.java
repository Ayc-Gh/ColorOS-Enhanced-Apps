// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** Resolve alternatives without installing hooks. A partial or ambiguous match is unsafe. */
public final class InterfaceProbe {
    private InterfaceProbe() {}

    @FunctionalInterface
    public interface Resolver<K, T> {
        T resolve(K layout) throws ReflectiveOperationException;
    }

    public static <K, T> T unique(K[] layouts, Resolver<K, T> resolver) throws NoSuchMethodException {
        T result = null;
        Throwable last = null;
        for (K layout : layouts) {
            T match;
            try {
                match = resolver.resolve(layout);
            } catch (ReflectiveOperationException | LinkageError | SecurityException unavailable) {
                last = unavailable;
                continue;
            }
            if (match == null) continue;
            if (result != null) throw new NoSuchMethodException("Ambiguous host interfaces");
            result = match;
        }
        if (result != null) return result;
        var failure = new NoSuchMethodException("No complete host interface");
        if (last != null) failure.initCause(last);
        throw failure;
    }

    public static Method method(Method method, boolean isStatic, Class<?> result) throws NoSuchMethodException {
        int flags = method.getModifiers();
        if (result != method.getReturnType() || Modifier.isStatic(flags) != isStatic
                || Modifier.isAbstract(flags) || method.isBridge()) {
            throw new NoSuchMethodException(method.toString());
        }
        return method;
    }

    public static Field field(Field field, boolean isStatic, Class<?> type) throws NoSuchFieldException {
        if (type != field.getType() || Modifier.isStatic(field.getModifiers()) != isStatic) {
            throw new NoSuchFieldException(field.toString());
        }
        return field;
    }
}
