// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import static io.github.oshin.windowcapture.KeyboardStyle.Option.*;
import static io.github.oshin.windowcapture.KeyboardBlurPolicy.requireField;
import static io.github.oshin.windowcapture.KeyboardBlurPolicy.requireMethod;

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
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Extends keyboard appearance for supported editors in selected apps. */
public final class KeyboardBlurEntry extends XposedModule {
    private static final String TAG = "CTOOL-KeyboardBlur";
    private final AdapterRuntime runtime = new AdapterRuntime(KeyboardBlurPolicy.HOST);
    private final AtomicBoolean installed = new AtomicBoolean();
    private final AtomicInteger extended = new AtomicInteger();
    private final AtomicInteger radiusWrites = new AtomicInteger();
    private final ThreadLocal<EditorTarget> blurEditor = new ThreadLocal<>();
    private volatile SharedPreferences preferences;
    private String processName;
    private RadiusAdapter radiusAdapter;
    private KeyboardKeys keys;
    private KeyboardPopup popup;
    private KeyboardCandidates candidates;
    private Field serviceField;
    private KeyboardStyle appearance = KeyboardStyle.DEFAULT;
    private Words words;
    private EditorTarget activeEditor = new EditorTarget(null);
    private final AtomicBoolean refreshFailed = new AtomicBoolean();

    // EditorInfo is mutable. Pin the package for this update and keep only
    // a weak reference to the editor between draw callbacks.
    private static final class EditorTarget extends WeakReference<EditorInfo> {
        private final String packageName;

        EditorTarget(EditorInfo editor) {
            super(editor);
            packageName = editor == null ? null : editor.packageName;
        }

        boolean matches(EditorInfo current) {
            return current != null && get() == current && KeyboardBlurPolicy.matchesAppearance(
                    packageName, current.packageName, current.inputType, current.imeOptions);
        }
    }

