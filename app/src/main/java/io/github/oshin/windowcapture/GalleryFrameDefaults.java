// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import static io.github.oshin.windowcapture.GalleryFrameAccess.field;
import static io.github.oshin.windowcapture.GalleryFrameAccess.host;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Objects;

/**
 * The editor exports preferences and the edited photo via different methods.
 * Only substitute the detached preference value during the matching Apply call.
 * Do not write the style, photo metadata, operator cache, maps or files.
 */
final class GalleryFrameDefaults {
    private static final String VM = "com.oplus.aiunit.vision.";
    private static final String WATERMARK = "com.oplus.gallery.framework.abilities.watermark.";

    record Plan(Object current, String id, GalleryFramePolicy.Background previous,
                GalleryFramePolicy.Background selected) {}

    private final Field controller, bus, camera, prior, active, info, style, template;
    private final Field background, type, color, path, sampling;
    private final Constructor<?> create;
    private final Field id, configType, configColor, configPath, bitmaps;
    final Method apply, export;

    GalleryFrameDefaults(ClassLoader loader) throws ReflectiveOperationException {
        this(host(VM + "x8p0", loader), host(VM + "c9p0", loader), host(VM + "uph", loader),
                host(VM + "nas", loader), host(VM + "wvo0", loader), host(VM + "qh4", loader),
                host(WATERMARK + "masterstyle.WatermarkMasterStyle", loader),
                host(WATERMARK + "masterstyle.WatermarkMasterStyle$Background", loader),
                host(WATERMARK + "conifg.WatermarkStyleUserConfig", loader));
    }

    GalleryFrameDefaults(Class<?> callback, Class<?> vm, Class<?> base, Class<?> channel,
                         Class<?> data, Class<?> item, Class<?> master, Class<?> fill, Class<?> config)
            throws ReflectiveOperationException {
        if (vm.getSuperclass() != base) throw new NoSuchFieldException(vm.getName());
        controller = field(callback, "a", vm);
        bus = field(base, "b", channel);
        camera = field(vm, "y", boolean.class);
        prior = field(vm, "u", data);
        active = field(vm, "s", data);
        info = field(data, "k", item);
        style = field(item, "c", master);
        template = field(master, "styleId", String.class);
        background = field(master, "background", fill);
        type = field(fill, "backgroundType", int.class);
        color = field(fill, "color", String.class);
        path = field(fill, "backgroundPath", String.class);
        sampling = field(fill, "needSelectColor", boolean.class);
        apply = InterfaceProbe.method(callback.getDeclaredMethod("invoke", Object.class), false, Object.class);
        export = InterfaceProbe.method(master.getDeclaredMethod("exportWatermarkStyleUserConfig"), false, config);

        // A fresh copy is safe only when every instance field has been accounted for.
        int count = 0;
        for (Field f : config.getDeclaredFields()) if (!Modifier.isStatic(f.getModifiers())) {
            if (Modifier.isFinal(f.getModifiers())) throw new NoSuchFieldException(f.getName());
            count++;
        }
        if (count != 5) throw new NoSuchFieldException(config.getName());
        create = config.getDeclaredConstructor();
        create.setAccessible(true);
        id = field(config, "styleId", String.class);
        configType = field(config, "backgroundType", int.class);
        configColor = field(config, "backgroundColor", String.class);
        configPath = field(config, "backgroundPath", String.class);
        bitmaps = field(config, "bitmapUserConfigs", List.class);
    }

    private Object master(Object state) throws IllegalAccessException {
        Object entry = state == null ? null : info.get(state);
        return entry == null ? null : style.get(entry);
    }

    private GalleryFramePolicy.Background snapshot(Object value) throws IllegalAccessException {
        Object fill = background.get(value);
        return fill == null ? null : new GalleryFramePolicy.Background(type.getInt(fill),
                (String) color.get(fill), (String) path.get(fill), sampling.getBoolean(fill));
    }

    boolean initial(Object data, String name) throws IllegalAccessException {
        Object before = master(data);
        if (before == null || !name.equals(template.get(before))) return false;
        var value = snapshot(before);
        return value != null && value.original();
    }

    Plan plan(Object callback, Object editor, String name) throws IllegalAccessException {
        return forEditor(controller.get(callback), editor, name);
    }

    Plan forEditor(Object vm, Object editor, String name) throws IllegalAccessException {
        if (vm == null || editor == null || bus.get(vm) != editor || camera.getBoolean(vm)) return null;
        Object source = master(prior.get(vm));
        Object target = master(active.get(vm));
        if (target == null || source == null || target == source) return null;
        var before = snapshot(source);
        var after = snapshot(target);
        if (!GalleryFramePolicy.protect(editor, bus.get(vm), name, template.get(source),
                template.get(target), camera.getBoolean(vm), before, after)) return null;
        return new Plan(target, name, before, after);
    }

    Object preserve(Plan action, Object receiver, Object result) throws ReflectiveOperationException {
        if (action == null || receiver != action.current || result == null
                || result.getClass() != create.getDeclaringClass()
                || !action.id.equals(id.get(result)) || !action.id.equals(template.get(receiver))
                || !action.selected.equals(snapshot(receiver)) || !action.selected.sampled()
                || !action.previous.original() || configType.getInt(result) != action.selected.type()
                || !Objects.equals(configColor.get(result), action.selected.color())
                || !Objects.equals(configPath.get(result), action.selected.path())) return result;
        Object copy = create.newInstance();
        id.set(copy, action.id);
        bitmaps.set(copy, bitmaps.get(result));
        configType.setInt(copy, action.previous.type());
        configColor.set(copy, action.previous.color());
        configPath.set(copy, action.previous.path());
        return copy;
    }
}
