// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import android.annotation.SuppressLint;
import android.app.Application;
import android.content.Context;
import android.os.Build;

/**
 * PackageReady can run before Application.onCreate or after the application was
 * created. Prefer the Application supplied by Instrumentation. Never retain an
 * Activity, a system Context, or a host class loader in this bridge.
 */
public final class HostEnvironment {
    private HostEnvironment() {}

    private static boolean supported() {
        return CompatibilityPolicy.rom(Build.MODEL, Build.VERSION.SDK_INT, Build.DISPLAY);
    }

    // The public SDK has no pre-Application package context. Limit the fallback
    // to the verified ROM and resolve only the boot class, never an app copy.
    @SuppressLint("PrivateApi")
    private static Class<?> activityThread() throws ClassNotFoundException {
        return Class.forName("android.app.ActivityThread", false, Application.class.getClassLoader());
    }

    static Application currentApplication() {
        if (!supported()) return null;
        try {
            Object current = activityThread().getMethod("currentApplication").invoke(null);
            return current instanceof Application app ? app : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    public static Application applicationFor(String expectedPackage) {
        Application current = currentApplication();
        return current != null && current.getBaseContext() != null
                && current.getPackageName().equals(expectedPackage) ? current : null;
    }

    /** Used only while validating the host APK before registering any feature. */
    public static Context versionContext(String host, Application attached) {
        if (!supported()) return null;
        if (attached != null && attached.getBaseContext() != null && host.equals(attached.getPackageName())
                && !AimemoryPolicy.HOST.equals(host)) return attached;
        // The memory adapter also checks a second package whose visibility
        // depends on the host. Keep the original system package lookup there.
        try {
            Class<?> thread = activityThread();
            Object instance = thread.getMethod("currentActivityThread").invoke(null);
            if (instance == null) return null;
            Object context = thread.getMethod("getSystemContext").invoke(instance);
            return context instanceof Context c ? c : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }
}
