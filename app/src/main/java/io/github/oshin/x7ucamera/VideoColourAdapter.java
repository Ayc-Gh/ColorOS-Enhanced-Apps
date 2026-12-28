// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import static io.github.oshin.x7ucamera.VideoColourCatalog.*;
import static io.github.oshin.windowcapture.InterfaceProbe.*;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import io.github.libxposed.api.XposedInterface.Chain;
import io.github.oshin.windowcapture.CameraStringResources;
import java.io.File;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The SDK and static filter group retain the original ordering and partition policy. */
final class VideoColourAdapter {
    private static final String FLAG = "com.oplus.video.color_extraction.support";
    private static final String RECONCILE = "com.oplus.camera.filter.selection.reconcile.version";
    private final CameraModule module;
    private final ClassLoader loader;
    private final Constructor<?> buffer;
    private volatile View view;
    private volatile Session session;
    private volatile WeakReference<Object> presenterRef = new WeakReference<>(null);
    @FunctionalInterface private interface Binder { void bind(Object owner); }
    private Binder binder;
    // Remember only weak identities and the synthetic range. A static write can
    // arrive after the presenter was rebound to another mode or collected.
    private volatile List<Issued> issued = List.of();
    private volatile boolean paletteIssued;
    private volatile String state = "pending";
    private final ThreadLocal<Scope> transaction = new ThreadLocal<>();

    private record View(List<?> files, List<?> names, VideoColourCatalog catalog) {
        boolean valid() { return catalog.matches(files, names); }
    }
    private record Session(View view, WeakReference<Object> owner, WeakReference<Object> model,
                           WeakReference<Object> mode, Object memory) {}
    private record Scope(Session session, boolean preset) {}
    record Issued(WeakReference<Object> owner, WeakReference<Object> mode, int first, int end) {
        boolean matches(Object presenter, Object active, int index) {
            if (index < first || index >= end) return false;
            return presenter == null ? active != null && active == mode.get() : presenter == owner.get();
        }

        Issued afterRebuild(int size) {
            if (mode.get() == null || end <= size) return null;
            // A larger stock prefix may take over part of a previously appended range.
            return first >= size ? this : new Issued(owner, mode, size, end);
        }
    }
    private record Host(Method mode, Method kind, Method main, Method front, Method external,
                        Field presenterMode, Field presenterModel, Field remote) {
        boolean matches(Object owner, Object model, Object modeObject) throws ReflectiveOperationException {
            return owner != null && modeObject != null && model != null
                    && modeObject == presenterMode.get(owner) && model == presenterModel.get(owner)
                    && !remote.getBoolean(model) && rear(mode.invoke(owner), kind.invoke(owner),
                    (boolean) main.invoke(owner), (boolean) front.invoke(owner), (boolean) external.invoke(owner));
        }
    }
    private Host host;
    VideoColourAdapter(CameraModule module, ClassLoader loader, Constructor<?> buffer) {
        this.module = module;
        this.loader = loader;
        this.buffer = buffer;
    }
    String state() { return state; }
    private Class<?> type(String name) throws ClassNotFoundException {
        return Class.forName(name, false, loader);
    }

