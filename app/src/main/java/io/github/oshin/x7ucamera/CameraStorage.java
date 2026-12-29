// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import android.net.Uri;
import android.util.Log;
import io.github.libxposed.api.XposedInterface;
import io.github.oshin.windowcapture.CameraProfile;
import io.github.oshin.windowcapture.InterfaceProbe;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Redirect only settings owned by a successfully installed option, in this process only. */
final class CameraStorage {
    private static final String TAG = "X7UCameraSettings";
    private final CameraModule module;
    private final ClassLoader loader;
    private final LegacyCameraValues legacy;
    private final List<XposedInterface.HookHandle> hooks = new ArrayList<>();
    private final Set<String> active = ConcurrentHashMap.newKeySet();
    private final Map<Uri, Object> settings = new ConcurrentHashMap<>();
    private final VideoSwitchSession videoSwitches = new VideoSwitchSession();
    private boolean videoWidgetsInstalled;
    private CameraProfile storageLayout;
    private Constructor<?> settingsBuffer;
    private Method deferredRead;
    private volatile boolean centerReady;
    private volatile VideoLut customLut;
    private volatile StreetFilterAdapter street;
    private volatile VideoColourAdapter videoColors;
    private DirectorSource director;

    CameraStorage(CameraModule module, ClassLoader loader, String dataDir) {
        this.module = module;
        this.loader = loader;
        this.legacy = new LegacyCameraValues(dataDir);
    }

    void activate(CameraOption option, VideoLut adapter) {
        if (option == CameraOption.LOCK_LENS || option == CameraOption.LOCK_WB) {
            if (!videoWidgetsInstalled) throw new IllegalStateException("Video preference adapter unavailable");
            videoSwitches.activate(option);
        }
        if (option == CameraOption.LUT) customLut = adapter;
        active.addAll(CameraSessionKeys.forOption(option, storageLayout));
        if (option == CameraOption.CENTER) centerReady = true;
    }

    void release() { rollback(0); }

    void install(boolean needsReadHook) throws ReflectiveOperationException {
        var api = CameraProfile.findStorage(loader);
        storageLayout = api.layout();
        settingsBuffer = api.buffer();
        var storage = api.lookup();
        var read = api.repository().read();
        var write = api.repository().write();
        var clear = api.repository().clear();
        for (var method : List.of(storage, write, clear)) module.deoptimize(method);
        if (needsReadHook) module.deoptimize(read);
        try {
            attach(storage, chain -> {
                if (!(chain.getArg(0) instanceof Uri uri)) return chain.proceed();
                Object alternate = settings.get(uri);
                VideoColourAdapter colors = videoColors;
                if (alternate == null && colors != null) alternate = colors.lookup(uri);
                StreetFilterAdapter filters = street;
                if (alternate == null && filters != null) alternate = filters.lookup(uri);
                return alternate == null ? chain.proceed() : alternate;
            });
            deferredRead = needsReadHook ? null : read;
            if (needsReadHook) attach(read, this::readSetting);
            attach(write, chain -> {
                if (!(chain.getArg(0) instanceof Uri uri)) return chain.proceed();
                VideoColourAdapter colors = videoColors;
                if (colors != null && (colors.rejectMutation(uri)
                        || colors.staleIndex(uri, chain.getArg(2)))) return null;
                if (!isSetting(uri)) {
                    StreetFilterAdapter filters = street;
                    return filters == null ? chain.proceed() : filters.write(chain, uri);
                }
                if (videoSwitches.update(uri.getFragment(), chain.getArg(2))) return null;
                if (!prepareSetting(uri)) return null;
                VideoLut lut = customLut;
                if (lut != null) lut.writeSetting(uri.getFragment(), chain.getArg(2));
                return chain.proceed();
            });
            attach(clear, chain -> {
                if (!(chain.getArg(0) instanceof Uri uri)) return chain.proceed();
                VideoColourAdapter colors = videoColors;
                if (colors != null && colors.rejectMutation(uri)) return null;
                StreetFilterAdapter filters = street;
                if (filters != null && filters.isolateClear(uri)) return null;
                if (filters != null) filters.clear(uri);
                if (!isSetting(uri)) return chain.proceed();
                if (videoSwitches.update(uri.getFragment(), null)) return null;
                if (!prepareSetting(uri)) return null;
                VideoLut lut = customLut;
                if (lut != null) lut.writeSetting(uri.getFragment(), null);
                return chain.proceed();
            });
        } catch (RuntimeException | LinkageError error) {
            rollback(0);
            throw error;
        }
    }

