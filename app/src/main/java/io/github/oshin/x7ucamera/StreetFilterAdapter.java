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
    private volatile DirectorSource director;
    private volatile String directorState = "pending";
    // Only previously issued rear-photo offsets and derived settings are retained.
    // No host, presenter, or setting values are kept across catalog rebuilds.
    private final DirectorPhotos.Offsets previousOffsets = new DirectorPhotos.Offsets();
    private final java.util.Set<String> issuedPalette = ConcurrentHashMap.newKeySet();

    private static final class Batch {
        final View selected;
        boolean rearTypes, rearTitles;
        Batch(View selected) { this.selected = selected; }
    }
    private final ThreadLocal<Batch> assembling = new ThreadLocal<>();
    private record Request(Object owner, View generation, View selected) {}
    private final ThreadLocal<Request> request = new ThreadLocal<>();
    private final boolean enableStreet, enableColors;
    private volatile String streetState = "pending", colorState = "pending";

    private record View(List<?> originalTypes, List<?> originalTitles, StreetCatalog catalog, int streetCount,
                        Map<Uri, Object> buffers, java.util.Set<String> intensities,
                        DirectorPhotos group, View fallback) {
        boolean matches() {
            int n = catalog.originalSize();
            try {
                return originalTypes.equals(catalog.types().subList(0, n))
                        && originalTitles.equals(catalog.titles().subList(0, n));
            } catch (RuntimeException | LinkageError changed) {
                return false;
            }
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
        if (option == CameraOption.DIRECTOR && director != null) {
            View v = view;
            return v != null && v.group != null && v.group.retired() ? "unavailable" : directorState;
        }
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
        if (!colorsReady && enableColors && !enableStreet) throw new NoSuchMethodException("Photo filter API");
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
        for (var method : scoped) hooks.add(method, chain -> {
            boolean rearOnly = rearPhoto(chain.getThisObject(), currentMode, front, external);
            View v = view;
            if (rearOnly && (method == select || method == reselect)) {
                int index = (int) chain.getArg(0);
                if ((v != null && v.group != null && v.group.index(index)) || previousOffsets.contains(index)) {
                    if (staleIndex(index, v, current())) return null;
                }
            }
            return scoped(chain, rearOnly);
        });
        // A derived intensity key is used after r3 returns. Accept only a suffix issued by
        // the rear photo presenter for a currently appended LUT, never a substring match.
        hooks.add(intensity, chain -> {
            View issued = view;
            Object suffix = chain.proceed();
            if (issued != null && suffix instanceof String name
                    && rearPhoto(chain.getThisObject(), currentMode, front, external)) {
                String key = "key_palette_intensity_" + name;
                // Even if the policy changes during r3, keep this exact derived key off disk.
                if (issued.group != null && issued.group.wasLive()) {
                    var owner = DirectorPhotos.paletteOwner(key);
                    if (owner != null) {
                        for (String field : List.of("intensity", "contrast", "saturation")) {
                            String exact = owner.palette(field);
                            issuedPalette.add(exact);
                            issued.intensities.add(exact);
                        }
                    }
                }
                View v = current();
                if (v != null && v.catalog.intensity(key)) v.intensities.add(key);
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
        // The old film adapter has already completed initFilterGroupFromIpu at this point.
        DirectorPhotos group = prepareDirector(ctx, catalog, code);
        if (catalog.count() == 0 && group == null) { replace(null); return; }
        // Repository buffers are bound to a single ordered catalog. A rebuild may move
        // every appended index, so no numeric value is allowed to survive its generation.
        var intensities = ConcurrentHashMap.<String>newKeySet();
        View previous = catalog.count() == 0 ? null : new View(base, ids, catalog, streetCount,
                new ConcurrentHashMap<>(), intensities, null, null);
        replace(group == null ? previous : new View(base, ids, group.extended, streetCount,
                new ConcurrentHashMap<>(), intensities, group, previous));
    }

    private DirectorPhotos prepareDirector(Context ctx, StreetCatalog catalog, Method code) {
        if (director == null) return null;
        directorState = "unavailable";
        try {
            if (!DirectorSource.accepts(ctx)) return null;
            if (DirectorPhotos.occupied(catalog.types())) {
                if (DirectorPhotos.FILTERS.stream().allMatch(c -> catalog.types().contains(c.item().type())))
                    directorState = "stock";
                return null;
            }
            var group = DirectorPhotos.prepare(catalog, director, color -> {
                try {
                    var item = color.item();
                    int id = CameraStringResources.id(ctx, item.label());
                    return id > 0 && (int) code.invoke(null,item.type()) == item.code()
                            && color.matches(new File("/odm/etc/camera")) ? id : 0;
                } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                    return 0;
                }
            });
            if (group != null) directorState = "pending";
            return group;
        } catch (RuntimeException | LinkageError error) {
            return null;
        }
    }

    private View current() {
        View v = view;
        if (v == null || v.group == null) return v;
        try {
            if (!v.matches()) {
                v.group.retire();
                return null;
            }
            boolean valid = v.group.live();
            if (v != view) return null;
            return valid && !v.group.retired() ? v : v.fallback;
        } catch (RuntimeException | LinkageError error) {
            v.group.retire();
            return null;
        }
    }

    // X0/Y1 read the plain filter and its composite name separately. One synchronous
    // request sees one decision. Mutations still check live state, as does the next request.
    private View readView(Object owner) {
        Request active = request.get();
        if (active != null && active.generation == view && (owner == null || active.owner == owner))
            return active.selected;
        return current();
    }

    private Object request(XposedInterface.Chain chain, Method mode, Method front, Method external) throws Throwable {
        View generation = view;
        Object owner = chain.getThisObject();
        if (generation == null || generation.group == null || !rearPhoto(owner, mode, front, external))
            return chain.proceed();
        Request parent = request.get();
        if (parent != null && parent.owner == owner && parent.generation == generation) return chain.proceed();
        View snapshot = current();
        request.set(new Request(owner, generation, snapshot));
        try { return chain.proceed(); }
        finally { if (parent == null) request.remove(); else request.set(parent); }
    }

    void installDirector(Attach hooks, DirectorSource input) throws ReflectiveOperationException {
        var presenter = type("dg.x");
        if (!colorApi(presenter)) throw new NoSuchMethodException("Director filter presenter");
        var parent = type("nc.w");
        var mode = InterfaceProbe.method(parent.getMethod("h"),false,String.class);
        var front = InterfaceProbe.method(parent.getMethod("s1"),false,boolean.class);
        var external = InterfaceProbe.method(parent.getMethod("r1"),false,boolean.class);
        var picker = InterfaceProbe.method(type("cg.c").getDeclaredMethod("k", int.class, Context.class,
                type("ch.a"),String.class,boolean.class),false,java.util.ArrayList.class);
        // k reads both parallel lists. Pin one generation for its internal loop, then
        // revalidate before returning. Discard a stale suffix without rerunning OEM work.
        module.deoptimize(picker);
        hooks.add(picker, chain -> {
            View started = view;
            // Argument four controls recommendations. Rear identity comes from o/l, not that flag.
            if (started == null || !"common".equals(chain.getArg(3))) return chain.proceed();
            Batch old = assembling.get();
            View selected = current();
            Batch batch = new Batch(selected);
            assembling.set(batch);
            Object result;
            try { result = chain.proceed(); }
            finally { if (old == null) assembling.remove(); else assembling.set(old); }
            if (selected != null && batch.rearTypes && batch.rearTitles
                    && result instanceof java.util.ArrayList<?> rows && rows.size() == selected.catalog.types().size()) {
                if (selected == started && started.group != null && current() != started)
                    return new java.util.ArrayList<>(rows.subList(0, started.group.first));
                acknowledge(started, selected);
            }
            return result;
        });
        var event = type("com.oplus.camera.protocal.event.message.deviceProtocol.deviceControlRequest."
                + "EventMessageCaptureRequestStage");
        for (var method : List.of(
                InterfaceProbe.method(presenter.getDeclaredMethod("X0", type("com.oplus.camera.yf"), String.class),
                        false, void.class),
                InterfaceProbe.method(presenter.getDeclaredMethod("Y1", event), false, boolean.class))) {
            module.deoptimize(method);
            hooks.add(method, chain -> request(chain, mode, front, external));
        }
        for (String name : List.of("q3", "e3")) {
            var consume = InterfaceProbe.method(presenter.getDeclaredMethod(name),false,String.class);
            module.deoptimize(consume);
            hooks.add(consume, chain -> {
                View v = view;
                Object value = chain.proceed();
                if (!DirectorPhotos.type(value)) return value;
                if (v == null || v.group == null) {
                    return !previousOffsets.empty() && rearPhoto(chain.getThisObject(), mode, front, external)
                            ? "default" : value;
                }
                return rearPhoto(chain.getThisObject(), mode, front, external)
                        && readView(chain.getThisObject()) != v ? "default" : value;
            });
        }
        director = input;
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

    private synchronized void replace(View next) {
        View old = view;
        if (old != null && old.group != null) previousOffsets.supersede(old.group);
        view = next;
    }

    // A fresh, complete native rear panel is the first point at which a reused
    // offset can once again be interpreted according to a different catalog.
    private synchronized void acknowledge(View started, View selected) {
        if (view == started) previousOffsets.bound(selected.catalog);
    }

    private boolean staleIndex(int index, View generation, View selected) {
        if (generation != null && generation.group != null && generation.group.index(index)
                && selected != generation) return true;
        return previousOffsets.stale(index, selected == null ? null : selected.catalog);
    }

    private void decline() {
        replace(null);
        directorState = "unavailable";
        streetState = colorState = "unavailable";
    }

    private Object result(Object original, Object mode, boolean types) {
        if (!"common".equals(mode)) return original;
        View root = view;
        if (root == null || original != (types ? root.originalTypes : root.originalTitles)) return original;
        Batch batch = assembling.get();
        View current = batch == null ? readView(null) : batch.selected;
        if (current == null
                || original != (types ? current.originalTypes : current.originalTitles)) return original;
        if (!current.matches()) {
            synchronized (this) {
                if (view == root) decline();
            }
            return original;
        }
        if (batch != null) {
            if (types) batch.rearTypes = true; else batch.rearTitles = true;
        }
        if (current.streetCount > 0 && "pending".equals(streetState))
            streetState = "added:" + current.streetCount;
        if (current.group != null) directorState = "added:" + DirectorPhotos.FILTERS.size();
        int colors = current.catalog.count() - current.streetCount - (current.group == null ? 0 : DirectorPhotos.FILTERS.size());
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

    private static Object sessionValue(View selected, Uri uri) {
        if (selected == null) return null;
        Object value = selected.buffers.get(uri);
        return value == null && selected.fallback != null ? selected.fallback.buffers.get(uri) : value;
    }

    Object lookup(Uri uri) {
        Pending forced = writing.get();
        if (forced != null && forced.uri.equals(uri)) return forced.buffer;
        View v = view;
        if (v == null || !inScope(v, uri)) return null;
        return sessionValue(readView(null), uri);
    }

    // Never clear an original preference while a transient director catalog owns the slot.
    // A key issued by an older generation may arrive after replacement, even with no live view.
    boolean isolateClear(Uri uri) {
        String key = uri.getFragment();
        if (director == null || key == null
                || !StreetCatalog.storagePath(uri.getScheme(), uri.getAuthority(), uri.getPath(), key)) return false;
        View v = view;
        boolean palette = issuedPalette.contains(key);
        if (!palette && (!Boolean.TRUE.equals(photo.get()) || !StreetCatalog.KEYS.contains(key)
                || ((v == null || v.group == null || !v.group.wasLive()) && previousOffsets.empty()))) return false;
        if (v != null) {
            v.buffers.remove(uri);
            if (v.fallback != null) v.fallback.buffers.remove(uri);
        }
        return true;
    }

    void clear(Uri uri) {
        View v = view;
        if (v == null) return;
        if (v.group != null && inScope(v, uri)) {
            v = current();
            if (v == null) return;
        }
        // bb.d.c consults lookup before removing. Keep the RC2 behavior for street-only catalogs.
        if (v.catalog.count() == v.streetCount || !inScope(v, uri)) v.buffers.remove(uri);
    }

    Object write(XposedInterface.Chain chain, Uri uri) throws Throwable {
        String key = uri.getFragment();
        if (!StreetCatalog.storagePath(uri.getScheme(), uri.getAuthority(), uri.getPath(), key)) return chain.proceed();
        View generation = view;
        boolean shared = Boolean.TRUE.equals(photo.get()) && StreetCatalog.KEYS.contains(key);
        boolean issued = issuedPalette.contains(key);
        if (!shared && !issued && (generation == null || !inScope(generation, uri))) return chain.proceed();

        View selected = current();
        Object value = chain.getArg(2);
        boolean directorValue = false;
        if (director != null) {
            if (shared && (StreetCatalog.INDEX.equals(key) || StreetCatalog.REMOTE.equals(key))
                    && value instanceof Integer index) {
                if (staleIndex(index, generation, selected)) return null;
                directorValue = selected != null && selected.group != null && selected.group.index(index);
            }
            if (shared && StreetCatalog.PREVIOUS.equals(key) && DirectorPhotos.type(value)) {
                if (selected != null && selected.group != null) directorValue = true;
                else if (!previousOffsets.empty() || (generation != null && generation.group != null)) return null;
            }
            if (issued) {
                if (selected == null || selected.group == null || !selected.intensities.contains(key)) return null;
                directorValue = true;
            }
        }
        if (selected == null || !inScope(selected, uri)) return chain.proceed();
        boolean previous = selected.catalog.count() > selected.streetCount && sessionValue(selected, uri) != null
                && StreetCatalog.PREVIOUS.equals(key) && value instanceof String;
        if (!previous && !directorValue && !selected.catalog.owns(uri.getScheme(), uri.getAuthority(), uri.getPath(),
                key, value, true)) return chain.proceed();
        // Preserve the last valid prefix selection in the fallback (including "original").
        // A newer prefix selection supersedes the optional tail, never the reverse.
        View v = !directorValue && selected.fallback != null ? selected.fallback : selected;
        Object local = v.buffers.get(uri);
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
        try {
            Object result = chain.proceed();
            if (selected.fallback != null && !directorValue) selected.buffers.remove(uri);
            return result;
        }
        finally { if (old == null) writing.remove(); else writing.set(old); }
    }
}
