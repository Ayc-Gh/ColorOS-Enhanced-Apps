// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import android.view.inputmethod.EditorInfo;
import java.util.Map;

import org.junit.Test;
import static org.junit.Assert.*;

public final class KeyboardHostTest {
    private static final String SYSTEM = "com.oplus.keyboard.input.manager.v";
    private static final String MARKET = "com.oplus.keyboard.input.manager.A";
    private static final String OLD_APP_INFO = "com.oplus.drs.core.db.a";
    private static final String APP_INFO = "com.oplus.keyboard.security.d";

    public static final class Manager {
        public static void a(EditorInfo info, boolean refresh) {}
        public static void h(EditorInfo info) {}
        public static void l(boolean one, boolean two) {}
    }
    public static final class OldAppInfo {
        public static boolean D(EditorInfo info) { return true; }
    }
    public static final class AppInfo {
        public static boolean G(EditorInfo info) { return true; }
    }
    public static final class WrongResult {
        public static int G(EditorInfo info) { return 0; }
    }

    private static ClassLoader classes(Map<String, Class<?>> index) {
        return new ClassLoader(null) {
            @Override public Class<?> loadClass(String name) throws ClassNotFoundException {
                Class<?> binding = index.get(name);
                if (binding == null) throw new ClassNotFoundException(name);
                return binding;
            }
        };
    }

    @Test public void selectsWholeProfilePerLoaderEvenWhenOldNameIsReused() throws Exception {
        var market = KeyboardHost.resolve(classes(Map.of(SYSTEM, Object.class, MARKET, Manager.class, APP_INFO, AppInfo.class)));
        assertSame(KeyboardHost.MARKET, market.host());
        assertEquals("G", market.supportsBlur().getName());
        assertEquals("w", market.host().name("v", "w"));
        var system = KeyboardHost.resolve(classes(Map.of(SYSTEM, Manager.class, OLD_APP_INFO, OldAppInfo.class,
                MARKET, Manager.class, APP_INFO, WrongResult.class)));
        assertSame(KeyboardHost.SYSTEM, system.host());
        assertEquals("D", system.supportsBlur().getName());
        assertEquals("v", system.host().name("v", "w"));
        assertSame(KeyboardHost.MARKET, market.host());
    }

    @Test public void neverCombinesUnrelatedSignatures() {
        assertThrows(ReflectiveOperationException.class, () -> KeyboardHost.resolve(
                classes(Map.of(MARKET, Manager.class, OLD_APP_INFO, OldAppInfo.class))));
        assertThrows(ReflectiveOperationException.class, () -> KeyboardHost.resolve(
                classes(Map.of(SYSTEM, Manager.class, APP_INFO, AppInfo.class))));
        assertThrows(ReflectiveOperationException.class, () -> KeyboardHost.resolve(
                classes(Map.of(MARKET, Manager.class, APP_INFO, WrongResult.class))));
    }
}