    private Object readSetting(XposedInterface.Chain chain) throws Throwable {
        if (!(chain.getArg(0) instanceof Uri uri)) return chain.proceed();
        String key = uri.getFragment();
        VideoColourAdapter colors = videoColors;
        if (colors != null && VideoColourCatalog.INDEX.equals(key)) return colors.readStoredIndex(uri, chain);
        if (!isSetting(uri)) return chain.proceed();
        String videoValue = videoSwitches.read(key);
        if (videoValue != null && chain.getArg(1) == String.class) return videoValue;
        if (CameraSessionKeys.LEGACY.contains(key) && !settings.containsKey(uri)) {
            Object previous = legacy.read(key, chain.getArg(1));
            if (previous != null) return previous;
        }
        VideoLut lut = customLut;
        return lut == null ? chain.proceed() : lut.readSetting(key, chain);
    }

    boolean prepareVideoFormatStorage(Uri uri) {
        return !isSetting(uri) || !CameraSessionKeys.isVideoFormat(uri.getFragment()) || prepareSetting(uri);
    }

    private boolean prepareSetting(Uri uri) {
        if (settings.containsKey(uri)) return true;
        try {
            settings.putIfAbsent(uri, settingsBuffer.newInstance("x7u-video-lut"));
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            module.log(Log.ERROR, TAG, "Unable to isolate a camera setting", error);
            return false;
        }
    }

    private boolean isSetting(Uri uri) {
        if (uri == null || !CameraSessionKeys.accepts(active, uri.getScheme(), uri.getAuthority(), uri.getFragment()))
            return false;
        return VideoSwitchSession.owner(uri.getFragment()) == null
                || "/com.oplus.camera_preferences".equals(uri.getPath());
    }

    // Preference.x() calls super.z() directly. Preference.T() normally writes MMKV/SP
    // before the repository can see the change. Intercept both at the concrete widget.
    void installVideoSwitch(NativeCapabilities capabilities) throws ReflectiveOperationException {
        if (videoWidgetsInstalled) return;
        Class<?> widget = type("com.oplus.camera.ui.menu.CameraSwitchPreference");
        var name = InterfaceProbe.field(type("androidx.preference.Preference").getDeclaredField("m"),
                false, String.class);
        if (!java.lang.reflect.Modifier.isPublic(name.getModifiers()))
            throw new NoSuchFieldException("Video preference key");
        Method boolRead = InterfaceProbe.method(widget.getDeclaredMethod("x", boolean.class), false, boolean.class);
        Method textRead = InterfaceProbe.method(widget.getDeclaredMethod("z", String.class), false, String.class);
        Method write = InterfaceProbe.method(widget.getDeclaredMethod("T", boolean.class), false, void.class);
        for (Method method : List.of(boolRead, textRead, write)) module.deoptimize(method);
        int mark = hooks.size();
        try {
            XposedInterface.Hooker readWidget = chain -> {
                String key = (String) name.get(chain.getThisObject());
                CameraOption option = VideoSwitchSession.owner(key);
                if (option == null) return chain.proceed();
                capabilities.resolveForBinding(option);
                String current = videoSwitches.read(key);
                if (current == null) return chain.proceed();
                if (chain.getArg(0) instanceof Boolean) return "on".equals(current);
                return current;
            };
            attach(boolRead, readWidget);
            attach(textRead, readWidget);
            attach(write, chain -> {
                String key = (String) name.get(chain.getThisObject());
                CameraOption option = VideoSwitchSession.owner(key);
                if (option == null) return chain.proceed();
                capabilities.resolveForBinding(option);
                String value = Boolean.TRUE.equals(chain.getArg(0)) ? "on" : "off";
                if (!videoSwitches.update(key, value)) return chain.proceed();
                return null;
            });
            videoWidgetsInstalled = true;
        } catch (RuntimeException | LinkageError error) {
            rollback(mark);
            throw error;
        }
    }

    // A filter-only read hook belongs to the video option's rollback range. If a
    // legacy consumer already installed the repository read hook, reuse it.
    private VideoColourAdapter installVideoAdapter() throws ReflectiveOperationException {
        var adapter = new VideoColourAdapter(module, loader, settingsBuffer);
        adapter.install(this::attach);
        if (deferredRead != null) {
            module.deoptimize(deferredRead);
            attach(deferredRead, this::readSetting);
        }
        return adapter;
    }

