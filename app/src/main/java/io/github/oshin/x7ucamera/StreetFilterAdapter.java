// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import android.content.Context;
import android.net.Uri;
import android.util.Log;
import io.github.libxposed.api.XposedInterface;
import io.github.oshin.windowcapture.CameraStringResources;
import io.github.oshin.windowcapture.InterfaceProbe;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.lang.reflect.Constructor;

/** Extends the normal rear photo presenter, never the shared IPU table or other modes. */
final class StreetFilterAdapter {
    private static final String GROUP = "com.oplus.camera.filter.FilterGroup";
    private static final String RECONCILE = "com.oplus.camera.filter.selection.reconcile.version";
    private final ThreadLocal<Boolean> photo = new ThreadLocal<>();
    private record Pending(Uri uri, Object buffer) {}
    private final ThreadLocal<Pending> writing = new ThreadLocal<>();
    private final Constructor<?> buffer;
    private final CameraModule module;
    private final ClassLoader loader;
    private volatile View view;
    private final boolean enableStreet, enableColors;
    private volatile String streetState = "pending", colorState = "pending";

    private record View(List<?> originalTypes, List<?> originalTitles, StreetCatalog catalog, int streetCount,
                        Map<Uri, Object> buffers, java.util.Set<String> intensities) {
        boolean matches() {
            int n = catalog.originalSize();
            return originalTypes.equals(catalog.types().subList(0, n))
                    && originalTitles.equals(catalog.titles().subList(0, n));
        }
    }

    StreetFilterAdapter(CameraModule module, ClassLoader loader, Constructor<?> buffer,
                        boolean enableStreet, boolean enableColors) {
        this.enableStreet = enableStreet;
        this.enableColors = enableColors;
        this.buffer = buffer;
        this.module = module;
        this.loader = loader;
    }

    String state(CameraOption option) {
        if (option == CameraOption.STREET && enableStreet) return streetState;
        if (option == CameraOption.PHOTO_COLORS && enableColors) return colorState;
        return null;
    }

    interface Attach {
        void add(Method method, XposedInterface.Hooker hook);
    }

    private Class<?> type(String name) throws ClassNotFoundException {
        return Class.forName(name, false, loader);
    }

