// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import android.net.Uri;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/** Member-name alternatives, never selected by package metadata or a global APK fingerprint.
 * Resolve a complete contract separately for each feature before its first hook.
 */
public enum CameraProfile {
    BASE, QUICK;

    public String pick(String base, String quick) {
        return this == QUICK ? quick : base;
    }

    @FunctionalInterface public interface Installation {
        void install() throws ReflectiveOperationException;
    }

    public static <T> T resolve(InterfaceProbe.Resolver<CameraProfile,T> resolver)
            throws NoSuchMethodException {
        return InterfaceProbe.unique(values(), resolver);
    }

    record InspirationApi(Method config, Method vendor) {}

    // The camera app can ship its own adapter while the system still exports ApsUtils.
    // In that layout w(String, boolean) is the cache wrapper and y is the vendor lookup.
    // Never substitute the wrapper if the app adapter is present but incomplete.
    static InspirationApi findInspiration(Class<?> config, InterfaceProbe.Resolver<CameraProfile, Class<?>> adapters)
            throws ReflectiveOperationException {
        Class<?> app;
        try {
            app = adapters.resolve(QUICK);
        } catch (ClassNotFoundException absent) {
            return BASE.inspiration(config, adapters.resolve(BASE));
        }
        return QUICK.inspiration(config, app);
    }

    private InspirationApi inspiration(Class<?> config, Class<?> adapter) throws NoSuchMethodException {
        return new InspirationApi(
                InterfaceProbe.method(config.getDeclaredMethod(pick("w", "y"), String.class, boolean.class), true, String.class),
                InterfaceProbe.method(adapter.getDeclaredMethod("getVendorTagConfig", String.class), true, String.class));
    }

    public record Repository(Method read, Method write, Method clear) {}
    public record Storage(Repository repository, Constructor<?> buffer, Method lookup, CameraProfile layout) {}

    private Repository repository(ClassLoader loader) throws ReflectiveOperationException {
        var repo = Class.forName(pick("xa.e", "bb.d"), false, loader);
        return new Repository(
                InterfaceProbe.method(repo.getDeclaredMethod("a", Uri.class, Class.class, Object.class), true, Object.class),
                InterfaceProbe.method(repo.getDeclaredMethod("d", Uri.class, Class.class, Object.class, boolean.class), true, void.class),
                InterfaceProbe.method(repo.getDeclaredMethod("c", Uri.class), true, void.class));
    }

    public static Repository findRepository(ClassLoader loader) throws NoSuchMethodException {
        return resolve(layout -> layout.repository(loader));
    }

    public static Storage findStorage(ClassLoader loader) throws NoSuchMethodException {
        return resolve(layout -> {
            Repository repository = layout.repository(loader);
            var buffer = Class.forName(layout.pick("ya.f", "cb.f"), false, loader).getConstructor(String.class);
            var lookup = Class.forName(layout.pick("ya.a", "cb.a"), false, loader).getDeclaredMethod("a", Uri.class);
            Class<?> type = lookup.getReturnType();
            if (type == Object.class || !type.isAssignableFrom(buffer.getDeclaringClass()))
                throw new NoSuchMethodException("Camera storage must accept the setting buffer");
            return new Storage(repository, buffer, InterfaceProbe.method(lookup, false, type), layout);
        });
    }

    // Only the getCameraId / QuickCapture path negotiates a regular rear_main stream on camera 0.
    boolean supportsOrdinaryLive(String mode, int camera, String type, int stream, String streamType) {
        if (!"common".equals(mode)) return false;
        if ("rear_sat".equals(type) || "rear_sat".equals(streamType)) return true;
        return this == QUICK && camera == 0 && stream == 0
                && "rear_main".equals(type) && "rear_main".equals(streamType);
    }
}