    void installVideoColors() throws ReflectiveOperationException {
        int mark = hooks.size();
        try {
            videoColors = installVideoAdapter();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            rollback(mark);
            throw failure;
        }
    }

    String filterState(CameraOption option) {
        if (option == CameraOption.VIDEO_COLORS || option == CameraOption.DIRECTOR_VIDEO) {
            var colors = videoColors;
            if (colors == null) return null;
            return option == CameraOption.DIRECTOR_VIDEO ? colors.directorState() : colors.state();
        }
        StreetFilterAdapter current = street;
        return current == null ? null : current.state(option);
    }

    void installFilters(boolean enableStreet, boolean enableColors) throws ReflectiveOperationException {
        if (street != null) return; // One hook set, one ordered view and one session for both options.
        int mark = hooks.size();
        try {
            var adapter = new StreetFilterAdapter(module, loader, settingsBuffer, enableStreet, enableColors);
            adapter.install(this::attach);
            street = adapter;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            rollback(mark);
            throw error;
        }
    }

    // Installed after the independent RC5 consumers. A failed probe rolls back its own handles only.
    void installDirector(android.content.SharedPreferences prefs, boolean video) throws ReflectiveOperationException {
        int mark = hooks.size();
        try {
            var input = director;
            if (input == null) {
                input = new DirectorSource(loader, prefs);
                input.attach(this::attach);
            }
            if (video) {
                var adapter = videoColors;
                boolean includeColors = adapter != null;
                if (adapter == null) adapter = installVideoAdapter();
                adapter.installDirector(this::attach, input.video(), includeColors);
                videoColors = adapter;
            } else {
                var adapter = street;
                if (adapter == null) {
                    adapter = new StreetFilterAdapter(module, loader, settingsBuffer, false, false);
                    adapter.install(this::attach);
                }
                adapter.installDirector(this::attach, input);
                street = adapter;
            }
            director = input;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            rollback(mark);
            throw error;
        }
    }

    void installCenter() throws ReflectiveOperationException {
        int mark = hooks.size();
        try {
            CameraProfile.resolve(this::prepareCenter).install();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            rollback(mark);
            throw error;
        }
    }

    private CameraProfile.Installation prepareCenter(CameraProfile api) throws ReflectiveOperationException {
        Class<?> store = type(api.pick("com.oplus.camera.ui.menu.x", "com.oplus.camera.ui.menu.w"));
        Class<?> dataManager = type("com.oplus.camera.data.DataManager");
        var instance = dataManager.getMethod("getInstance");
        var key = type(api.pick("n9.d", "r9.d")).getField("J0");
        var read = dataManager.getMethod("b", key.getType(), Object.class);
        var write = dataManager.getMethod("g", key.getType(), Object.class);
        var displayValue = store.getDeclaredMethod("Z", String.class, String.class);
        var setValue = store.getDeclaredMethod("e1", String.class, String.class);
        InterfaceProbe.method(instance, true, dataManager);
        InterfaceProbe.method(read, false, Object.class);
        InterfaceProbe.method(write, false, void.class);
        InterfaceProbe.method(displayValue, false, String.class);
        InterfaceProbe.method(setValue, false, void.class);
        if (!java.lang.reflect.Modifier.isStatic(key.getModifiers())) throw new NoSuchFieldException("Indicator key");
        return () -> {
            module.deoptimize(displayValue);
            module.deoptimize(setValue);
            attach(displayValue, chain -> {
                if (!centerReady || !CameraSessionKeys.CENTER.equals(chain.getArg(0))) return chain.proceed();
                Object value = read.invoke(instance.invoke(null), key.get(null), "");
                return "".equals(value) ? chain.getArg(1) : value;
            });
            attach(setValue, chain -> {
                if (!centerReady || !CameraSessionKeys.CENTER.equals(chain.getArg(0))) return chain.proceed();
                write.invoke(instance.invoke(null), key.get(null), chain.getArg(1));
                return null;
            });
        };
    }

    private void rollback(int mark) {
        while (hooks.size() > mark) {
            try {
                hooks.remove(hooks.size() - 1).unhook();
            } catch (RuntimeException | LinkageError error) {
                module.log(Log.WARN, TAG, "Settings hook cleanup failed", error);
            }
        }
    }

    private Class<?> type(String name) throws ClassNotFoundException { return Class.forName(name, false, loader); }

    private void attach(Method method, XposedInterface.Hooker hooker) { hooks.add(module.hook(method).intercept(hooker)); }
}
