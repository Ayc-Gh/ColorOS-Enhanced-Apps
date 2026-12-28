// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import android.content.SharedPreferences;
import android.os.Build;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.error.XposedFrameworkError;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.json.JSONException;
import org.json.JSONObject;

/** Restore just the populated lens row after Gallery binds it. Never hook a shared API check. */
final class GalleryLensAdapter {
    private static final String VISION = "com.oplus.aiunit.vision.";
    private static final String CARD =
            "com.oplus.gallery.photo_page.ui.section.details.widget.PhotoDetailsLensCardView";
    private volatile boolean requested, installed, unavailable;
    private volatile Session current;

    private static final class Session {
        volatile boolean bound, expanded;
    }

    synchronized void refresh(SharedPreferences prefs) {
        boolean on;
        try {
            on = prefs != null && prefs.getBoolean(GalleryLensPolicy.KEY, false);
        } catch (RuntimeException | LinkageError | XposedFrameworkError ignored) {
            on = false;
        }
        requested = on;
        if (!on || !installed || unavailable) current = null;
        else if (current == null) current = new Session();
    }

    boolean requested() { return requested; }

    synchronized void unsupported(SharedPreferences prefs) {
        unavailable = true;
        refresh(prefs);
    }

    private static Class<?> hostClass(String name, ClassLoader loader) throws ClassNotFoundException {
        Class<?> type = Class.forName(name, false, loader);
        if (type.getClassLoader() != loader) throw new ClassNotFoundException(name);
        return type;
    }

    private static Field field(Class<?> owner, String name, Class<?> type) throws NoSuchFieldException {
        Field result = InterfaceProbe.field(owner.getDeclaredField(name), false, type);
        result.setAccessible(true);
        return result;
    }

    private static Method method(Class<?> owner, String name, Class<?> type, boolean isStatic)
            throws NoSuchMethodException {
        Method result = InterfaceProbe.method(owner.getDeclaredMethod(name), isStatic, type);
        result.setAccessible(true);
        return result;
    }

    private record Layout(Field row, Field placeholder, Field label, Field modelView, Field model,
                          Field kind, Field imageType, Field videoType, Field currentData,
                          Method firstApi, Method nativeGate, Method getDetails, Method getView,
                          Class<?> strings) {}

    synchronized void install(XposedInterface module, String pkg, String process,
                              ClassLoader loader, SharedPreferences prefs) {
        refresh(prefs);
        if (!requested || installed || unavailable) return;
        if (loader == null || !GalleryLensPolicy.eligible(Build.MODEL, pkg, process)) {
            unsupported(prefs);
            return;
        }
        try {
            Class<?> card = hostClass(CARD, loader);
            Class<?> data = hostClass(VISION + "wj40", loader);
            Class<?> details = hostClass(VISION + "cd40", loader);
            Method bind = InterfaceProbe.method(card.getDeclaredMethod("setCameraLens", data),
                    false, void.class);
            Method update = InterfaceProbe.method(card.getDeclaredMethod("i", details),
                    false, void.class);
            InterfaceProbe.method(card.getDeclaredMethod("f", data), false, String.class);
            Class<?> base = hostClass(CARD.replace("LensCardView", "BaseCardView"), loader);
            if (!base.isAssignableFrom(card)) throw new NoSuchMethodException(CARD);
            Layout layout = new Layout(field(card, "n", FrameLayout.class),
                    field(card, "o", TextView.class), field(card, "p", TextView.class),
                    field(card, "j", TextView.class), field(data, "i", String.class),
                    field(data, "j", String.class), field(data, "w", long.class),
                    field(data, "D", long.class), field(details, "f", data),
                    method(hostClass(VISION + "b0o", loader), "l0", int.class, true),
                    method(hostClass(VISION + "vu5", loader), "d", boolean.class, true),
                    method(base, "getPhotoDetails", details, false),
                    method(base, "getView", View.class, false),
                    hostClass("com.oplus.gallery.photo_page.R$string", loader));
            module.deoptimize(update);
            module.hook(bind).intercept(chain -> {
                Session session = current;
                Object result = chain.proceed();
                if (session != null && session == current) {
                    try {
                        if (Looper.myLooper() == Looper.getMainLooper())
                            afterBind(session, layout, chain.getThisObject(), chain.getArg(0));
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError
                             | XposedFrameworkError failure) {
                        fail(session);
                    }
                }
                return result;
            });
            installed = true;
            refresh(prefs);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError | XposedFrameworkError ignored) {
            unsupported(prefs);
        }
    }

    private synchronized void fail(Session session) {
        if (session == current) {
            unavailable = true;
            current = null;
        }
    }

    private static boolean member(View root, View view, String id) {
        return root.findViewById(view.getId()) == view
                && id.equals(view.getResources().getResourceEntryName(view.getId()));
    }

    private void afterBind(Session session, Layout layout, Object card, Object data)
            throws ReflectiveOperationException {
        if (card == null || data == null) return;
        Object details = layout.getDetails.invoke(card);
        if (details == null || layout.currentData.get(details) != data) return;
        View root = (View) layout.getView.invoke(card);
        TextView model = (TextView) layout.modelView.get(card);
        FrameLayout row = (FrameLayout) layout.row.get(card);
        TextView label = (TextView) layout.label.get(card);
        TextView none = (TextView) layout.placeholder.get(card);
        if (root == null || model == null || row == null || label == null || none == null) return;
        if (label.getParent() != row || none.getParent() != row || row.getChildCount() != 2
                || !member(root, model, "tv_model") || !member(root, row, "fl_camera_lens")
                || !member(root, none, "tv_no_camera_lens") || !member(root, label, "tv_camera_lens")) {
            fail(session);
            return;
        }
        if (!GalleryLensPolicy.supported((int) layout.firstApi.invoke(null),
                (boolean) layout.nativeGate.invoke(null))) {
            fail(session);
            return;
        }
        session.bound = true;
        String name = GalleryLensPolicy.resource((String) layout.kind.get(data));
        if (name == null) return;
        Field stringId = InterfaceProbe.field(layout.strings.getDeclaredField(name), true, int.class);
        stringId.setAccessible(true);
        int id = stringId.getInt(null);
        if (!name.equals(label.getResources().getResourceEntryName(id))) return;
        String expected = label.getResources().getString(id);
        if (!GalleryLensPolicy.show((String) layout.model.get(data), model.getText(),
                layout.imageType.getLong(data), layout.videoType.getLong(data), row.getVisibility() == View.GONE,
                none.getVisibility() == View.GONE, label.getVisibility() == View.VISIBLE,
                expected, label.getText())) return;
        synchronized (this) {
            if (current != session) return;
            try {
                row.setVisibility(View.VISIBLE);
                session.expanded = row.getVisibility() == View.VISIBLE;
            } catch (RuntimeException | LinkageError | XposedFrameworkError failure) {
                fail(session);
                try { row.setVisibility(View.GONE); }
                catch (RuntimeException | LinkageError | XposedFrameworkError ignored) {}
            }
        }
    }

    synchronized JSONObject status() throws JSONException {
        return new JSONObject().put("requested", requested).put("installed", installed)
                .put("unavailable", unavailable).put("bound", current != null && current.bound)
                .put("expanded", current != null && current.expanded);
    }
}
