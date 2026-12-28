// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.error.XposedFrameworkError;
import io.github.oshin.windowcapture.InterfaceProbe;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/** Camera 7.006.432. No capture commands, preference mutations or synthetic gestures. */
final class RearPalmAdapter {
    private final XposedInterface module;
    private final ClassLoader loader;
    private final RearPalmGate gate = new RearPalmGate();

    RearPalmAdapter(XposedInterface module, ClassLoader loader) {
        this.module = module;
        this.loader = loader;
    }

    private Class<?> type(String name) throws ClassNotFoundException {
        return Class.forName(name, false, loader);
    }

    private static Method member(Class<?> host, String name, Class<?> result, Class<?>... args)
            throws ReflectiveOperationException {
        return InterfaceProbe.method(host.getDeclaredMethod(name, args), false, result);
    }

    @FunctionalInterface private interface Check {
        Object mode(Object presenter) throws ReflectiveOperationException;
    }

    private Object checked(Check check, Object presenter) {
        try {
            return check.mode(presenter);
        } catch (InvocationTargetException notReady) {
            // An OEM entry or device may still be binding during the first preview.
            // Disarm this attempt but allow a subsequent OEM preview to retry.
            gate.clear();
            return null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError | XposedFrameworkError failure) {
            gate.disable();
            return null;
        }
    }

    RearPalmGate install() throws ReflectiveOperationException {
        try {
            return installHooks();
        } catch (XposedFrameworkError failure) {
            throw new ReflectiveOperationException("Rear gesture hook unavailable", failure);
        }
    }

    private RearPalmGate installHooks() throws ReflectiveOperationException {
        Class<?> base = type("com.oplus.camera.module.BaseMode");
        Class<?> normal = type("gm.e3"), quick = type("im.j1");
        Class<?> feature = type("nc.w"), gesture = type("ng.f"), listener = type("ch.a");
        if (!listener.isAssignableFrom(base) || !base.isAssignableFrom(normal)
                || !normal.isAssignableFrom(quick) || !feature.isAssignableFrom(gesture))
            throw new NoSuchMethodException("Gesture host");
        Method current = member(feature, "m", listener);
        Method entry = member(feature, "q1", boolean.class);
        Method modeName = member(feature, "h", String.class);
        Method enabled = member(feature, "u", boolean.class);
        Method mode = member(base, "p", String.class);
        Method camera = member(base, "getCameraId", int.class);
        Method front = member(base, "s", boolean.class);
        Method main = member(base, "l0", boolean.class);
        Method alternate = member(base, "U0", boolean.class);
        Method recording = member(base, "a", boolean.class);
        Method fast = member(quick, "De", boolean.class);
        Method support = member(base, "getSupportFunction", boolean.class, String.class);
        Method check = member(gesture, "I2", boolean.class);
        Method consume = member(gesture, "G2", boolean.class);
        Method preview = member(gesture, "X0", void.class, type("com.oplus.camera.yf"), String.class);
        Method pause = member(gesture, "X1", void.class, boolean.class);
        Method destroy = member(gesture, "N1", void.class, boolean.class);
        member(gesture, "t0", void.class, type("mf.a"));
        Class<?> parameter = type("com.oplus.ocs.camera.CameraParameter");
        InterfaceProbe.field(parameter.getDeclaredField("KEY_GESTURE_ENABLE"), true,
                type("com.oplus.ocs.camera.CameraParameter$PreviewKey"));
        InterfaceProbe.field(parameter.getDeclaredField("PREVIEW_RESULT_GESTURE_ACTION_TYPE"), true,
                type("com.oplus.ocs.camera.CameraParameter$PreviewResultKey"));
        Method product = InterfaceProbe.method(type("com.oplus.camera.configure.CameraConfig")
                .getDeclaredMethod("getConfigBooleanValue", String.class), true, boolean.class);
        Class<?> data = type("com.oplus.camera.data.DataManager");
        Class<?> dataKey = type("com.oplus.camera.data.DataKey");
        Method singleton = InterfaceProbe.method(data.getDeclaredMethod("getInstance"), true, data);
        Method read = member(data, "b", Object.class, dataKey, Object.class);
        var key = InterfaceProbe.field(type("r9.d").getField("U"), true, dataKey);
        Check scope = presenter -> {
            if (presenter == null || presenter.getClass() != gesture
                    || !"common".equals(modeName.invoke(presenter)) || !(boolean) entry.invoke(presenter))
                return null;
            Object host = current.invoke(presenter);
            if (host == null || (host.getClass() != normal && host.getClass() != quick)
                    || !"common".equals(mode.invoke(host)) || !(boolean) main.invoke(host)
                    || (boolean) alternate.invoke(host) || (boolean) front.invoke(host)
                    || (int) camera.invoke(host) != 0 || (boolean) recording.invoke(host)
                    || (host.getClass() == quick && (boolean) fast.invoke(host))) return null;
            if (!"on".equals(read.invoke(singleton.invoke(null), key.get(null), "off"))) return null;
            return host;
        };
        Check live = presenter -> (boolean) enabled.invoke(presenter) ? scope.mode(presenter) : null;

        // Include actual callers. An already inlined X0 or G2 can skip a hook on the callee.
        // Only deoptimize the dispatchers. Never hook the event callback or inspect a frame.
        Method request = member(type("kb.x0"), "accept", void.class, Object.class);
        Method traceRequest = member(type("kb.w0"), "accept", void.class, Object.class);
        Method result = member(type("com.oplus.base.ocrscanner.oseesdk.a"), "run", void.class);
        Method lifecycle = member(feature, "P", void.class, int.class, android.os.Bundle.class, boolean.class);
        for (Method method : List.of(product, check, support, preview, consume, pause, destroy,
                request, traceRequest, result, lifecycle,
                member(normal, "getSupportFunction", boolean.class, String.class),
                member(quick, "getSupportFunction", boolean.class, String.class))) {
            module.deoptimize(method);
        }
        var hooks = new ArrayList<XposedInterface.HookHandle>();
        try {
            XposedInterface.Hooker stop = chain -> {
                gate.clear();
                return chain.proceed();
            };
            hooks.add(module.hook(pause).intercept(stop));
            hooks.add(module.hook(destroy).intercept(stop));
            hooks.add(module.hook(product).intercept(chain -> {
                Object stock = chain.proceed();
                return gate.answer(chain.getArg(0), stock);
            }));
            hooks.add(module.hook(support).intercept(chain -> {
                Object name = chain.getArg(0);
                if (!RearPalmGate.SWITCH.equals(name)) return chain.proceed();
                return gate.support(chain.getThisObject(), name, chain::proceed);
            }));
            hooks.add(module.hook(check).intercept(chain ->
                    gate.check(chain.getThisObject(), chain::proceed)));
            hooks.add(module.hook(consume).intercept(chain -> {
                Object presenter = chain.getThisObject();
                return gate.consume(presenter, checked(live, presenter), chain::proceed);
            }));
            // Publish last. An incomplete installation cannot arm the action check.
            hooks.add(module.hook(preview).intercept(chain -> {
                Object presenter = chain.getThisObject();
                return gate.preview(presenter, checked(scope, presenter), chain::proceed);
            }));
            return gate;
        } catch (RuntimeException | LinkageError | XposedFrameworkError failure) {
            gate.disable();
            for (int i = hooks.size() - 1; i >= 0; --i) {
                try {
                    hooks.get(i).unhook();
                } catch (RuntimeException | LinkageError | XposedFrameworkError cleanup) {
                    failure.addSuppressed(cleanup);
                }
            }
            throw failure;
        }
    }
}
