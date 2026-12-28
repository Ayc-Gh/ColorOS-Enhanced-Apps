// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import static io.github.oshin.windowcapture.GalleryFrameAccess.field;
import static io.github.oshin.windowcapture.GalleryFrameAccess.host;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.error.XposedFrameworkError;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import org.json.JSONException;
import org.json.JSONObject;

/** Offer the editor's own hidden background choice. Leave the active style and renderer alone. */
final class GalleryFrameAdapter {
    private static final String VISION = "com.oplus.aiunit.vision.";
    private static final String GALLERY = "com.oplus.gallery.";
    private static final String EDIT = GALLERY + "photoeditor.editingvvm.";
    private static final String UI = EDIT + "watermarkpersonalized.";

    private boolean requested, installed, unavailable;
    private volatile Session current;
    private static final class Session {
        volatile boolean matched, expanded, preserved;
        volatile Binding bound, tapped;
    }

    synchronized void refresh(SharedPreferences settings) {
        try {
            requested = settings != null && settings.getBoolean(GalleryFramePolicy.KEY, false);
        } catch (RuntimeException | LinkageError | XposedFrameworkError ignored) {
            requested = false;
        }
        if (!requested || unavailable || !installed) current = null;
        else if (current == null) current = new Session();
    }

    synchronized boolean requested() { return requested; }

    synchronized void unsupported(SharedPreferences settings) {
        unavailable = true;
        refresh(settings);
    }

    private synchronized void fail(Session context) {
        if (context == current) {
            unavailable = true;
            current = null;
        }
    }

    private static Object constant(Class<?> type, String name) throws ReflectiveOperationException {
        Field f = InterfaceProbe.field(type.getDeclaredField(name), true, type);
        if (!type.isEnum() || !f.isEnumConstant()) throw new NoSuchFieldException(name);
        f.setAccessible(true);
        return f.get(null);
    }

    private record Layout(Class<?> editor, Class<?> section, Field owner, Field view, Field camera,
                          Field model, Field selectedType, Field transfer, Field button, Field strip,
                          Field ringId, Field buttonId, Field stripId, GalleryFrameInput input,
                          GalleryFrameDefaults defaults, GalleryFramePolicy.Palette palette) {
        FrameLayout target(Object page, Object selected, String id) throws ReflectiveOperationException,
                android.content.pm.PackageManager.NameNotFoundException {
            if (page == null || page.getClass() != section || selected == null
                    || selectedType.get(page) != selected) return null;
            Activity a = (Activity) owner.get(page);
            if (a == null || a.getClass() != editor || a.isFinishing() || a.isDestroyed()
                    || !GalleryPolicy.HOST.equals(a.getPackageName())) return null;
            PackageInfo info = a.getPackageManager().getPackageInfo(GalleryPolicy.HOST, 0);
            if (!GalleryFramePolicy.supported(info.versionName, info.getLongVersionCode())) return null;
            ViewGroup root = (ViewGroup) view.get(page);
            if (root == null || camera.getBoolean(page)) return null;
            Object data = transfer.get(page);
            if (!input.matches(a.getIntent(), model.get(page), data) || !defaults.initial(data, id)) return null;
            View list = root.findViewById(stripId.getInt(null));
            if (!(list instanceof LinearLayout)
                    || !named(list, "rl_background_color_list")) return null;
            View cell = list.findViewById(buttonId.getInt(null));
            if (!(cell instanceof FrameLayout frame) || cell.getParent() != list
                    || !named(cell, "fl_select_color")) return null;
            View ring = cell.findViewById(ringId.getInt(null));
            return ring != null && named(ring, "iv_select_color_ring") ? frame : null;
        }

        private static boolean named(View view, String id) {
            return id.equals(view.getResources().getResourceEntryName(view.getId()));
        }
    }

    private static Field id(Class<?> cls, String name) throws NoSuchFieldException {
        Field f = InterfaceProbe.field(cls.getDeclaredField(name), true, int.class);
        f.setAccessible(true);
        return f;
    }

