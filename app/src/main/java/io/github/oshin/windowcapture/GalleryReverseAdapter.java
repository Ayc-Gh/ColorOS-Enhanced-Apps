// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import android.content.SharedPreferences;
import android.os.Build;
import android.view.View;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.error.XposedFrameworkError;
import java.lang.reflect.Method;
import java.util.Hashtable;
import org.json.JSONException;
import org.json.JSONObject;

/** Optional part of GalleryEntry. The existing g8e.c hook calls flag(). */
final class GalleryReverseAdapter {
    private static final String VISION = "com.oplus.aiunit.vision.";
    private static final String TRIM =
            "com.oplus.gallery.videoeditorpage.video.business.trim.EditorTrimUIController";
    private final GalleryReversePolicy policy = new GalleryReversePolicy();
    private volatile boolean requested, installed, unavailable;

    synchronized void refresh(SharedPreferences prefs) {
        boolean value;
        try {
            value = prefs != null && prefs.getBoolean(GalleryReversePolicy.KEY, false);
        } catch (RuntimeException | LinkageError | XposedFrameworkError ignored) {
            value = false;
        }
        requested = value;
        policy.enable(installed && value);
    }

    boolean requested() { return requested; }

    synchronized void unsupportedLayout(SharedPreferences prefs) {
        unavailable = true;
        installed = false;
        refresh(prefs);
    }

    private static Class<?> hostClass(String name, ClassLoader loader)
            throws ReflectiveOperationException {
        Class<?> type = Class.forName(name, false, loader);
        if (type.getClassLoader() != loader) throw new ClassNotFoundException(name);
        return type;
    }

    private static Method method(Class<?> owner, String name, Class<?> result, Class<?>... args)
            throws ReflectiveOperationException {
        return InterfaceProbe.method(owner.getDeclaredMethod(name, args), false, result);
    }

    synchronized void install(XposedInterface module, String pkg, String process, ClassLoader loader,
                              Method flag, SharedPreferences prefs) {
        refresh(prefs);
        if (!requested || installed) return;
        XposedInterface.HookHandle getterHook = null;
        try {
            if (loader == null || !GalleryReversePolicy.eligible(Build.MODEL, pkg, process)
                    || !flag.equals(InterfaceProbe.method(hostClass(VISION + "g8e", loader)
                            .getDeclaredMethod("c", int.class, String.class, boolean.class),
                            true, boolean.class))) {
                unavailable = true;
                return;
            }
            Class<?> trim = hostClass(TRIM, loader);
            Class<?> config = hostClass(VISION + "x720", loader);
            Method bind = method(trim, "n0", void.class);
            Method setup = method(trim, "M", void.class);
            Method resize = method(trim, "c0", void.class,
                    hostClass("com.oplus.gallery.foundation.uikit.responsiveui.AppUiResponder$a", loader));
            Method getter = method(config, "K3", boolean.class);
            Method dispatch = method(config, "h", Boolean.class, hostClass(VISION + "d9e", loader), boolean.class);
            // Match the stock menu, clip eligibility, and converter. Never call any of them.
            InterfaceProbe.field(trim.getDeclaredField("K"), false,
                    hostClass("com.coui.appcompat.textview.COUITextView", loader));
            method(trim, "p0", void.class, long.class);
            method(trim, "onClick", void.class, View.class);
            method(hostClass(VISION + "iow", loader), "c", int.class,
                    float.class, float.class, String.class, String.class);
            method(hostClass("com.meicam.sdk.NvsMediaFileConvertor", loader), "convertMeidaFile",
                    long.class, String.class, String.class, boolean.class, long.class, long.class, Hashtable.class);

            for (Method caller : new Method[]{setup, resize, bind, dispatch}) module.deoptimize(caller);
            getterHook = module.hook(getter).intercept(chain ->
                    policy.inTrim() ? policy.getter(chain::proceed) : chain.proceed());
            module.hook(bind).intercept(chain ->
                    policy.status() == null ? chain.proceed() : policy.trim(chain::proceed));
            installed = true;
            refresh(prefs);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError | XposedFrameworkError failure) {
            policy.enable(false);
            installed = false;
            unavailable = true;
            if (getterHook != null) {
                try { getterHook.unhook(); } catch (RuntimeException | LinkageError | XposedFrameworkError ignored) {}
            }
        }
    }

    Object flag(XposedInterface.Chain chain) throws Throwable {
        if (!policy.inTrim()) return chain.proceed();
        return policy.flag(chain.getArg(0), chain.getArg(1), chain.getArg(2), chain::proceed);
    }

    JSONObject status() throws JSONException {
        GalleryReversePolicy.Session session = policy.status();
        JSONObject data = new JSONObject().put("requested", requested).put("installed", installed)
                .put("unavailable", unavailable).put("queried", session != null && session.queried)
                .put("expanded", session != null && session.expanded);
        if (session != null && session.nativeSupport != null)
            data.put("nativeSupport", session.nativeSupport.booleanValue());
        return data;
    }
}