    void install(Attach hooks) throws ReflectiveOperationException {
        var group = type(GROUP);
        var manager = type(GROUP + "Manager");
        var presenter = type("dg.x");
        boolean colorsReady = enableColors && colorApi(presenter);
        if (!colorsReady && !enableStreet) throw new NoSuchMethodException("Photo filter API");
        var parent = type("nc.w");
        var model = type("cg.c");
        var mode = type("ch.a");
        if (!parent.isAssignableFrom(presenter)) throw new NoSuchMethodException("Filter presenter");
        var currentMode = InterfaceProbe.method(parent.getMethod("h"), false, String.class);
        var external = InterfaceProbe.method(parent.getMethod("r1"), false, boolean.class);
        var front = InterfaceProbe.method(parent.getMethod("s1"), false, boolean.class);
        var init = InterfaceProbe.method(manager.getDeclaredMethod("initFromIpu", Context.class, HashMap.class),
                true, void.class);
        var rear = InterfaceProbe.field(manager.getField("sFilterGroup"), true, group);
        var street = streetField(manager, group, colorsReady);
        var names = InterfaceProbe.field(group.getField("mBackNameIdList"), false, List.class);
        var types = InterfaceProbe.field(group.getField("mBackTypeList"), false, List.class);
        var code = InterfaceProbe.method(type("com.oplus.camera.filter.FilterHelper")
                .getMethod("getFilterEnumType", String.class), true, int.class);
        var dbVersion = InterfaceProbe.method(type("com.oplus.camera.configure.CameraConfig")
                .getMethod("n", String.class), true, int.class);
        var read = InterfaceProbe.method(model.getDeclaredMethod("i", int.class, mode, String.class), true, int.class);
        var write = InterfaceProbe.method(model.getDeclaredMethod("x", String.class, mode, int.class, boolean.class),
                true, void.class);
        var select = InterfaceProbe.method(presenter.getDeclaredMethod("x4", int.class), false, void.class);
        var reselect = InterfaceProbe.method(presenter.getDeclaredMethod("v4", int.class), false, void.class);
        var selected = InterfaceProbe.method(presenter.getDeclaredMethod("g3"), false, int.class);
        var saveCurrent = InterfaceProbe.method(presenter.getDeclaredMethod("N1", boolean.class), false, void.class);
        var saveLast = InterfaceProbe.method(presenter.getDeclaredMethod("X1", boolean.class), false, void.class);
        var intensity = InterfaceProbe.method(presenter.getDeclaredMethod("r3"), false, String.class);
        var reload = InterfaceProbe.method(presenter.getDeclaredMethod("w5"), false, void.class);
        var titleList = InterfaceProbe.method(model.getDeclaredMethod("l", int.class, mode, String.class),
                false, List.class);
        var typeList = InterfaceProbe.method(model.getDeclaredMethod("o", mode, String.class, boolean.class),
                false, List.class);
        var scoped = List.of(select, reselect, selected, reload, saveCurrent, saveLast);
        for (var m : scoped) module.deoptimize(m);
        for (var m : List.of(init, read, write, intensity, titleList, typeList)) module.deoptimize(m);

        // The same repository key is reused by other shooting modes. Confine its buffer to
        // the original still-photo transactions, including the presenter's direct reload.
        hooks.add(read, chain -> scoped(chain, "common".equals(chain.getArg(2))));
        hooks.add(write, chain -> scoped(chain, "common".equals(chain.getArg(0))));
        for (var method : scoped) hooks.add(method, chain ->
                scoped(chain, rearPhoto(chain.getThisObject(), currentMode, front, external)));
        // A derived intensity key is used after r3 returns. Accept only a suffix issued by
        // the rear photo presenter for a currently appended LUT, never a substring match.
        hooks.add(intensity, chain -> {
            Object suffix = chain.proceed();
            View v = view;
            if (v != null && suffix instanceof String name
                    && rearPhoto(chain.getThisObject(), currentMode, front, external)) {
                String key = "key_palette_intensity_" + name;
                if (v.catalog.intensity(key)) v.intensities.add(key);
            }
            return suffix;
        });
        hooks.add(typeList, chain -> result(chain.proceed(), chain.getArg(1), true));
        hooks.add(titleList, chain -> result(chain.proceed(), chain.getArg(2), false));
        hooks.add(init, chain -> {
            Object result = chain.proceed();
            try {
                if (chain.getArg(0) instanceof Context ctx && chain.getArg(1) instanceof Map<?, ?> raw
                        && raw.containsKey("photo-back")
                        && (int) dbVersion.invoke(null, RECONCILE) <= 0) {
                    Object donor = street != null && raw.containsKey("street-back") ? street.get(null) : null;
                    build(ctx, types, names, rear.get(null), donor, code, colorsReady);
                } else decline();
            } catch (ReflectiveOperationException | RuntimeException | LinkageError problem) {
                decline();
                module.log(Log.WARN, CameraModule.TAG, "Photo filters unavailable", problem);
            }
            return result;
        });
    }