    @Override public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param) {
        processName = param.getProcessName();
    }

    @Override public void onPackageReady(XposedModuleInterface.PackageReadyParam param) {
        if (!KeyboardBlurPolicy.HOST.equals(param.getPackageName())
                || !KeyboardBlurPolicy.HOST.equals(processName)
                || !installed.compareAndSet(false, true)) return;
        runtime.arm(this, report -> {
            JSONObject keyboard = new JSONObject().put("loadedModuleApk", getModuleApplicationInfo().sourceDir);
            report.put("keyboardBlur", keyboard);
            Map<String, ?> config = readSettings();
            Boolean sample = config == null ? null : enabled(config);
            if (!HostConfiguration.reportSwitch(report, sample)) return;
            keyboard.put("enabled", sample.booleanValue())
                    .put("selectedCount", selectedPackages(config).size())
                    .put("extended", extended.get())
                    .put("radiusReady", runtime.ready() && radiusAdapter != null)
                    .put("radiusPx", KeyboardBlurPolicy.customRadius(config.get(Config.KEYBOARD_BLUR_RADIUS)))
                    .put("radiusWrites", radiusWrites.get())
                    .put("style", new JSONObject(KeyboardStyle.from(config).snapshot()));
            describeControls(keyboard);
        });
        if (!runtime.checkHost()) return;
        try {
            ClassLoader loader = param.getClassLoader();
            KeyboardHost.Input input = KeyboardHost.resolve(loader);
            KeyboardHost host = input.host();
            Method applyBlur = input.apply();
            // Only the exact editor inside the stock applyBlurEnable path. A standalone
            // query for a transient dummy editor must keep its original result.
            deoptimize(input.updateEditor());
            deoptimize(input.updateInput());
            deoptimize(applyBlur);
            hook(applyBlur).intercept(chain -> {
                EditorTarget previous = blurEditor.get();
                EditorInfo editor = runtime.ready() && Boolean.FALSE.equals(chain.getArg(1))
                        && chain.getArg(0) instanceof EditorInfo current ? current : null;
                if (supportsAppearance(editor)) {
                    blurEditor.set(new EditorTarget(editor));
                } else {
                    blurEditor.remove();
                }
                try {
                    Object result = chain.proceed();
                    if (editor != null) updateAppearance(editor);
                    return result;
                } finally {
                    if (previous == null) blurEditor.remove();
                    else blurEditor.set(previous);
                }
            });
            runtime.path();
            hook(input.supportsBlur()).intercept(chain -> {
                Object result = chain.proceed();
                EditorTarget target = blurEditor.get();
                if (!Boolean.FALSE.equals(result) || target == null
                        || !(chain.getArg(0) instanceof EditorInfo editor) || !target.matches(editor)
                        || !shouldExtend(target.packageName, settings())) return result;
                extended.incrementAndGet();
                runtime.hit();
                return true;
            });
            runtime.path();
            try {
                radiusAdapter = new RadiusAdapter(loader, host);
                runtime.path();
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                log(Log.WARN, TAG, "Native keyboard radius adapter unavailable", error);
            }
            installAppearance(loader, host);
            runtime.loaded();
            log(Log.INFO, TAG, "Installed native keyboard appearance adapter " + host);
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
                // The editor and explicit-selection checks above still apply.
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

    private static boolean supportsAppearance(EditorInfo editor) {
        return editor != null && KeyboardBlurPolicy.supportsAppearance(
                editor.packageName, editor.inputType, editor.imeOptions);
    }

    private KeyboardStyle requestedStyle(EditorInfo editor) {
        if (!supportsAppearance(editor)) return KeyboardStyle.DEFAULT;
        Map<String, ?> config = settings();
        KeyboardStyle style = KeyboardStyle.from(config);
        return style != KeyboardStyle.DEFAULT && shouldExtend(editor.packageName, config)
                ? style : KeyboardStyle.DEFAULT;
    }

    private void installAppearance(ClassLoader loader, KeyboardHost host) {
        try {
            Class<?> service = Class.forName("com.oplus.keyboard.service.ImeService", false, loader);
            Class<?> owner = Class.forName("com.oplus.keyboard.b", false, loader);
            serviceField = requireField(owner, "c", true, service);
            Method start = requireMethod(service, "onStartInputView", false, void.class, EditorInfo.class, boolean.class);
            Method finish = requireMethod(service, "onFinishInputView", false, void.class, boolean.class);
            Method end = requireMethod(service, "onFinishInput", false, void.class);
            hook(start).intercept(chain -> {
                Object result = chain.proceed();
                if (runtime.ready() && chain.getThisObject() instanceof InputMethodService ime) {
                    updateAppearance(ime.getCurrentInputEditorInfo());
                }
                return result;
            });
            for (Method stop : new Method[]{finish, end}) hook(stop).intercept(chain -> {
                try { return chain.proceed(); }
                finally {
                    if (runtime.ready() && read(serviceField, null) == chain.getThisObject()) updateAppearance(null);
                }
            });
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            log(Log.WARN, TAG, "Optional keyboard lifecycle unavailable", unavailable);
            return;
        }
        try {
            popup = new KeyboardPopup(this, loader, host, this::activeStyle);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            log(Log.WARN, TAG, "Optional key preview adapter unavailable", unavailable);
        }
        try {
            keys = new KeyboardKeys(this, loader, host, this::activeStyle);
            runtime.path();
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            log(Log.WARN, TAG, "Optional key drawing adapter unavailable", unavailable);
        }
        try {
            candidates = new KeyboardCandidates(this, loader, host, this::activeWords);
            runtime.path();
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            log(Log.WARN, TAG, "Optional candidate color adapter unavailable", unavailable);
        }
    }

    private KeyboardStyle activeStyle() {
        if (appearance == KeyboardStyle.DEFAULT || Looper.myLooper() != Looper.getMainLooper())
            return KeyboardStyle.DEFAULT;
        if (!(read(serviceField, null) instanceof InputMethodService ime)
                || !activeEditor.matches(ime.getCurrentInputEditorInfo()))
            return KeyboardStyle.DEFAULT;
        return appearance;
    }

    private KeyboardCandidates.Colors activeWords() {
        return activeStyle().words() ? words : null;
    }

    private final SharedPreferences.OnSharedPreferenceChangeListener styleChanged = (prefs, key) -> {
        if (key != null && !key.startsWith("keyboard_")) return;
        new android.os.Handler(Looper.getMainLooper()).post(() -> {
            if (prefs != preferences || !runtime.ready()) return;
            EditorInfo editor = activeEditor.get();
            if (editor != null) updateAppearance(editor);
        });
    };

    private void updateAppearance(EditorInfo editor) {
        if (Looper.myLooper() != Looper.getMainLooper()) return;
        if (editor != null && serviceField != null
                && (!(read(serviceField, null) instanceof InputMethodService ime)
                || ime.getCurrentInputEditorInfo() != editor)) return;
        try {
            EditorTarget target = new EditorTarget(editor);
            KeyboardStyle next = requestedStyle(editor);
            boolean changed = !next.equals(appearance);
            activeEditor = target;
            appearance = next;
            words = next.words() ? new Words(next.optional(PINYIN), next.optional(CANDIDATE), next.optional(FIRST)) : null;
            // An unchanged blur flag does not guarantee that the root or the editor is unchanged.
            if (radiusAdapter != null) radiusAdapter.refresh(editor, next);
            if (changed && popup != null) popup.refresh();
            if (changed && keys != null) keys.refresh();
            if (changed && candidates != null) candidates.refresh();
        } catch (RuntimeException | LinkageError failure) {
            appearance = KeyboardStyle.DEFAULT;
            activeEditor = new EditorTarget(null);
            words = null;
            if (refreshFailed.compareAndSet(false, true))
                log(Log.WARN, TAG, "Keyboard appearance refresh unavailable");
        }
    }

    private record Words(Integer pinyin, Integer candidate, Integer first) implements KeyboardCandidates.Colors {}

    private void describeControls(JSONObject target) throws org.json.JSONException {
        target.put("materialReady", radiusAdapter != null && radiusAdapter.material != null)
                .put("keyReady", keys != null && keys.capReady)
                .put("textReady", keys != null && keys.textReady)
                .put("popupReady", popup != null)
                .put("iconReady", keys != null && keys.iconReady)
                .put("highlightReady", keys != null && keys.edges.lightReady)
                .put("shadowReady", keys != null && keys.edges.shadowReady)
                .put("pinyinReady", candidates != null && candidates.pinyinReady())
                .put("barReady", candidates != null && candidates.barReady())
                .put("expandedReady", candidates != null && candidates.expandedReady());
    }

    private final class RadiusAdapter {
        private KeyboardMaterial material;
        private final Field service, keyboard, helper, owner, background, manager;
        private final Method stockBlurEnabled, setRadius;
        private final ThreadLocal<RadiusWrite> pending = new ThreadLocal<>();
        private final AtomicReference<AppliedRadius> applied = new AtomicReference<>();

        RadiusAdapter(ClassLoader loader, KeyboardHost host) throws ReflectiveOperationException {
            Class<?> ime = Class.forName("com.oplus.keyboard.service.ImeService", false, loader);
            Class<?> container = Class.forName("com.oplus.keyboard.input.view.container." + host.name("r", "s"), false, loader);
            Class<?> renderer = Class.forName(host.name("com.heytap.common.bean.d", "androidx.work.impl.z"), false, loader);
            Class<?> viewRoot = Class.forName("com.oplus.view.ViewRootManager", false, loader);
            service = requireField(Class.forName("com.oplus.keyboard.b", false, loader), "c", true, ime);
            keyboard = requireField(ime, "f", false, container);
            helper = requireField(container, host.name("t", "x"), false, renderer);
            // The renderer uses Object slots. Verify the actual objects again at the point of use.
            owner = requireField(renderer, host.name("c", "b"), false, Object.class, container);
            background = requireField(renderer, host.name("d", "c"), false, Object.class, Drawable.class);
            manager = requireField(renderer, host.name("e", "d"), false, Object.class, viewRoot);
            Class<?> settings = Class.forName("com.oplus.keyboard.base.util.f", false, loader);
            Class<?> animation = Class.forName("com.coui.appcompat.anim.ability.e", false, loader);
            stockBlurEnabled = requireMethod(settings, "b", true, boolean.class);
            Method render = requireMethod(renderer, host.name("i", "h"), false, void.class);
            setRadius = requireMethod(viewRoot, "setBlurRadius", false, void.class, int.class);
            Method runAnimation = requireMethod(animation, "run", false, void.class);
            Method refreshBackground = requireMethod(renderer, host.name("e", "d"), false, void.class);
            if (!InputMethodService.class.isAssignableFrom(ime) || !View.class.isAssignableFrom(container)) {
                throw new NoSuchFieldException("Unexpected keyboard service or view");
            }
            deoptimize(runAnimation);
            deoptimize(refreshBackground);
            deoptimize(render);
            try {
                material = new KeyboardMaterial(KeyboardBlurEntry.this, loader, host, viewRoot,
                        () -> pending.get() == null ? null : pending.get().style());
                runtime.path();
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                log(Log.WARN, TAG, "Optional keyboard material adapter unavailable", unavailable);
            }
            hook(setRadius).intercept(chain -> {
                RadiusWrite write = pending.get();
                if (write == null || write.manager() != chain.getThisObject()
                        || !Integer.valueOf(KeyboardBlurPolicy.STOCK_RADIUS).equals(chain.getArg(0))) {
                    Object result = chain.proceed();
                    AppliedRadius previous = applied.get();
                    if (previous != null && previous.manager().get() == chain.getThisObject()
                            && !Integer.valueOf(previous.style().or(BLUR, KeyboardBlurPolicy.STOCK_RADIUS)).equals(chain.getArg(0))) {
                        KeyboardStyle retained = previous.style().afterNativeRadiusChange();
                        applied.compareAndSet(previous, material != null && retained.material()
                                ? new AppliedRadius(previous.manager(), previous.drawable(), retained) : null);
                    }
                    return result;
                }
                Object result = write.style().has(BLUR)
                        ? chain.proceed(new Object[]{write.style().get(BLUR)}) : chain.proceed();
                if (read(background, write.renderer()) instanceof Drawable drawable)
                    remember(write.manager(), drawable, write.style(), true);
                return result;
            });
            hook(render).intercept(chain -> {
                if (!runtime.ready() || Looper.myLooper() != Looper.getMainLooper()) return chain.proceed();
                Object target = chain.getThisObject();
                Object root = read(manager, target);
                if (!(read(service, null) instanceof InputMethodService imeService)
                        || !setRadius.getDeclaringClass().isInstance(root)
                        || !(read(keyboard, imeService) instanceof View keyboardView)
                        || read(owner, target) != keyboardView) {
                    return chain.proceed();
                }
                KeyboardStyle style = requestedStyle(imeService.getCurrentInputEditorInfo());
                RadiusWrite previous = pending.get();
                pending.set(new RadiusWrite(target, root, style));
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

        private void refresh(EditorInfo editor, KeyboardStyle style) {
            if (Looper.myLooper() != Looper.getMainLooper()) return;
            AppliedRadius previous = applied.get();
            if (!style.has(BLUR) && !style.material() && previous == null) return;
            if (!(read(service, null) instanceof InputMethodService imeService)
                    || editor != null && imeService.getCurrentInputEditorInfo() != editor
                    || !(read(keyboard, imeService) instanceof View container)) return;
            Object renderer = read(helper, container);
            if (renderer == null || !(read(background, renderer) instanceof Drawable drawable)
                    || !(drawable.getCallback() instanceof View view) || view.getBackground() != drawable
                    || !view.isAttachedToWindow() || view.getRootView() != container.getRootView()
                    || !drawable.isVisible()) return;
            Object root = read(manager, renderer);
            if (!setRadius.getDeclaringClass().isInstance(root) || read(owner, renderer) != container) return;
            KeyboardStyle before = previous != null && previous.manager().get() == root
                    && previous.drawable().get() == drawable ? previous.style() : KeyboardStyle.DEFAULT;
            boolean radiusChanged = style.get(BLUR) != before.get(BLUR);
            boolean tintChanged = material != null &&
                    (style.get(BASE) != before.get(BASE) || style.get(MATERIAL) != before.get(MATERIAL));
            if (!radiusChanged && !tintChanged) return;
            try {
                if (!Boolean.TRUE.equals(stockBlurEnabled.invoke(null))) return;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { return; }
            KeyboardStyle result = style;
            if (tintChanged) {
                try { material.refresh(root, style); }
                catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                    result = result.with(BASE, before.get(BASE)).with(MATERIAL, before.get(MATERIAL));
                }
            }
            if (radiusChanged) {
                try { setRadius.invoke(root, style.or(BLUR, KeyboardBlurPolicy.STOCK_RADIUS)); }
                catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                    result = result.with(BLUR, before.get(BLUR));
                }
            }
            remember(root, drawable, result, radiusChanged && result.get(BLUR) == style.get(BLUR));
        }

        private void remember(Object root, Drawable drawable, KeyboardStyle style, boolean wroteRadius) {
            if (style.has(BLUR) || material != null && style.material()) {
                applied.set(new AppliedRadius(new WeakReference<>(root), new WeakReference<>(drawable), style));
                if (wroteRadius && style.has(BLUR)) radiusWrites.incrementAndGet();
            } else {
                AppliedRadius previous = applied.get();
                if (previous != null && previous.manager().get() == root) applied.compareAndSet(previous, null);
            }
        }

        private record AppliedRadius(WeakReference<Object> manager, WeakReference<Drawable> drawable,
                                     KeyboardStyle style) {}
        private record RadiusWrite(Object renderer, Object manager, KeyboardStyle style) {}
    }

    private static Object read(Field field, Object receiver) {
        try {
            return field.get(receiver);
        } catch (IllegalAccessException | RuntimeException ignored) {
            return null;
        }
    }

    private Application hostApplication() {
        Application current = runtime.application();
        return current != null ? current : HostEnvironment.applicationFor(KeyboardBlurPolicy.HOST);
    }

    private SharedPreferences preferences() {
        SharedPreferences current = preferences;
        if (current != null) return current;
        Application app = hostApplication();
        UserManager users = app != null ? app.getSystemService(UserManager.class) : null;
        if (users == null || !users.isUserUnlocked()) return null;
        // The IME may have loaded before the first unlock, so retry on a later editor update.
        synchronized (this) {
            if (preferences == null) {
                preferences = getRemotePreferences(Config.PREFS);
                try { preferences.registerOnSharedPreferenceChangeListener(styleChanged); }
                catch (RuntimeException | LinkageError ignored) { /* Read again on the next ordinary editor. */ }
            }
            return preferences;
        }
    }

    private Map<String, ?> settings() {
        Map<String, ?> values = readSettings();
        return values != null ? values : Map.of();
    }

    private Map<String, ?> readSettings() {
        try {
            SharedPreferences prefs = preferences();
            return prefs != null ? prefs.getAll() : null;
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static boolean enabled(Map<String, ?> config) {
        return Boolean.TRUE.equals(config.get(Config.KEYBOARD_BLUR_ENABLED));
    }

    private static Set<?> selectedPackages(Map<String, ?> config) {
        return config.get(Config.KEYBOARD_BLUR_PACKAGES) instanceof Set<?> packages ? packages : Set.of();
    }
}
