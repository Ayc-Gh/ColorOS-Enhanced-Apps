// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import android.annotation.SuppressLint;
import android.app.Application;
import android.os.Build;

/**
 * PackageReady can run before Application.onCreate or after the application was
 * created. Prefer the Application supplied by Instrumentation. Never retain an
 * Activity, a system Context, or a host class loader in this bridge.
 */
public final class HostEnvironment {
    private HostEnvironment() {}

    private static boolean supported() {
        return CompatibilityPolicy.device(Build.MODEL);
    }

    // The public SDK has no pre-Application package context. Limit the fallback
    // to the target device and resolve only the boot class, never an app copy.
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
}