    synchronized void install(XposedInterface module, String pkg, String process, ClassLoader loader,
                              SharedPreferences settings) {
        refresh(settings);
        if (!requested || installed || unavailable) return;
        if (loader == null || !GalleryFramePolicy.eligible(Build.MODEL, pkg, process)) {
            unsupported(settings);
            return;
        }
        try {
            Class<?> section = host(UI + "WatermarkPersonalizedEditSection", loader);
            Class<?> base = host(EDIT + "BaseEditingSection", loader);
            Class<?> background = host(GALLERY + "framework.abilities.watermark.FrameBackgroundColor", loader);
            Class<?> type = host(UI + "SelectedType", loader);
            Class<?> ids = host(GALLERY + "photoeditor.R$id", loader);
            GalleryFrameDefaults defaults = new GalleryFrameDefaults(loader);
            GalleryFrameInput input = new GalleryFrameInput(loader,
                    constant(host(EDIT + "inputarguments.BaseImageType", loader), "STATIC"));
            if (!base.isAssignableFrom(section) || !type.isEnum()
                    || background.getEnumConstants().length != 4) throw new NoSuchFieldException(UI);
            Method show = InterfaceProbe.method(section.getDeclaredMethod("z0", background, int.class,
                    type, String.class, List.class), false, void.class);
            Method bind = InterfaceProbe.method(section.getDeclaredMethod("n0", host(VISION + "x7p0", loader)),
                    false, void.class);
            Method click = InterfaceProbe.method(section.getDeclaredMethod("onClick", View.class), false, void.class);
            InterfaceProbe.method(section.getDeclaredMethod("E0"), false, void.class);
            Layout layout = new Layout(host(GALLERY + "pictureeditorpage.PhotoEditorActivity", loader),
                    section, field(base, "e", host(GALLERY + "basebiz.uikit.activity.BaseActivity", loader)),
                    field(base, "d", ViewGroup.class), field(section, "j1", boolean.class),
                    field(base, "i", host(VISION + "zan0", loader)), field(section, "I0", type),
                    field(section, "b1", host(VISION + "wvo0", loader)),
                    field(section, "m0", FrameLayout.class), field(section, "l0", LinearLayout.class),
                    id(ids, "iv_select_color_ring"), id(ids, "fl_select_color"), id(ids, "rl_background_color_list"),
                    input, defaults,
                    new GalleryFramePolicy.Palette(constant(background, "WHITE"), constant(background, "BLACK"),
                            constant(background, "BLUR"), constant(background, "ABSORB")));
            installDefaults(module, click, defaults);
            module.deoptimize(bind);
            module.hook(show).intercept(chain -> {
                Session session = current;
                if (session == null || Looper.myLooper() != Looper.getMainLooper()
                        || !GalleryFramePolicy.template(chain.getArg(3))) return chain.proceed();
                Object page = chain.getThisObject();
                FrameLayout button;
                Object[] args;
                try {
                    List<?> palette = layout.palette.extend(chain.getArg(3), chain.getArg(0), chain.getArg(4));
                    button = palette == null ? null : layout.target(page, chain.getArg(2), (String) chain.getArg(3));
                    args = button == null ? null : chain.getArgs().toArray();
                    if (args != null) args[4] = palette;
                } catch (ReflectiveOperationException | android.content.pm.PackageManager.NameNotFoundException
                         | RuntimeException | LinkageError | XposedFrameworkError error) {
                    fail(session);
                    args = null;
                    button = null;
                }
                if (args == null || session != current) return chain.proceed();
                session.matched = true;
                Object result = chain.proceed(args);
                try {
                    if (session == current && layout.button.get(page) == button
                            && layout.strip.get(page) == button.getParent()
                            && button.getVisibility() == View.VISIBLE && button.hasOnClickListeners()) {
                        session.bound = new Binding(new WeakReference<>(layout.model.get(page)),
                                new WeakReference<>(button), (String) chain.getArg(3));
                        session.expanded = true;
                        if (android.text.TextUtils.isEmpty(button.getContentDescription())) {
                            var language = button.getResources().getConfiguration().getLocales().get(0).getLanguage();
                            button.setContentDescription("zh".equals(language) ? "从照片取色" : "Sample photo color");
                        }
                    }
                } catch (ReflectiveOperationException | RuntimeException | LinkageError
                         | XposedFrameworkError error) {
                    fail(session);
                }
                return result;
            });
            installed = true;
            refresh(settings);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError | XposedFrameworkError error) {
            unsupported(settings);
        }
    }

    private record Binding(WeakReference<Object> editor, WeakReference<FrameLayout> button, String id) {}
    private record Pending(Session session, GalleryFrameDefaults.Plan plan) {}
    private final ThreadLocal<Pending> confirming = new ThreadLocal<>();

    private void installDefaults(XposedInterface module, Method click, GalleryFrameDefaults defaults) {
        // The preference exporter has a single direct caller in this host version.
        // Do not hook exportExtInfo, which describes the actual edited image.
        module.deoptimize(defaults.apply);
        module.hook(defaults.export).intercept(chain -> {
            Pending pending = confirming.get();
            Object result = chain.proceed();
            if (pending == null || pending.session != current
                    || chain.getThisObject() != pending.plan.current()) return result;
            try {
                Object copy = defaults.preserve(pending.plan, chain.getThisObject(), result);
                if (copy != result) pending.session.preserved = true;
                return copy;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError | XposedFrameworkError error) {
                fail(pending.session);
                return result;
            }
        });
        module.hook(defaults.apply).intercept(chain -> {
            Pending previous = confirming.get();
            if (previous != null) confirming.remove();
            try {
                Session s = current;
                Binding choice = s == null ? null : s.tapped;
                if (choice != null) {
                    try {
                        var plan = defaults.plan(chain.getThisObject(), choice.editor.get(), choice.id);
                        if (plan != null && s == current) confirming.set(new Pending(s, plan));
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError | XposedFrameworkError error) {
                        fail(s);
                    }
                }
                return chain.proceed();
            } finally {
                if (previous == null) confirming.remove();
                else confirming.set(previous);
            }
        });
        module.hook(click).intercept(chain -> {
            Session s = current;
            Binding bound = s == null ? null : s.bound;
            if (bound != null && Looper.myLooper() == Looper.getMainLooper()) {
                try {
                    FrameLayout target = bound.button.get();
                    if (target != null && target == chain.getArg(0) && target.isShown() && target.isEnabled())
                        s.tapped = bound;
                } catch (RuntimeException | LinkageError | XposedFrameworkError error) {
                    fail(s);
                }
            }
            return chain.proceed();
        });
    }

    synchronized JSONObject status() throws JSONException {
        return new JSONObject().put("requested", requested).put("installed", installed)
                .put("unavailable", unavailable).put("matched", current != null && current.matched)
                .put("expanded", current != null && current.expanded)
                .put("tapped", current != null && current.tapped != null)
                .put("preserved", current != null && current.preserved);
    }
}
