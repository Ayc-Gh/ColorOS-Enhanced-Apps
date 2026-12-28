// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import static io.github.oshin.windowcapture.InterfaceProbe.field;
import static io.github.oshin.windowcapture.InterfaceProbe.method;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Resolves the filter page hosted inside the OEM's shared beauty/effects UI. */
final class VideoFilterPanel {
    private final Class<?> container;
    final Method root, expanded, child;
    private final Field none, mode, presenter, manager, menu, style, custom, common, page;
    private final Field children, component;
    private final Field filters, filterMenu, visible, normal, auxiliary, lighting;

    VideoFilterPanel(ClassLoader loader, Class<?> owner, Field mode) throws ReflectiveOperationException {
        this.mode = mode;
        var base = Class.forName("com.oplus.camera.module.BaseMode", false, loader);
        var group = Class.forName("jp.m3", false, loader);
        container = Class.forName("up.l0", false, loader);
        var shared = Class.forName("qe.m0", false, loader);
        var beauty = Class.forName("com.oplus.camera.feature.beauty.presenter.i", false, loader);
        var controller = Class.forName("se.c0", false, loader);
        var item = Class.forName("qe.g", false, loader);
        var standard = Class.forName("qe.c0", false, loader);
        var simple = Class.forName("qe.t", false, loader);
        var target = Class.forName("fg.i", false, loader);
        var view = Class.forName("com.oplus.camera.feature.filter.view.FilterEffectMenu", false, loader);
        var util = Class.forName("com.oplus.camera.filter.FilterUtil", false, loader);
        root = method(base.getDeclaredMethod("h9"), false, Class.forName("co.a", false, loader));
        expanded = method(group.getDeclaredMethod("isExpanded"), false, boolean.class);
        child = method(shared.getDeclaredMethod("isExpanded"), false, boolean.class);
        if (!root.getReturnType().isAssignableFrom(container) || !container.getMethod("isExpanded").equals(expanded)
                || !item.isAssignableFrom(standard) || !item.isAssignableFrom(simple)
                || !mode.getDeclaringClass().isAssignableFrom(beauty)) throw new NoSuchMethodException("Video effect UI");
        children = field(group.getField("a"), false, java.util.concurrent.ConcurrentHashMap.class);
        component = field(Class.forName("zn.f", false, loader).getField("a"), false, Object.class);
        none = field(util.getField("sNoneIndex"), true, int.class);
        presenter = field(shared.getField("b"), false, Class.forName("qe.r0", false, loader));
        manager = field(beauty.getField("Q"), false, controller);
        menu = field(controller.getField("a"), false, shared);
        style = field(shared.getField("h"), false, int.class);
        custom = field(shared.getField("e"), false, standard);
        common = field(shared.getField("f"), false, simple);
        page = field(item.getField("l"), false, int.class);
        filters = field(owner.getField("P"), false, target);
        filterMenu = field(target.getField("c"), false, view);
        visible = field(view.getField("n"), false, boolean.class);
        normal = field(owner.getField("N0"), false, boolean.class);
        auxiliary = field(owner.getField("O0"), false, boolean.class);
        lighting = field(owner.getField("P0"), false, boolean.class);
    }

    boolean isContainer(Object value) { return container.isInstance(value); }

    boolean showing(Object group, Object shared, Object active, Object owner) {
        if (shared == null || active == null || owner == null) return false;
        try {
            if (none.getInt(null) != 0 || !normal.getBoolean(owner) || auxiliary.getBoolean(owner)
                    || lighting.getBoolean(owner)) return false;
            Object beauty = presenter.get(shared);
            if (beauty == null || mode.get(beauty) != active || menu.get(manager.get(beauty)) != shared) return false;
            Object current = switch (style.getInt(shared)) {
                case 1 -> custom.get(shared);
                case 2 -> common.get(shared);
                default -> null;
            };
            // l is the active page. The controller's last entry button can outlive a tab change.
            if (current == null || page.getInt(current) != 3) return false;
            Object list = filterMenu.get(filters.get(owner));
            var items = (java.util.Map<?, ?>) children.get(group);
            return visible.getBoolean(list)
                    && component.get(items.get("com.oplus.camera.feature.beauty")) == shared
                    && component.get(items.get("com.oplus.camera.feature.filter")) == list;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return false;
        }
    }
}
