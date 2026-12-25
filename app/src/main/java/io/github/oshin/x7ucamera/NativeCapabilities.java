// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import io.github.libxposed.api.XposedInterface;
import io.github.oshin.windowcapture.CameraProfile;
import io.github.oshin.windowcapture.InterfaceProbe;
import java.lang.reflect.Method;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Only answer keys actually requested through the native boolean configuration API. */
final class NativeCapabilities {
    private final CameraModule module;
    private final ClassLoader loader;
    private final Set<String> enabled = ConcurrentHashMap.newKeySet();

    NativeCapabilities(CameraModule module, ClassLoader loader, boolean storage) {
        this.module = module;
        this.loader = loader;
        enabled.add("com.oplus.nightmode.support.more.lens.focal");
        if (storage) enabled.addAll(Set.of(
                "com.oplus.feature.monitor.assist.support",
                "com.oplus.feature.fast.video.resolution.switch",
                "com.oplus.camera.video.bitrate.increase.support",
                "com.oplus.video.global.ev.support",
                "com.oplus.portrait.global.ev.support",
                "com.oplus.high_pixel.global.ev.support"));
    }

    void enableCenter() { enabled.add("com.oplus.feature.assist.center.indicator.support"); }

    void install() throws ReflectiveOperationException {
        var config = Class.forName("com.oplus.camera.configure.CameraConfig", false, loader);
        Method lookup = InterfaceProbe.method(config.getDeclaredMethod("d", String.class,
                boolean.class, boolean.class), true, boolean.class);
        Method value = InterfaceProbe.method(config.getDeclaredMethod("getConfigBooleanValue", String.class),
                true, boolean.class);
        module.deoptimize(lookup);
        module.deoptimize(value);
        try {
            module.deoptimize(InterfaceProbe.method(config.getDeclaredMethod("K"), true, boolean.class));
        } catch (NoSuchMethodException missing) {
            // Optional caller. Both actual lookups are still required.
        }
        XposedInterface.Hooker gate = chain -> chain.getArg(0) instanceof String key && enabled.contains(key)
                ? true : chain.proceed();
        var first = module.hook(lookup).intercept(gate);
        try {
            module.hook(value).intercept(gate);
        } catch (RuntimeException | LinkageError error) {
            first.unhook();
            throw error;
        }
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
        enabled.add("com.oplus.feature.master.video.24fps.support");
    }
}
