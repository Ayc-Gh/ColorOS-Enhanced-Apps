// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import io.github.libxposed.api.XposedInterface;
import io.github.oshin.windowcapture.CameraProfile;
import io.github.oshin.windowcapture.InterfaceProbe;
import java.lang.reflect.Method;
import java.util.Set;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Only answer keys actually requested through the native boolean configuration API. */
final class NativeCapabilities {
    private final CameraModule module;
    private final ClassLoader loader;
    private final Set<String> enabled = ConcurrentHashMap.newKeySet();
    private final Map<String, NativeOptionGate> optional = new ConcurrentHashMap<>();
    private Method readBoolean;
    private XposedInterface.HookHandle lookupHook;
    private XposedInterface.HookHandle valueHook;

    NativeCapabilities(CameraModule module, ClassLoader loader) {
        this.module = module;
        this.loader = loader;
    }

    void enable(CameraOption option) { enabled.add(option.nativeFlag()); }

    void install() throws ReflectiveOperationException {
        var config = Class.forName("com.oplus.camera.configure.CameraConfig", false, loader);
        Method lookup = InterfaceProbe.method(config.getDeclaredMethod("d", String.class,
                boolean.class, boolean.class), true, boolean.class);
        Method value = InterfaceProbe.method(config.getDeclaredMethod("getConfigBooleanValue", String.class),
                true, boolean.class);
        module.deoptimize(lookup);
        module.deoptimize(value);
        readBoolean = value;
        try {
            module.deoptimize(InterfaceProbe.method(config.getDeclaredMethod("K"), true, boolean.class));
        } catch (NoSuchMethodException missing) {
            // Optional caller. Both actual lookups are still required.
        }
        XposedInterface.Hooker gate = chain -> {
            if (!(chain.getArg(0) instanceof String key)) return chain.proceed();
            if (enabled.contains(key)) return true;
            NativeOptionGate option = optional.get(key);
            if (option == null) return chain.proceed();
            Object result = chain.proceed();
            if (!(result instanceof Boolean original)) return result;
            return option.answer(original);
        };
        lookupHook = module.hook(lookup).intercept(gate);
        try {
            valueHook = module.hook(value).intercept(gate);
        } catch (RuntimeException | LinkageError error) {
            lookupHook.unhook();
            throw error;
        }
    }

    void release() {
        try {
            valueHook.unhook();
        } finally {
            lookupHook.unhook();
        }
    }

    void enableIfMissing(CameraOption option, Runnable isolate) {
        if (option.bundled() || option.nativeFlag() == null) throw new IllegalArgumentException();
        var gate = new NativeOptionGate(isolate);
        CameraModule.observe(option.id(), gate);
        optional.put(option.nativeFlag(), gate);
    }

    // AndroidX can bind a preference before CameraSettingActivityFragment filters the list.
    // Ask the real camera getter at binding time instead of assuming a hidden or enabled state.
    void resolveForBinding(CameraOption option) {
        NativeOptionGate gate = optional.get(option.nativeFlag());
        if (gate == null || !"pending".equals(gate.state())) return;
        try {
            readBoolean.invoke(null, option.nativeFlag());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            gate.decline();
        }
        // An invocation that bypassed the hook did not establish ownership.
        gate.decline();
    }

    private Class<?> type(String name) throws ClassNotFoundException {
        return Class.forName(name, false, loader);
    }

    void installVideoControl(CameraOption option) throws ReflectiveOperationException {
        // Layout in 7.006.432. Validate the preference, setting filter, mode and both ends of
        // the native recording path. Unknown layouts keep the original camera behavior.
        Class<?> prefs = type("com.oplus.camera.ui.menu.CameraSwitchPreference");
        Class<?> fragment = type("com.oplus.camera.setting.CameraSettingActivityFragment");
        Class<?> mode = type("com.oplus.camera.module.a");
        Class<?> video = type("sm.q0");
        if (!video.isAssignableFrom(mode) || !type("androidx.preference.Preference").isAssignableFrom(prefs))
            throw new NoSuchMethodException("Native video settings");
        InterfaceProbe.method(prefs.getDeclaredMethod("T", boolean.class), false, void.class);
        InterfaceProbe.method(video.getDeclaredMethod("Fj"), false, void.class);
        InterfaceProbe.method(type("sm.q0$c").getDeclaredMethod("a", type("rn.b"), type("rn.d")), false, void.class);
        if (option == CameraOption.LOCK_LENS) {
            InterfaceProbe.field(type("fb.v").getDeclaredField("T0"), true, android.hardware.camera2.CaptureRequest.Key.class);
        } else if (option == CameraOption.LOCK_WB) {
            InterfaceProbe.method(type("ln.p").getDeclaredMethod("f"), false, int.class);
        } else throw new IllegalArgumentException();
        module.deoptimize(InterfaceProbe.method(fragment.getDeclaredMethod("K"), false, void.class));
        for (String m : new String[]{"getSupportFunction", "rl"})
            module.deoptimize(InterfaceProbe.method(mode.getDeclaredMethod(m, String.class), false, boolean.class));
    }

    void installProfessional() throws ReflectiveOperationException {
        Method[] methods = CameraProfile.resolve(api -> {
            var mode = Class.forName(api.pick("um.d", "tm.b"), false, loader);
            return new Method[]{
                    InterfaceProbe.method(mode.getDeclaredMethod(api.pick("De", "Fe"), String.class), false, boolean.class),
                    InterfaceProbe.method(mode.getDeclaredMethod("getSupportFunction", String.class), false, boolean.class)
            };
        });
        for (Method method : methods) module.deoptimize(method);
    }
}
