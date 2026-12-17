// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import android.app.Application;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.inputmethodservice.InputMethodService;
import android.os.Looper;
import android.os.Process;
import android.os.UserManager;
import android.util.Log;
import android.view.View;
import android.view.inputmethod.EditorInfo;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

import org.json.JSONObject;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Extends the stock material background only during ordinary editor updates. */
public final class KeyboardBlurEntry extends XposedModule {
    private static final String TAG = "ColorOSEnhance-KeyboardBlur";
    private final AdapterRuntime runtime = new AdapterRuntime(KeyboardBlurPolicy.HOST);
    private final AtomicBoolean installed = new AtomicBoolean();
    private final AtomicInteger extended = new AtomicInteger();
    private final AtomicInteger radiusWrites = new AtomicInteger();
    private final ThreadLocal<EditorInfo> blurEditor = new ThreadLocal<>();
    private volatile SharedPreferences preferences;
    private volatile Application application;
    private Method currentApplication;
    private String processName;
    private RadiusAdapter radiusAdapter;

    @Override public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param) {
        processName = param.getProcessName();
    }

    @Override public void onPackageReady(XposedModuleInterface.PackageReadyParam param) {
        if (!KeyboardBlurPolicy.HOST.equals(param.getPackageName())
                || !KeyboardBlurPolicy.HOST.equals(processName)
                || !installed.compareAndSet(false, true)) return;
        runtime.arm(this, this::requested, report -> {
            Map<String, ?> config = settings();
            report.put("keyboardBlur", new JSONObject()
                    .put("loadedModuleApk", getModuleApplicationInfo().sourceDir)
                    .put("enabled", runtime.ready() && enabled(config))
                    .put("selectedCount", selectedPackages(config).size())
                    .put("extended", extended.get())
                    .put("radiusReady", runtime.ready() && radiusAdapter != null)
                    .put("radiusPx", KeyboardBlurPolicy.customRadius(config.get(Config.KEYBOARD_BLUR_RADIUS)))
                    .put("radiusWrites", radiusWrites.get()));
        });
        if (!runtime.check(this)) return;
        try {
            currentApplication = Class.forName("android.app.ActivityThread").getMethod("currentApplication");
            ClassLoader loader = param.getClassLoader();
            Class<?> inputConnectManager = Class.forName("com.oplus.keyboard.input.manager.v", false, loader);
            Class<?> appInfoUtils = Class.forName("com.oplus.drs.core.db.a", false, loader);
            Method applyBlur = inputConnectManager.getDeclaredMethod("a", EditorInfo.class, boolean.class);
            Method nativeAllowlist = appInfoUtils.getDeclaredMethod("D", EditorInfo.class);
            if (!Modifier.isStatic(applyBlur.getModifiers()) || applyBlur.getReturnType() != void.class
                    || !Modifier.isStatic(nativeAllowlist.getModifiers())
                    || nativeAllowlist.getReturnType() != boolean.class) {
                throw new NoSuchMethodException("Unexpected keyboard blur signatures");
            }
            // Restrict the app classifier to the exact editor inside the stock applyBlurEnable path.
            // The standalone check for a transient dummy editor in v.l retains the stock result.
            deoptimize(inputConnectManager.getDeclaredMethod("h", EditorInfo.class));
            deoptimize(inputConnectManager.getDeclaredMethod("l", boolean.class, boolean.class));
            deoptimize(applyBlur);
            hook(applyBlur).intercept(chain -> {
                EditorInfo previous = blurEditor.get();
                EditorInfo editor = runtime.ready() && Boolean.FALSE.equals(chain.getArg(1))
                        && chain.getArg(0) instanceof EditorInfo current ? current : null;
                if (editor != null && KeyboardBlurPolicy.isOrdinaryEditor(editor.inputType, editor.imeOptions)) {
                    blurEditor.set(editor);
                } else {
                    blurEditor.remove();
                }
                try {
                    Object result = chain.proceed();
                    if (editor != null && radiusAdapter != null) radiusAdapter.refresh(editor);
                    return result;
                } finally {
                    if (previous == null) blurEditor.remove();
                    else blurEditor.set(previous);
                }
            });
            runtime.path();
            hook(nativeAllowlist).intercept(chain -> {
                Object result = chain.proceed();
                EditorInfo editor = blurEditor.get();
                if (!Boolean.FALSE.equals(result) || editor == null || chain.getArg(0) != editor
                        || !shouldExtend(editor.packageName, settings())) return result;
                extended.incrementAndGet();
                runtime.hit();
                return true;
            });
            runtime.path();
            try {
                radiusAdapter = new RadiusAdapter(loader);
                runtime.path();
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                log(Log.WARN, TAG, "Native keyboard radius adapter unavailable", error);
            }
            runtime.loaded();
            log(Log.INFO, TAG, "Installed native keyboard appearance adapter");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            runtime.failed("质感模糊接口不匹配，已保留原生行为");
            log(Log.WARN, TAG, "Native keyboard appearance adapter unavailable", error);
        }
    }

    private boolean shouldExtend(String packageName, Map<String, ?> config) {
        if (!KeyboardBlurPolicy.isEligibleTarget(packageName)) return false;
        if (!enabled(config) || !selectedPackages(config).contains(packageName)) return false;
        Application app = hostApplication();
        if (app == null) return false;
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(packageName);
        try {
            var matches = app.getPackageManager().queryIntentActivities(launcher, 0);
            if (matches.isEmpty() && radiusAdapter != null) {
                // Package visibility in the IME can be narrower than in the manager.
                // The ordinary-editor and explicit-selection checks above still apply.
                return radiusAdapter.matchesSelectedBinding(packageName, config.get(Config.KEYBOARD_BLUR_IDENTITIES));
            }
            for (ResolveInfo result : matches) {
                ActivityInfo activity = result.activityInfo;
                ApplicationInfo info = activity != null ? activity.applicationInfo : null;
                if (info != null && packageName.equals(activity.packageName) && activity.enabled
                        && activity.exported && info.enabled && Process.isApplicationUid(info.uid)
                        && (info.flags & ApplicationInfo.FLAG_SUSPENDED) == 0) return true;
            }
        } catch (RuntimeException error) {
            return false;
        }
        return false;
    }

    private final class RadiusAdapter {
        private final Field service, keyboard, helper, owner, background, manager;
        private final Method stockBlurEnabled, setRadius;
        private final ThreadLocal<RadiusWrite> pending = new ThreadLocal<>();
        private final AtomicReference<AppliedRadius> applied = new AtomicReference<>();

        RadiusAdapter(ClassLoader loader) throws ReflectiveOperationException {
            Class<?> ime = Class.forName("com.oplus.keyboard.service.ImeService", false, loader);
            Class<?> container = Class.forName("com.oplus.keyboard.input.view.container.r", false, loader);
            Class<?> renderer = Class.forName("com.heytap.common.bean.d", false, loader);
            Class<?> viewRoot = Class.forName("com.oplus.view.ViewRootManager", false, loader);
            service = field(Class.forName("com.oplus.keyboard.b", false, loader), "c");
            keyboard = field(ime, "f");
            helper = field(container, "t");
            owner = field(renderer, "c");
            background = field(renderer, "d");
            manager = field(renderer, "e");
            stockBlurEnabled = Class.forName("com.oplus.keyboard.base.util.f", false, loader).getDeclaredMethod("b");
            Method render = renderer.getDeclaredMethod("i");
            setRadius = viewRoot.getDeclaredMethod("setBlurRadius", int.class);
            if (render.getReturnType() != void.class || setRadius.getReturnType() != void.class
                    || stockBlurEnabled.getReturnType() != boolean.class || service.getType() != ime
                    || keyboard.getType() != container || helper.getType() != renderer) {
                throw new NoSuchMethodException("Unexpected keyboard background signatures");
            }
            deoptimize(Class.forName("com.coui.appcompat.anim.ability.e", false, loader).getDeclaredMethod("run"));
            deoptimize(renderer.getDeclaredMethod("e"));
            deoptimize(render);
            hook(setRadius).intercept(chain -> {
                RadiusWrite write = pending.get();
                if (write == null || write.manager() != chain.getThisObject()
                        || !Integer.valueOf(KeyboardBlurPolicy.STOCK_RADIUS).equals(chain.getArg(0))) {
                    Object result = chain.proceed();
                    AppliedRadius previous = applied.get();
                    if (previous != null && previous.manager().get() == chain.getThisObject()
                            && !Integer.valueOf(previous.radius()).equals(chain.getArg(0))) {
                        applied.compareAndSet(previous, null);
                    }
                    return result;
                }
                Object result = write.radius() == 0 ? chain.proceed() : chain.proceed(new Object[]{write.radius()});
                if (read(background, write.renderer()) instanceof Drawable drawable)
                    remember(write.manager(), drawable, write.radius());
                return result;
            });
            hook(render).intercept(chain -> {
                if (!runtime.ready() || Looper.myLooper() != Looper.getMainLooper()) return chain.proceed();
                Object target = chain.getThisObject();
                Object root = read(manager, target);
                if (!(read(service, null) instanceof InputMethodService imeService) || root == null
                        || read(owner, target) != read(keyboard, imeService)) {
                    return chain.proceed();
                }
                int radius = requestedRadius(imeService.getCurrentInputEditorInfo());
                RadiusWrite previous = pending.get();
                pending.set(new RadiusWrite(target, root, radius));
                try {
                    return chain.proceed();
                } finally {
                    if (previous == null) pending.remove();
                    else pending.set(previous);
                }
            });
        }

        private boolean matchesSelectedBinding(String packageName, Object identities) {
            if (Looper.myLooper() != Looper.getMainLooper()
                    || !(read(service, null) instanceof InputMethodService ime)) return false;
            var binding = ime.getCurrentInputBinding();
            var active = ime.getCurrentInputEditorInfo();
            return binding != null && active != null && packageName.equals(active.packageName)
                    && Process.isApplicationUid(binding.getUid())
                    && KeyboardBlurPolicy.matchesBoundApp(packageName, binding.getUid(), identities);
        }

        private void refresh(EditorInfo editor) {
            if (Looper.myLooper() != Looper.getMainLooper()) return;
            int radius = requestedRadius(editor);
            AppliedRadius previous = applied.get();
            if (radius == 0 && previous == null) return;
            if (!(read(service, null) instanceof InputMethodService imeService) || imeService.getCurrentInputEditorInfo() != editor
                    || !(read(keyboard, imeService) instanceof View container)) return;
            Object renderer = read(helper, container);
            if (renderer == null || !(read(background, renderer) instanceof Drawable drawable)
                    || !(drawable.getCallback() instanceof View view) || view.getBackground() != drawable
                    || !view.isAttachedToWindow() || view.getRootView() != container.getRootView()
                    || !drawable.isVisible()) return;
            Object root = read(manager, renderer);
            if (root == null) return;
            int previousRadius = previous != null && previous.manager().get() == root
                    && previous.drawable().get() == drawable ? previous.radius() : 0;
            if (radius == previousRadius) return;
            // The same drawable can outlive a change of editor with no change in the native blur flag.
            // Refresh only a background which the stock renderer has already attached.
            try {
                if (!Boolean.TRUE.equals(stockBlurEnabled.invoke(null))) return;
                setRadius.invoke(root, radius == 0 ? KeyboardBlurPolicy.STOCK_RADIUS : radius);
                remember(root, drawable, radius);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // The normal stock redraw is still available for this editor.
            }
        }

        private int requestedRadius(EditorInfo editor) {
            Map<String, ?> config = settings();
            int radius = KeyboardBlurPolicy.customRadius(config.get(Config.KEYBOARD_BLUR_RADIUS));
            return radius != 0 && editor != null && KeyboardBlurPolicy.isOrdinaryEditor(editor.inputType, editor.imeOptions)
                    && shouldExtend(editor.packageName, config) ? radius : 0;
        }

        private void remember(Object manager, Drawable drawable, int radius) {
            if (radius != 0) {
                applied.set(new AppliedRadius(new WeakReference<>(manager), new WeakReference<>(drawable), radius));
                radiusWrites.incrementAndGet();
            } else {
                AppliedRadius previous = applied.get();
                if (previous != null && previous.manager().get() == manager) applied.compareAndSet(previous, null);
            }
        }

        private record AppliedRadius(WeakReference<Object> manager, WeakReference<Drawable> drawable, int radius) {}
        private record RadiusWrite(Object renderer, Object manager, int radius) {}
    }

    private static Field field(Class<?> type, String name) throws ReflectiveOperationException {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static Object read(Field field, Object receiver) {
        try {
            return field.get(receiver);
        } catch (IllegalAccessException | RuntimeException ignored) {
            return null;
        }
    }

    private Application hostApplication() {
        if (application != null) return application;
        Method accessor = currentApplication;
        if (accessor == null) return null;
        try {
            if (accessor.invoke(null) instanceof Application app
                    && KeyboardBlurPolicy.HOST.equals(app.getPackageName())) application = app;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
        return application;
    }

    private SharedPreferences preferences() {
        SharedPreferences current = preferences;
        if (current != null) return current;
        Application app = hostApplication();
        UserManager users = app != null ? app.getSystemService(UserManager.class) : null;
        if (users == null || !users.isUserUnlocked()) return null;
        // The IME may have loaded before the first unlock, so retry on a later editor update.
        synchronized (this) {
            if (preferences == null) preferences = getRemotePreferences(Config.PREFS);
            return preferences;
        }
    }

    private boolean requested() {
        return enabled(settings());
    }

    private Map<String, ?> settings() {
        try {
            SharedPreferences prefs = preferences();
            return prefs != null ? prefs.getAll() : Map.of();
        } catch (RuntimeException ignored) {
            return Map.of();
        }
    }

    private static boolean enabled(Map<String, ?> config) {
        return Boolean.TRUE.equals(config.get(Config.KEYBOARD_BLUR_ENABLED));
    }

    private static Set<?> selectedPackages(Map<String, ?> config) {
        return config.get(Config.KEYBOARD_BLUR_PACKAGES) instanceof Set<?> packages ? packages : Set.of();
    }
}