    void install(StreetFilterAdapter.Attach hook) throws ReflectiveOperationException {
        var presenter = type("dg.x");
        var parent = type("nc.w");
        var model = type("cg.c");
        var mode = type("ch.a");
        var group = type("com.oplus.camera.filter.FilterGroup");
        var manager = type("com.oplus.camera.filter.FilterGroupManager");
        var config = type("com.oplus.camera.configure.CameraConfig");
        var key = type("com.oplus.camera.data.DataKey");
        if (!parent.isAssignableFrom(presenter) || buffer.getDeclaringClass() != type("cb.f"))
            throw new NoSuchMethodException("Video filter host");
        host = new Host(method(parent.getMethod("h"), false, String.class),
                method(parent.getMethod("k"), false, String.class),
                method(parent.getMethod("q1"), false, boolean.class),
                method(parent.getMethod("s1"), false, boolean.class),
                method(parent.getMethod("r1"), false, boolean.class),
                field(parent.getField("a"), false, mode), field(presenter.getField("R"), false, model),
                field(model.getField("a"), false, boolean.class));
        var init = method(manager.getDeclaredMethod("initFromIpu", Context.class, HashMap.class), true, void.class);
        var video = field(manager.getField("sVideoFilterGroup"), true, group);
        var files = field(group.getField("mBackTypeList"), false, List.class);
        var names = field(group.getField("mBackNameIdList"), false, List.class);
        var raw = method(config.getMethod("w", String.class, boolean.class), true, String.class);
        var enabled = method(config.getMethod("getConfigBooleanValue", String.class), true, boolean.class);
        var version = method(config.getMethod("n", String.class), true, int.class);
        var code = method(type("com.oplus.camera.filter.FilterHelper")
                .getMethod("getFilterEnumType", String.class), true, int.class);
        var start = method(presenter.getDeclaredMethod("M1", Bundle.class), false, void.class);
        var change = method(parent.getDeclaredMethod("Z", int.class, String.class), false, void.class);
        var stop = method(presenter.getDeclaredMethod("N1", boolean.class), false, void.class);
        var pause = method(presenter.getDeclaredMethod("X1", boolean.class), false, void.class);
        var select = method(presenter.getDeclaredMethod("x4", int.class), false, void.class);
        var reselect = method(presenter.getDeclaredMethod("v4", int.class), false, void.class);
        var previous = method(presenter.getDeclaredMethod("u0", type("com.oplus.ocs.camera.config.FeatureKey")),
                false, Object.class);
        var getKey = method(model.getMethod("h", mode, String.class), true, key);
        var expected = field(type("r9.f").getField("E1"), true, key);
        var toUri = method(key.getMethod("h"), false, Uri.class);
        var seed = method(buffer.getDeclaringClass().getMethod("f", int.class, String.class), false, boolean.class);
        var read = method(model.getDeclaredMethod("i", int.class, mode, String.class), true, int.class);
        var write = method(model.getDeclaredMethod("x", String.class, mode, int.class, boolean.class), true, void.class);
        var titles = method(model.getDeclaredMethod("l", int.class, mode, String.class), false, List.class);
        var types = method(model.getDeclaredMethod("o", mode, String.class, boolean.class), false, List.class);
        // Require the selection, texture and recording entry points. Never patch a frame or encoder.
        method(presenter.getDeclaredMethod("q3"), false, String.class);
        method(presenter.getDeclaredMethod("u5", int.class, int.class, int.class, int.class), false, void.class);
        method(presenter.getDeclaredMethod("S3"), false, boolean.class);
        method(type("eg.b").getDeclaredMethod("process",
                type("com.oplus.camera.filter.texturepreview.FrameInfo")), false, boolean.class);
        method(type("wf.p").getDeclaredMethod("videoEffectProcess", type("com.oplus.camera.common.gl.k"),
                type("com.oplus.camera.common.gl.j"), int.class, int.class, int.class, int.class, int.class, int.class),
                false, boolean.class);

        for (var m : List.of(init, start, change, stop, pause, select, reselect, previous, read, write, titles, types))
            module.deoptimize(m);
        hook.add(init, chain -> {
            reset();
            Object value = chain.proceed();
            try {
                if (!(chain.getArg(0) instanceof Context ctx) || !(chain.getArg(1) instanceof Map<?, ?> groups))
                    return value;
                Object back = video.get(null);
                List<?> base = (List<?>) files.get(back);
                List<?> ids = (List<?>) names.get(back);
                if (ITEMS.stream().anyMatch(i -> base.contains(i.item().type()))) {
                    issued = List.of();
                    paletteIssued = false;
                    if (ITEMS.stream().allMatch(i -> base.contains(i.item().type()))) state = "stock";
                    return value;
                }
                retainRetired(base.size());
                if (!eligible((String) raw.invoke(null, FLAG, false), (boolean) enabled.invoke(null, FLAG),
                        (int) version.invoke(null, RECONCILE))) return value;
                var catalog = build(groups.get("commonVideo-back"), base, ids, color -> {
                    try {
                        var item = color.item();
                        int id = CameraStringResources.id(ctx, item.label());
                        return id > 0 && (int) code.invoke(null, item.type()) == item.code()
                                && color.matches(new File("/odm/etc/camera")) ? id : 0;
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                        return 0;
                    }
                });
                if (catalog != null) {
                    view = new View(base, ids, catalog);
                    state = "pending";
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                decline(failure);
            }
            return value;
        });
        binder = owner -> {
            View v = view;
            var ref = presenterRef;
            if (owner == null || ref.get() != owner || v == null || session != null) return;
            try {
                Object active = host.presenterMode.get(owner);
                Object current = host.presenterModel.get(owner);
                if (!host.matches(owner, current, active)) return;
                Object index = getKey.invoke(null, active, MODE);
                if (index == null || index != expected.get(null)) return;
                Uri uri = (Uri) toUri.invoke(index);
                if (!INDEX.equals(uri.getFragment()) || !indexPath(uri.getScheme(), uri.getAuthority(), uri.getPath()))
                    return;
                int original = (int) read.invoke(null, 0, active, MODE);
                if (original < 0 || original >= v.catalog.baseSize()) return;
                Object memory = buffer.newInstance("x7u-video-colors");
                if (!(boolean) seed.invoke(memory, original, INDEX)) return;
                if (ref == presenterRef && v == view && v.valid() && host.matches(owner, current, active)) {
                    session = new Session(v, new WeakReference<>(owner), new WeakReference<>(current),
                            new WeakReference<>(active), memory);
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                decline(failure);
            }
        };
        hook.add(start, chain -> {
            var owner = chain.getThisObject();
            boundary(owner);
            try {
                // M1 reads g3 before settling the OEM E1 partition. Recheck it on return.
                Object value = chain.proceed();
                if (owner == presenterRef.get()) {
                    boundary(owner);
                    ensure(owner);
                }
                return value;
            } catch (Throwable failure) {
                if (owner == presenterRef.get()) boundary(null);
                throw failure;
            }
        });
        hook.add(change, chain -> {
            var owner = chain.getThisObject();
            if (owner != presenterRef.get()) return chain.proceed();
            // Reused presenters: kb.c1 calls j0(newMode,feature), then Z(cameraId,mode).
            // Keep the old scope out of the new mode. k() may still lag Z, so bind on o/l.
            boundary(null);
            Object value = chain.proceed();
            if (presenterRef.get() == null) boundary(owner);
            return value;
        });
        hook.add(types, chain -> result(chain.proceed(), chain.getThisObject(), chain.getArg(0), chain.getArg(1),
                Boolean.FALSE.equals(chain.getArg(2)), true));
        hook.add(titles, chain -> result(chain.proceed(), chain.getThisObject(), chain.getArg(1), chain.getArg(2),
                !Integer.valueOf(1).equals(chain.getArg(0)), false));
        hook.add(read, chain -> scoped(chain, indexScope(chain.getArg(1), chain.getArg(2)), false));
        hook.add(write, chain -> {
            var active = chain.getArg(1);
            var modeName = chain.getArg(0);
            var s = indexScope(active, modeName);
            if (s == null && MODE.equals(modeName) && active != null
                    && retired(null, active, (int) chain.getArg(2))) return null;
            return scoped(chain, s, false);
        });
        for (var m : List.of(select, previous, pause, reselect, stop)) hook.add(m, chain -> {
            Session s = session;
            if (m.equals(stop) && chain.getThisObject() == presenterRef.get())
                presenterRef = new WeakReference<>(null);
            if ((m.equals(select) || m.equals(reselect))
                    && (s == null || chain.getThisObject() != s.owner.get() || current(s.mode.get(), MODE) == null)
                    && retired(chain.getThisObject(), null, (int) chain.getArg(0))) return null;
            if (s == null || chain.getThisObject() != s.owner.get()) return scoped(chain, null, false);
            boolean end = m.equals(stop);
            try {
                if (!end && !m.equals(pause) && current(s.mode.get(), MODE) == null)
                    return scoped(chain, null, false);
                boolean preset = m.equals(reselect) && s.view.catalog.added((int) chain.getArg(0));
                return scoped(chain, s, preset);
            } finally {
                if (end && session == s) {
                    session = null;
                    state = "pending";
                }
            }
        });
    }

    private synchronized void boundary(Object owner) {
        session = null;
        presenterRef = new WeakReference<>(owner);
        if (view != null) state = "pending";
    }

    private synchronized void ensure(Object owner) {
        if (session == null) binder.bind(owner);
    }

    private synchronized void reset() {
        session = null;
        view = null;
        state = "unavailable";
    }

    private void decline(Throwable failure) {
        reset();
        module.log(Log.WARN, CameraModule.TAG, "Video color filters unavailable", failure);
    }

    private Session current(Object active, Object mode) {
        Session s = session;
        if (s == null || active == null || active != s.mode.get() || !MODE.equals(mode)) return null;
        try {
            if (s.view != view || !s.view.valid()) { reset(); return null; }
            return host.matches(s.owner.get(), s.model.get(), active) ? s : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            decline(failure);
            return null;
        }
    }

    // A nested cg.c.x must finish in the same buffer if the group is rebuilt during a callback.
    private Session indexScope(Object active, Object mode) {
        Scope old = transaction.get();
        if (old != null && active != null && active == old.session.mode.get() && MODE.equals(mode))
            return old.session;
        return current(active, mode);
    }

    private Object result(Object original, Object model, Object active, Object mode, boolean rear, boolean types) {
        View v = view;
        if (!rear || v == null || model == null || active == null || !MODE.equals(mode)
                || original != (types ? v.files : v.names)) return original;
        if (session == null) {
            var owner = presenterRef.get();
            try {
                if (owner == null || model != host.presenterModel.get(owner)
                        || active != host.presenterMode.get(owner)) return original;
                ensure(owner);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                decline(failure);
                return original;
            }
        }
        Session s = current(active, mode);
        if (s == null || model != s.model.get() || original != (types ? s.view.files : s.view.names))
            return original;
        if (!markIssued(s)) return original;
        return types ? s.view.catalog.types() : s.view.catalog.titles();
    }

    private synchronized void retainRetired(int size) {
        if (issued.isEmpty()) return;
        var kept = new ArrayList<Issued>();
        for (var i : issued) {
            Issued remaining = i.afterRebuild(size);
            if (remaining != null) kept.add(remaining);
        }
        issued = List.copyOf(kept);
    }

    private synchronized boolean markIssued(Session s) {
        if (session != s || view != s.view) return false;
        int start = s.view.catalog.baseSize();
        Object active = s.mode.get();
        if (active == null || s.owner.get() == null) return false;
        paletteIssued = true;
        state = "added:3";
        for (var i : issued) if (i.owner == s.owner) return true;
        var pending = new ArrayList<Issued>();
        for (var i : issued) {
            Object previous = i.mode.get();
            if (previous != null && (previous != active || i.first != start)) pending.add(i);
        }
        pending.add(new Issued(s.owner, s.mode, start, start + ITEMS.size()));
        issued = List.copyOf(pending);
        return true;
    }

    private boolean retired(Object owner, Object mode, int index) {
        for (var i : issued) {
            if (!i.matches(owner, mode, index)) continue;
            Object p = i.owner.get();
            try {
                // cg.c.x supplies an exact mode object. x4/v4 supply only a presenter
                // and must still pass the rear-video check after that presenter is reused.
                if (mode != null && (p == null || host.presenterMode.get(p) != mode)) return true;
                if (host.matches(p, host.presenterModel.get(p), i.mode.get())) return true;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                return true;
            }
        }
        return false;
    }

    private Object scoped(Chain chain, Session s, boolean preset) throws Throwable {
        Scope old = transaction.get();
        if (old == null && s == null) return chain.proceed();
        if (s == null) transaction.remove();
        else transaction.set(new Scope(s, preset));
        try { return chain.proceed(); }
        finally { if (old == null) transaction.remove(); else transaction.set(old); }
    }

    // bb.d.a/c/d all resolve cb.a.a(Uri) synchronously. A single per-presenter cb.f handles
    // reads, writes, removal and notifications. The OEM persistence path never receives added indices.
    Object lookup(Uri uri) {
        Scope local = transaction.get();
        Session s = local == null ? session : local.session;
        if (s == null || !owns(uri.getScheme(), uri.getAuthority(), uri.getPath(), uri.getFragment(),
                local != null, local != null && local.preset)) return null;
        return s.memory;
    }

    // A late palette callback must not create a preference for a retired LUT. In a bound
    // write transaction an unrecognised partition also must not receive a synthetic index.
    boolean rejectMutation(Uri uri) {
        String key = uri.getFragment();
        if (!paletteIssued || key == null || !KEYS.contains(key) || !"com.oplus.camera".equals(uri.getAuthority()))
            return false;
        Scope scope = transaction.get();
        if (PALETTE.contains(key)) return lookup(uri) == null
                && owns(uri.getScheme(), uri.getAuthority(), uri.getPath(), key, false, false);
        if (scope == null || (PRESET.equals(key) && !scope.preset) || PREVIOUS.equals(key)) return false;
        return lookup(uri) == null;
    }
}
