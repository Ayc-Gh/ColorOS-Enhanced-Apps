// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import io.github.oshin.x7ucamera.CameraModule;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;

/** Exposes the selected native manual presets in the rear ordinary Photo mode. */
final class PhotoSceneAdapter {
    private static final String PRESET_SUPPORT = "func_ai_scene_preset_support";
    static final String NONE = "key_ai_enhancement_no_template";
    static final String STAGE = "key_ai_enhancement_stage_template";
    static final String SUNSET = "key_ai_enhancement_sunset_template";
    static final String FIREWORKS = "key_ai_enhancement_fireworks_template";

    private PhotoSceneAdapter() { }

    static void install(CameraModule module, ClassLoader loader, Set<String> requested)
            throws ReflectiveOperationException {
        CameraProfile.resolve(api -> prepare(api, module, loader, requested)).install();
    }

    private static CameraProfile.Installation prepare(CameraProfile api, CameraModule module, ClassLoader loader, Set<String> requested)
            throws ReflectiveOperationException {
        var config = Class.forName("com.oplus.camera.configure.CameraConfig", false, loader);
        var baseMode = Class.forName("com.oplus.camera.module.BaseMode", false, loader);
        var photoMode = Class.forName(api.pick("gm.t2", "gm.e3"), false, loader);
        var camera = Class.forName("com.oplus.camera.CameraManager", false, loader);
        var listener = Class.forName("com.oplus.camera.CameraManager$e", false, loader);
        var photoUi = Class.forName(api.pick("jp.t0", "jp.h1"), false, loader);
        var presetManager = Class.forName(api.pick("km.q", "km.t"), false, loader);

        var gate = config.getDeclaredMethod("I");
        var support = baseMode.getDeclaredMethod("getSupportFunction", String.class);
        var modeName = baseMode.getDeclaredMethod(api.pick("i", "p"));
        var front = baseMode.getDeclaredMethod(api.pick("r", "s"));
        var templates = photoMode.getDeclaredMethod("C8");
        var selected = presetManager.getDeclaredMethod("h");
        var refreshTemplates = presetManager.getDeclaredMethod("y");
        var photoUiInit = photoUi.getDeclaredConstructor(camera, listener);
        if (gate.getReturnType() != boolean.class || !Modifier.isStatic(gate.getModifiers())
                || support.getReturnType() != boolean.class || modeName.getReturnType() != String.class
                || front.getReturnType() != boolean.class || templates.getReturnType() != String[].class
                || selected.getReturnType() != String.class) {
            throw new NoSuchMethodException("Manual camera scene interfaces changed");
        }

        InterfaceProbe.method(support, false, boolean.class);
        InterfaceProbe.method(templates, false, String[].class);
        InterfaceProbe.method(refreshTemplates, false, void.class);
        InterfaceProbe.method(selected, false, String.class);
        if (!baseMode.isAssignableFrom(photoMode)) throw new NoSuchMethodException("Photo mode hierarchy");

        return () -> {
            module.deoptimize(support);
            module.deoptimize(photoUiInit);
            module.deoptimize(refreshTemplates);
            Set<String> allowed = allowedTemplates(requested);
            var hooks = new ArrayList<XposedInterface.HookHandle>();
            try {
                hooks.add(module.hook(support).intercept(chain -> {
                    Object result = chain.proceed();
                    if (!PRESET_SUPPORT.equals(chain.getArg(0)) || !Boolean.TRUE.equals(result)) return result;
                    try {
                        Object mode = chain.getThisObject();
                        return photoMode.isInstance(mode) && "common".equals(modeName.invoke(mode))
                                && Boolean.FALSE.equals(front.invoke(mode));
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                        return false;
                    }
                }));
                hooks.add(module.hook(templates).intercept(chain -> {
                    Object nativeTemplates = chain.proceed();
                    return nativeTemplates instanceof String[] names ? filterTemplates(names, allowed) : nativeTemplates;
                }));
                hooks.add(module.hook(selected).intercept(chain -> {
                    Object saved = chain.proceed();
                    return saved instanceof String name ? availableSelection(name, allowed) : saved;
                }));
                hooks.add(module.hook(gate).intercept(chain -> true));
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

    static Set<String> allowedTemplates(Set<String> requested) {
        var allowed = new HashSet<String>();
        allowed.add(NONE);
        if (requested.contains(Config.CAMERA_SCENE_STAGE)) allowed.add(STAGE);
        if (requested.contains(Config.CAMERA_SCENE_SUNSET)) allowed.add(SUNSET);
        if (requested.contains(Config.CAMERA_SCENE_FIREWORKS)) allowed.add(FIREWORKS);
        return Set.copyOf(allowed);
    }

    static String[] filterTemplates(String[] nativeTemplates, Set<String> allowed) {
        var visible = new ArrayList<String>(nativeTemplates.length);
        for (String template : nativeTemplates) {
            if (template != null && allowed.contains(template)) visible.add(template);
        }
        return visible.toArray(String[]::new);
    }

    static String availableSelection(String selection, Set<String> allowed) {
        return allowed.contains(selection) ? selection : NONE;
    }
}
