// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import io.github.oshin.x7ucamera.CameraModule;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.util.Size;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Enables OEM Hasselblad still capture on the verified high-pixel route. */
final class PhotoHasselbladStaticAdapter {
    private static final String SUPPORT = "com.oplus.camera.hasselblad.super.definition.support";
    private static final String LIVE = "com.oplus.camera.hasselblad.super.definition.4k.live.support";

    private PhotoHasselbladStaticAdapter() { }

    static void install(CameraModule module, ClassLoader loader) throws ReflectiveOperationException {
        CameraProfile.resolve(api -> prepare(api, module, loader)).install();
    }

    private static CameraProfile.Installation prepare(CameraProfile api, CameraModule module, ClassLoader loader) throws ReflectiveOperationException {
        var config = Class.forName("com.oplus.camera.configure.CameraConfig", false, loader);
        var menu = Class.forName("bq.j", false, loader);
        var modeDatabase = Class.forName(api.pick("pp.d", "pp.f"), false, loader);
        var cameraEntry = Class.forName("com.oplus.camera.entry.CameraEntry", false, loader);
        var highMode = Class.forName(api.pick("im.e0", "im.h0"), false, loader);
        var cameraProfile = Class.forName(api.pick("bb.l1", "fb.i1"), false, loader);

        var lookup = config.getDeclaredMethod("d", String.class, boolean.class, boolean.class);
        var defaultLookup = config.getDeclaredMethod("getConfigBooleanValue", String.class);
        var icon = menu.getDeclaredMethod("d", int.class);
        var title = menu.getDeclaredMethod("j", int.class);
        var titleByMode = menu.getDeclaredMethod("k", String.class);
        var headlineRows = modeDatabase.getDeclaredMethod("i", SQLiteDatabase.class, List.class, List.class);
        var panelRows = modeDatabase.getDeclaredMethod("j", SQLiteDatabase.class, List.class, List.class);
        var shortcuts = cameraEntry.getDeclaredMethod(api.pick("J0", "K0"), Context.class);
        var checkEntry = cameraEntry.getDeclaredMethod("b", String.class);
        var stillSize = highMode.getDeclaredMethod("U9", cameraProfile, boolean.class, boolean.class);
        var supports = highMode.getDeclaredMethod("getSupportFunction", String.class);
        if (lookup.getReturnType() != boolean.class || defaultLookup.getReturnType() != boolean.class
                || supports.getReturnType() != boolean.class || stillSize.getReturnType() != Size.class
                || title.getReturnType() != int.class || titleByMode.getReturnType() != int.class
                || icon.getReturnType() != int.class || checkEntry.getReturnType() != String.class
                || headlineRows.getReturnType() != void.class || panelRows.getReturnType() != void.class
                || shortcuts.getReturnType() != void.class) {
            throw new NoSuchMethodException("Hasselblad static interface changed");
        }
        InterfaceProbe.method(lookup, true, boolean.class);
        InterfaceProbe.method(defaultLookup, true, boolean.class);
        InterfaceProbe.method(shortcuts, true, void.class);
        InterfaceProbe.method(stillSize, false, Size.class);
        InterfaceProbe.method(headlineRows, false, void.class);
        InterfaceProbe.method(panelRows, false, void.class);
        return () -> {
            for (Method method : new Method[]{lookup, defaultLookup, icon, title, titleByMode, headlineRows,
                    panelRows, shortcuts, checkEntry, stillSize, supports}) {
                module.deoptimize(method);
            }

            var installed = new AtomicBoolean();
            var nativeLayout = new ThreadLocal<Boolean>();
            XposedInterface.Hooker preserveLayout = chain -> {
                Boolean previous = nativeLayout.get();
                nativeLayout.set(true);
                try {
                    return chain.proceed();
                } finally {
                    if (previous == null) nativeLayout.remove();
                    else nativeLayout.set(previous);
                }
            };
            XposedInterface.Hooker hasselbladFlags = chain -> {
                if (installed.get() && !Boolean.TRUE.equals(nativeLayout.get())) {
                    Object key = chain.getArg(0);
                    if (SUPPORT.equals(key)) return true;
                    if (LIVE.equals(key)) return false;
                }
                return chain.proceed();
            };

            var hooks = new ArrayList<XposedInterface.HookHandle>();
            try {
                // Keep the stock menu positions and launcher shortcuts when switching back.
                hooks.add(module.hook(headlineRows).intercept(preserveLayout));
                hooks.add(module.hook(panelRows).intercept(preserveLayout));
                hooks.add(module.hook(shortcuts).intercept(preserveLayout));
                hooks.add(module.hook(lookup).intercept(hasselbladFlags));
                hooks.add(module.hook(defaultLookup).intercept(hasselbladFlags));
                installed.set(true);
            } catch (RuntimeException | LinkageError error) {
                for (var hook : hooks) {
                    try {
                        hook.unhook();
                    } catch (RuntimeException | LinkageError cleanup) {
                        error.addSuppressed(cleanup);
                    }
                }
                throw error;
            }
        };
    }
}