    private void build(Context ctx, Field types, Field names, Object rear, Object street, Method code, boolean colorsReady)
            throws IllegalAccessException {
        List<?> base = (List<?>) types.get(rear);
        List<?> ids = (List<?>) names.get(rear);
        var catalog = StreetCatalog.original(base, ids);
        if (catalog == null) { decline(); return; }
        if (street != null) {
            var extended = StreetCatalog.merge(base, ids, (List<?>) types.get(street), (List<?>) names.get(street),
                (item, title) -> {
                    if (CameraStringResources.id(ctx, item.label()) != title) return false;
                    var preview = new File("/odm/etc/camera/filters_lut", item.type());
                    var capture = new File("/odm/etc/camera/meishe_lut", item.type());
                    if (!preview.isFile() || !capture.isFile() || !preview.canRead() || !capture.canRead()
                            || preview.length() != 131072 || capture.length() != 98480) return false;
                    try {
                        return (int) code.invoke(null, item.type()) == item.code();
                    } catch (ReflectiveOperationException | RuntimeException error) {
                        return false;
                    }
                });
            if (extended != null) catalog = extended;
        }
        int streetCount = catalog.count();
        if (colorsReady) {
            catalog = PhotoColors.append(catalog, color -> {
                try {
                    var item = color.item();
                    int title = CameraStringResources.id(ctx, item.label());
                    if (title <= 0 || (int) code.invoke(null, item.type()) != item.code()) return 0;
                    return color.matches(new File("/odm/etc/camera")) ? title : 0;
                } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                    return 0;
                }
            });
        }
        streetState = status(streetCount, StreetCatalog.ITEMS.stream().allMatch(i -> base.contains(i.type())));
        colorState = status(catalog.count() - streetCount,
                PhotoColors.COLORS.stream().allMatch(c -> base.contains(c.item().type())));
        if (catalog.count() == 0) { view = null; return; }
        // Repository buffers are bound to a single ordered catalog. A rebuild may move
        // every appended index, so no numeric value is allowed to survive its generation.
        view = new View(base, ids, catalog, streetCount, new ConcurrentHashMap<>(), ConcurrentHashMap.newKeySet());
    }

    private static String status(int count, boolean stock) {
        return count > 0 ? "pending" : stock ? "stock" : "unavailable";
    }

    private Field streetField(Class<?> manager, Class<?> group, boolean colorsReady) throws NoSuchFieldException {
        if (!enableStreet) return null;
        try {
            return InterfaceProbe.field(manager.getField("sStreetFilterGroup"), true, group);
        } catch (NoSuchFieldException | SecurityException | LinkageError missing) {
            if (!colorsReady) throw missing;
            return null;
        }
    }

    // Resolve the selected type, ordinary preview and still request independently of the package version.
    private boolean colorApi(Class<?> presenter) {
        try {
            InterfaceProbe.method(presenter.getDeclaredMethod("q3"), false, String.class);
            InterfaceProbe.method(presenter.getDeclaredMethod("e3"), false, String.class);
            InterfaceProbe.method(presenter.getDeclaredMethod("U3", String.class), false, boolean.class);
            InterfaceProbe.method(presenter.getDeclaredMethod("X0", type("com.oplus.camera.yf"), String.class),
                    false, void.class);
            var event = type("com.oplus.camera.protocal.event.message.deviceProtocol.deviceControlRequest."
                    + "EventMessageCaptureRequestStage");
            InterfaceProbe.method(presenter.getDeclaredMethod("Y1", event), false, boolean.class);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    private void decline() {
        view = null;
        streetState = colorState = "unavailable";
    }

    private Object result(Object original, Object mode, boolean types) {
        var current = view;
        if (current == null || !"common".equals(mode)
                || original != (types ? current.originalTypes : current.originalTitles)) return original;
        if (!current.matches()) {
            decline();
            return original;
        }
        if (current.streetCount > 0 && "pending".equals(streetState))
            streetState = "added:" + current.streetCount;
        int colors = current.catalog.count() - current.streetCount;
        if (colors > 0 && "pending".equals(colorState)) colorState = "added:" + colors;
        return types ? current.catalog.types() : current.catalog.titles();
    }

    private Object scoped(XposedInterface.Chain chain, boolean active) throws Throwable {
        Boolean old = photo.get();
        photo.set(active && !Boolean.FALSE.equals(old));
        try { return chain.proceed(); }
        finally { if (old == null) photo.remove(); else photo.set(old); }
    }

    private static boolean rearPhoto(Object owner, Method mode, Method front, Method external) {
        try {
            return "common".equals(mode.invoke(owner)) && Boolean.FALSE.equals(front.invoke(owner))
                    && Boolean.FALSE.equals(external.invoke(owner));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failed) {
            return false;
        }
    }

    private boolean inScope(View v, Uri uri) {
        String key = uri.getFragment();
        if (key == null) return false;
        if (StreetCatalog.KEYS.contains(key)) return Boolean.TRUE.equals(photo.get());
        return v.intensities.contains(key);
    }

    Object lookup(Uri uri) {
        Pending forced = writing.get();
        if (forced != null && forced.uri.equals(uri)) return forced.buffer;
        View v = view;
        if (v == null || v.buffers.isEmpty() || !inScope(v, uri)) return null;
        return v.buffers.get(uri);
    }

    void clear(Uri uri) {
        View v = view;
        if (v == null) return;
        // bb.d.c consults lookup before removing. A scoped color-session clear
        // must still hit its buffer. Keep the RC2 path when no color was added.
        if (v.catalog.count() == v.streetCount || !inScope(v, uri)) v.buffers.remove(uri);
    }

    Object write(XposedInterface.Chain chain, Uri uri) throws Throwable {
        View v = view;
        if (v == null || !inScope(v, uri)) return chain.proceed();
        Object local = v.buffers.get(uri);
        // Once an appended type has used PREVIOUS, switching back to an OEM style
        // must update that same process-local value instead of touching disk.
        boolean previous = v.catalog.count() > v.streetCount && local != null
                && StreetCatalog.PREVIOUS.equals(uri.getFragment())
                && chain.getArg(2) instanceof String;
        if (!previous && !v.catalog.owns(uri.getScheme(), uri.getAuthority(), uri.getPath(),
                uri.getFragment(), chain.getArg(2), true)) return chain.proceed();
        if (local == null) {
            try {
                Object fresh = buffer.newInstance("x7u-street");
                Object existing = v.buffers.putIfAbsent(uri, fresh);
                local = existing != null ? existing : fresh;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                module.log(Log.ERROR, CameraModule.TAG, "Cannot isolate filter preference", failure);
                return null;
            }
        }
        Pending old = writing.get();
        writing.set(new Pending(uri, local));
        try { return chain.proceed(); }
        finally { if (old == null) writing.remove(); else writing.set(old); }
    }
}
