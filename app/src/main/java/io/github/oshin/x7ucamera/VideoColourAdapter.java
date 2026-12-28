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
import io.github.oshin.x7ucamera.VideoBackupScope.Step;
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
    // The optional director group is evaluated only after the OEM has built its own groups.
    private volatile String directorStatus = "pending";
    private volatile DirectorPhotos.Source source;
    private volatile boolean colors = true;
    private volatile Object discarded;
    private volatile Layout frozen;
    private record Layout(List<String> prefix, int first, int end, java.util.Set<String> keys) {}
    private record Choice(WeakReference<Object> owner, WeakReference<Object> model,
                          WeakReference<Object> mode, int index) {}
    private volatile Choice prefixChoice;
    private volatile Extension extension;
    private record Extension(DirectorPhotos pair, View full, View plain) {}
    private volatile List<Issued> tails = List.of();
    private static final class Batch {
        final Object model, active;
        View pinned;
        Batch(Object model, Object active) { this.model = model; this.active = active; }
    }
    private final ThreadLocal<Batch> assembling = new ThreadLocal<>();
    private static Layout layout(VideoColourCatalog catalog, int first) {
        var keys = new java.util.HashSet<String>();
        var files = catalog.types();
        for (String lut : files.subList(first, files.size()))
            for (String p : List.of("intensity", "contrast", "saturation"))
                keys.add("key_palette_" + p + "_commonVideo_" + lut + "_rear");
        return new Layout(files.subList(0, catalog.baseSize()), first, files.size(), java.util.Set.copyOf(keys));
    }

    private boolean directorPalette(Uri uri) {
        var issued = frozen;
        if (issued == null || uri.getFragment() == null || !issued.keys.contains(uri.getFragment())) return false;
        var scheme = uri.getScheme();
        return ("sp".equals(scheme) || "mmkv".equals(scheme)) && "com.oplus.camera".equals(uri.getAuthority())
                && (indexPath(scheme, uri.getAuthority(), uri.getPath()) || ("/" + scheme).equals(uri.getPath()));
    }

    private boolean extended(Session s) {
        var e = extension;
        return s != null && e != null && e.full == s.view && view == e.full && !e.pair.retired();
    }

    private Extension prepare(Context context, Object rows, List<?> base, List<?> ids, VideoColourCatalog prefix,
                              View plain, java.util.function.ToIntFunction<PhotoColors.Color> validate) {
        if (source == null || !(rows instanceof List<?> raw) || raw.size() != 20
                || DirectorPhotos.occupied(prefix.types())) return null;
        try {
            if (!DirectorSource.accepts(context)) return null;
            String sdk = "com.oplus.ocs.camera.ipusdk.processunit.filter.list.FilterGroup";
            var group = type(sdk);
            var video = field(type(sdk + "Manager").getField("sVideoFilterGroup"), true, group);
            var back = field(group.getField("mBackTypeList"), false, List.class);
            var guard = new DirectorPhotos.Source() {
                public boolean ready() { return source.ready(); }
                public DirectorPhotos.Reading read() throws ReflectiveOperationException {
                    List<?> stock = (List<?>) back.get(video.get(null));
                    if (!prefix.types().subList(0, 20).equals(stock)) throw new IllegalStateException();
                    return source.read();
                }
            };
            var p = DirectorPhotos.prepare(new StreetCatalog(prefix.types(), prefix.titles(), prefix.baseSize()),
                    guard, validate);
            if (p == null || p.first != prefix.types().size() || p.extended.types().size() <= p.first
                    || p.extended.types().size() - 1 > StreetCatalog.MAX_INDEX) return null;
            var full = new VideoColourCatalog(p.extended.types(), p.extended.titles(), prefix.baseSize());
            return new Extension(p, new View(base, ids, full), plain);
        } catch (ReflectiveOperationException
                 | RuntimeException | LinkageError missing) {
            return null;
        }
    }

    // One synchronous camera request reads i3 and e3 separately. Do not switch
    // catalogs between those reads. Index writes still use the disposable session.
    private record Snapshot(Session value, long generation) {}
    private final ThreadLocal<Snapshot> request = new ThreadLocal<>();

    private Session pinned(Object active, Object mode) {
        Snapshot saved = request.get();
        if (saved == null || saved.generation != generation || active == null || !MODE.equals(mode)) return null;
        var s = saved.value;
        try {
            return s.mode.get() == active && s.view.valid() && host.matches(s.owner.get(), s.model.get(), active)
                    ? s : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError changed) {
            return null;
        }
    }

    private Object request(Chain chain) throws Throwable {
        long version = generation;
        Session candidate = session;
        Snapshot old = request.get();
        if (candidate == null || candidate.owner.get() != chain.getThisObject()
                || (old != null && old.value == candidate) || !extended(candidate)
                || current(candidate.mode.get(), MODE) != candidate || generation != version) return chain.proceed();
        return withSnapshot(chain, candidate, version, false, false);
    }

    private Object withSnapshot(Chain chain, Session s, long version, boolean selecting, boolean preset) throws Throwable {
        Snapshot old = request.get();
        request.set(new Snapshot(s, version));
        try { return selecting ? scoped(chain, s, preset) : chain.proceed(); }
        finally { if (old == null) request.remove(); else request.set(old); }
    }

    private Field cachedSelection;
    private Method setCachedSelection;
    private Field localGroup, localFiles;

    // dg.x.x4 dereferences z3().get(D0) before applying a valid selection.
    // Only normalize a cached index that this adapter actually issued, after
    // its own view retired and while the stock rear list still lacks that index.
    private boolean safeCache(Object owner, Session live) {
        if (frozen == null || presenterRef.get() != owner || tails.isEmpty()) return true;
        try {
            var mode = host.presenterMode.get(owner);
            if (!host.matches(owner, host.presenterModel.get(owner), mode)) return true;
            int i = cachedSelection.getInt(owner);
            if (!stale(owner, null, i, live)) return true;
            for (var tail : tails) {
                if (tail.mode.get() != mode || !tail.matches(owner, null, i)) continue;
                var files = (List<?>) localFiles.get(localGroup.get(null));
                if (i < files.size() || (live != null && i < live.view.catalog.types().size())) return true;
                if (files.isEmpty() || !"default".equals(files.get(0))) return false;
                setCachedSelection.invoke(owner, 0);
                return cachedSelection.getInt(owner) == 0;
            }
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    private void refresh() {
        Extension e = extension;
        if (e == null) return;
        boolean live = e.pair.live();
        synchronized (this) {
            if (extension != e) return;
            View next = live && !e.pair.retired() ? e.full : e.plain;
            if (e.pair.retired()) {
                directorStatus = "unavailable";
                extension = null;
            }
            if (view != next) {
                var was = session;
                session = null; // Never reuse a buffer with writes in flight or clamp a retired index.
                view = next;
                if (was != null && next != null && transaction.get() == null) binder.bind(was.owner.get());
            }
        }
    }

    private synchronized void rememberChoice(Session s, int index) {
        Extension e = extension;
        if (colors && e != null && session == s && index >= 0 && index < e.pair.first)
            prefixChoice = new Choice(s.owner, s.model, s.mode, index);
    }

    // Keep weak ownership until collection. A reload must not shrink the retired range.
    private void remember(Session s) {
        if (!extended(s)) return;
        var v = s.view.catalog;
        int first = extension.pair.first;
        directorStatus = "added:" + (v.types().size() - first);
        if (frozen == null) frozen = layout(v, first);
        for (var prior : tails) if (prior.owner.get() == s.owner.get() && prior.mode.get() == s.mode.get()) return;
        var next = new ArrayList<Issued>();
        for (var prior : tails) if (prior.mode.get() != null || prior.owner.get() != null) next.add(prior);
        next.add(new Issued(s.owner, s.mode, first, v.types().size()));
        tails = List.copyOf(next);
    }

    private boolean stale(Object owner, Object active, int i, Session s) {
        if (frozen == null) return false;
        for (var t : tails) {
            if (!t.matches(owner, active, i)) continue;
            try {
                if (owner == null) {
                    var p = t.owner.get();
                    if (p != null && active == host.presenterMode.get(p) && (boolean) host.front.invoke(p))
                        return false;
                    return !extended(s) || !s.view.catalog.added(i);
                }
                if (!host.matches(owner, host.presenterModel.get(owner), host.presenterMode.get(owner))) return false;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError lost) {
                return true;
            }
            return !extended(s) || !s.view.catalog.added(i);
        }
        return false;
    }

    boolean staleIndex(Uri uri, Object value) {
        var issued = frozen;
        if (issued == null || transaction.get() != null || !(value instanceof Integer i)
                || !INDEX.equals(uri.getFragment()) || !REAR.equals(uri.getPath())
                || !indexPath(uri.getScheme(), uri.getAuthority(), uri.getPath()))
            return false;
        return i >= issued.first && i < issued.end;
    }

    void installDirector(StreetFilterAdapter.Attach hook, DirectorPhotos.Source input, boolean includeColors)
            throws ReflectiveOperationException {
        if (input == null || source != null || view != null) throw new IllegalStateException();
        var presenter = type("dg.x");
        var model = type("cg.c");
        var mode = type("ch.a");
        var picker = method(model.getDeclaredMethod("k", int.class, Context.class, mode, String.class, boolean.class),
                false, ArrayList.class);
        var texture = method(presenter.getDeclaredMethod("u5", int.class, int.class, int.class, int.class),
                false, void.class);
        var event = type("com.oplus.camera.protocal.event.message.deviceProtocol.deviceControlRequest."
                + "EventMessageCaptureRequestStage");
        for (var m : List.of(
                method(presenter.getDeclaredMethod("X0", type("com.oplus.camera.yf"), String.class), false, void.class),
                method(presenter.getDeclaredMethod("Y1", event), false, boolean.class))) {
            module.deoptimize(m);
            hook.add(m, this::request);
        }
        var groups = type("com.oplus.camera.filter.FilterGroup");
        localGroup = field(type("com.oplus.camera.filter.FilterGroupManager").getField("sVideoFilterGroup"), true, groups);
        localFiles = field(groups.getField("mBackTypeList"), false, List.class);
        cachedSelection = field(presenter.getField("D0"), false, int.class);
        setCachedSelection = method(presenter.getDeclaredMethod("W4", int.class), false, void.class);
        var sink = buffer.newInstance("x7u-retired-video-palette");
        for (var m : List.of(picker, texture)) module.deoptimize(m);
        hook.add(picker, chain -> {
            if (!MODE.equals(chain.getArg(3)) || Integer.valueOf(1).equals(chain.getArg(0)))
                return chain.proceed();
            var old = assembling.get();
            var batch = new Batch(chain.getThisObject(), chain.getArg(2));
            assembling.set(batch);
            Object value;
            try { value = chain.proceed(); }
            finally { if (old == null) assembling.remove(); else assembling.set(old); }
            var pinned = batch.pinned;
            if (pinned != null && value instanceof ArrayList<?> rows && rows.size() == pinned.catalog.types().size()) {
                var now = current(batch.active, MODE);
                if (now == null || now.view != pinned || now.model.get() != batch.model)
                    return new ArrayList<>(rows.subList(0, pinned.catalog.baseSize()));
            }
            return value;
        });
        hook.add(texture, chain -> {
            var p = chain.getThisObject();
            Session s = session;
            if (s != null && s.owner.get() == p) s = current(s.mode.get(), MODE);
            else s = null;
            return stale(p, null, (int) chain.getArg(0), s) ? null : chain.proceed();
        });
        for (String name : List.of("q3", "e3")) {
            var getter = method(presenter.getDeclaredMethod(name), false, String.class);
            module.deoptimize(getter);
            hook.add(getter, chain -> {
                var e = extension;
                var s = session;
                Object value = chain.proceed();
                if (s != null && pinned(s.mode.get(), MODE) == s) return value;
                if (e != null && s != null && s.owner.get() == chain.getThisObject() && s.view == e.full
                        && DirectorPhotos.type(value) && current(s.mode.get(), MODE) != s) return "default";
                return value;
            });
        }
        discarded = sink;
        colors = includeColors;
        source = input;
    }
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
                           WeakReference<Object> mode, Object memory, Object indexKey, Uri indexUri, long epoch) {}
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
    String state() { return colors ? state : null; }

    String directorState() {
        if (source == null) return null;
        var active = extension;
        return active != null && active.pair.retired() ? "unavailable" : directorStatus;
    }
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
        installBackup(hook, presenter, model, mode, getKey, read);
        hook.add(init, chain -> {
            long token = rebuild();
            Object value = chain.proceed();
            if (token != generation) return value;
            try {
                if (!(chain.getArg(0) instanceof Context ctx) || !(chain.getArg(1) instanceof Map<?, ?> groups))
                    return value;
                Object back = video.get(null);
                List<?> base = (List<?>) files.get(back);
                List<?> ids = (List<?>) names.get(back);
                if (source != null && DirectorPhotos.FILTERS.stream().allMatch(i -> base.contains(i.item().type())))
                    directorStatus = "stock";
                if (ITEMS.stream().anyMatch(i -> base.contains(i.item().type()))) {
                    issued = List.of();
                    paletteIssued = false;
                    if (ITEMS.stream().allMatch(i -> base.contains(i.item().type()))) state = "stock";
                    return value;
                }
                retainRetired(base.size());
                if (!eligible((String) raw.invoke(null, FLAG, false), (boolean) enabled.invoke(null, FLAG),
                        (int) version.invoke(null, RECONCILE))) return value;
                var rows = groups.get("commonVideo-back");
                java.util.function.ToIntFunction<PhotoColors.Color> resolve = color -> {
                    try {
                        var item = color.item();
                        int id = CameraStringResources.id(ctx, item.label());
                        return id > 0 && (int) code.invoke(null, item.type()) == item.code()
                                && color.matches(new File("/odm/etc/camera")) ? id : 0;
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                        return 0;
                    }
                };
                var catalog = build(rows, base, ids, colors ? ITEMS : List.of(), resolve);
                if (catalog != null) {
                    View plain = colors ? new View(base, ids, catalog) : null;
                    Extension extra = prepare(ctx, rows, base, ids, catalog, plain, resolve);
                    synchronized (this) {
                        if (token != generation || (frozen != null && !frozen.prefix.equals(base))) return value;
                        extension = extra;
                        view = plain;
                        if (plain != null) state = "pending";
                        if (extra != null) directorStatus = "pending";
                    }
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
                if (extension != null && !REAR.equals(uri.getPath())) {
                    extension.pair.retire();
                    refresh();
                    return;
                }
                int original = (int) read.invoke(null, 0, active, MODE);
                if (original < 0 || original >= v.catalog.baseSize()) return;
                var previousChoice = prefixChoice;
                if (previousChoice != null && previousChoice.owner.get() == owner && previousChoice.model.get() == current
                        && previousChoice.mode.get() == active && previousChoice.index < v.catalog.types().size())
                    original = previousChoice.index;
                Object memory = buffer.newInstance("x7u-video-colors");
                if (!(boolean) seed.invoke(memory, original, INDEX)) return;
                if (ref == presenterRef && v == view && v.valid() && host.matches(owner, current, active)) {
                    session = new Session(v, ref, new WeakReference<>(current),
                            new WeakReference<>(active), memory, index, uri, generation);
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
        hook.add(write, chain -> {
            var active = chain.getArg(1);
            var modeName = chain.getArg(0);
            var s = indexScope(active, modeName);
            if (MODE.equals(modeName) && stale(null, active, (int) chain.getArg(2), s)) return null;
            if (s == null && MODE.equals(modeName) && active != null
                    && retired(null, active, (int) chain.getArg(2))) return null;
            Object result = scoped(chain, s, false);
            if (s != null && extension != null) rememberChoice(s, (int) chain.getArg(2));
            return result;
        });
        for (var m : List.of(select, previous, pause, reselect, stop)) hook.add(m, chain -> {
            long epoch = generation;
            boolean selecting = m.equals(select) || m.equals(reselect);
            if (selecting && source != null) {
                var p = chain.getThisObject();
                var bound = session;
                var live = bound == null || bound.owner.get() != p ? null : current(bound.mode.get(), MODE);
                if (stale(p, null, (int) chain.getArg(0), live) || !safeCache(p, live)) return null;
            }
            Session s = session;
            if (m.equals(stop) && chain.getThisObject() == presenterRef.get())
                presenterRef = new WeakReference<>(null);
            if (selecting && (s == null || chain.getThisObject() != s.owner.get() || current(s.mode.get(), MODE) == null)
                    && retired(chain.getThisObject(), null, (int) chain.getArg(0))) return null;
            if (s == null || chain.getThisObject() != s.owner.get()) return scoped(chain, null, false);
            boolean end = m.equals(stop);
            try {
                if (!end && !m.equals(pause) && current(s.mode.get(), MODE) != s) {
                    // A reused presenter may already belong to the front camera or another mode.
                    // Do not consume its ordinary selection just because this session is stale.
                    if (selecting && source != null) {
                        var owner = chain.getThisObject();
                        if (stale(owner, null, (int) chain.getArg(0), null) || !safeCache(owner, null)) return null;
                    }
                    return scoped(chain, null, false);
                }
                boolean preset = m.equals(reselect) && s.view.catalog.added((int) chain.getArg(0));
                // x4 reads z3 twice. A different thread may retire the tail between
                // those reads, including after D0 has already passed its range check.
                if (selecting && frozen != null) {
                    if (epoch != generation) return null;
                    return withSnapshot(chain, s, epoch, true, preset);
                }
                return scoped(chain, s, preset);
            } finally {
                if (end && session == s) {
                    session = null;
                    state = "pending";
                    if (extension != null) directorStatus = "pending";
                }
            }
        });
    }

    private final VideoBackupScope<Session> backup = new VideoBackupScope<>();

    private Method multiView;

    private boolean ordinary(Session s, Object active) {
        return s != null && session == s && view == s.view && sameHost(s, active) && session == s;
    }

    private boolean sameHost(Session s, Object active) {
        if (active == null || active != s.mode.get() || active.getClass() != multiView.getDeclaringClass()
                || s.epoch != generation || s.owner != presenterRef) return false;
        try {
            return !(boolean) multiView.invoke(active) && s.view.valid()
                    && host.matches(s.owner.get(), s.model.get(), active)
                    && s.epoch == generation && s.owner == presenterRef;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError changed) {
            return false;
        }
    }

    // Il -> nl -> kb.c1.r -> dg.x.g3 -> cg.c.e -> i -> h -> bb.d.a.
    // The independent nl in v3 and all other filter clients must keep seeing the live selection.
    private void installBackup(StreetFilterAdapter.Attach hook, Class<?> presenter, Class<?> model,
                               Class<?> mode, Method getKey, Method read) throws ReflectiveOperationException {
        var video = type("com.oplus.camera.module.a");
        if (!mode.isAssignableFrom(video)) throw new NoSuchMethodException("CommonVideoMode");
        multiView = method(video.getDeclaredMethod("Cl"), false, boolean.class);
        var save = method(video.getDeclaredMethod("Il"), false, void.class);
        var effects = method(video.getDeclaredMethod("nl"), false, boolean.class);
        var find = method(type("kb.c1").getDeclaredMethod("r"), false, presenter);
        var filter = method(presenter.getDeclaredMethod("g3"), false, int.class);
        var index = method(model.getDeclaredMethod("e", mode, String.class, boolean.class), false, int.class);
        var panel = new VideoFilterPanel(loader, presenter, host.presenterMode);
        for (var m : List.of(save, effects, find, filter, index, getKey, panel.root, panel.expanded, panel.child))
            module.deoptimize(m);

        hook.add(save, chain -> {
            Session s = session;
            return backup.save(ordinary(s, chain.getThisObject()) ? s : null, chain::proceed);
        });
        hook.add(effects, chain -> backup.enter(Step.EFFECTS,
                s -> s.mode.get() == chain.getThisObject(), chain::proceed));
        hook.add(find, chain -> !backup.active() ? chain.proceed() : backup.resolve(Step.PRESENTER,
                (s, value) -> value == s.owner.get(), chain::proceed));
        hook.add(filter, chain -> !backup.active() ? chain.proceed() : backup.enter(Step.FILTER,
                s -> s.owner.get() == chain.getThisObject(), chain::proceed));
        hook.add(index, chain -> !backup.active() ? modelIndex(chain) : backup.enter(Step.MODEL,
                s -> s.model.get() == chain.getThisObject() && s.mode.get() == chain.getArg(0)
                        && MODE.equals(chain.getArg(1)) && Boolean.FALSE.equals(chain.getArg(2)),
                () -> modelIndex(chain)));
        hook.add(read, chain -> !backup.active() ? readIndex(chain) : backup.enter(Step.INDEX,
                s -> MODE.equals(chain.getArg(2)) && ordinary(s, chain.getArg(1)),
                () -> readIndex(chain)));
        hook.add(getKey, chain -> !backup.active() ? chain.proceed() : backup.resolve(Step.KEY,
                (s, key) -> key == s.indexKey && s.mode.get() == chain.getArg(0) && MODE.equals(chain.getArg(1)),
                chain::proceed));
        hook.add(panel.root, chain -> !backup.active() ? chain.proceed() : backup.resolve(Step.ROOT,
                (s, root) -> s.mode.get() == chain.getThisObject() && panel.isContainer(root), chain::proceed));
        hook.add(panel.expanded, chain -> !backup.active() ? chain.proceed() :
                backup.group(chain.getThisObject(), chain::proceed));
        hook.add(panel.child, chain -> !backup.active() ? chain.proceed() : backup.child((s, root) ->
                ordinary(s, s.mode.get()) && panel.showing(root, chain.getThisObject(), s.mode.get(), s.owner.get()),
                chain::proceed));
    }

    // This is the integer repository read, never a write, clear or URI lookup. Suspend even
    // an enclosing x4/v4 transaction for this single call, then restore it on every exit.
    Object readStoredIndex(Uri uri, Chain chain) throws Throwable {
        Scope scope = transaction.get();
        Session s = scope == null ? null : scope.session;
        if (!backup.take(s) || s == null || session != s || view != s.view || generation != s.epoch
                || !s.indexUri.equals(uri) || !(chain.getArg(2) instanceof Integer)
                || (chain.getArg(1) != Integer.class && chain.getArg(1) != int.class)) return chain.proceed();
        Object result = scoped(chain, null, false);
        backup.confirm(s, result);
        return result;
    }

    private Object modelIndex(Chain chain) throws Throwable {
        if (source == null) return chain.proceed();
        if (!MODE.equals(chain.getArg(1)) || !Boolean.FALSE.equals(chain.getArg(2))) return chain.proceed();
        var active = chain.getArg(0);
        var snapshot = pinned(active, MODE);
        if (snapshot != null && snapshot.model.get() == chain.getThisObject()) {
            Object value = chain.proceed();
            // A selection pins the live list, not a previous camera binding's saved index.
            if (backup.confirmed(snapshot) && !sameHost(snapshot, active)) return 0;
            return value;
        }
        Session before = indexScope(active, MODE);
        Object value = chain.proceed();
        if (before != null && before.model.get() == chain.getThisObject() && before != current(active, MODE)
                && frozen != null) {
            // e() reads the index, then the list. Withdrawing the optional tail in
            // between must not turn a confirmed stock filter into the default.
            if (backup.stockResult(before, value, before.view.catalog.baseSize()) && sameHost(before, active))
                return value;
            return 0;
        }
        return value;
    }

    private Object readIndex(Chain chain) throws Throwable {
        var active = chain.getArg(1);
        var modeName = chain.getArg(2);
        Session saved = pinned(active, modeName);
        return scoped(chain, saved != null ? saved : indexScope(active, modeName), false);
    }

    private synchronized void boundary(Object owner) {
        prefixChoice = null;
        session = null;
        presenterRef = new WeakReference<>(owner);
        if (view != null) state = "pending";
        if (extension != null) directorStatus = "pending";
    }

    private synchronized void ensure(Object owner) {
        refresh();
        if (session == null && view != null) binder.bind(owner);
    }

    private volatile long generation;
    private synchronized long rebuild() {
        reset();
        return generation;
    }

    private synchronized void reset() {
        generation++;
        prefixChoice = null;
        if (extension != null) extension.pair.retire();
        extension = null;
        session = null;
        view = null;
        state = directorStatus = "unavailable";
    }

    private void decline(Throwable failure) {
        reset();
        module.log(Log.WARN, CameraModule.TAG, "Video color filters unavailable", failure);
    }

    private Session current(Object active, Object mode) {
        if (MODE.equals(mode) && extension != null) refresh();
        Session s = session;
        if (s == null || active == null || active != s.mode.get() || !MODE.equals(mode)) return null;
        try {
            if (s.view != view) return null;
            if (!s.view.valid()) { synchronized (this) { if (session == s) reset(); } return null; }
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
        Batch batch = assembling.get();
        if (batch != null && batch.model == model && batch.active == active && MODE.equals(mode)
                && !types && batch.pinned != null) return batch.pinned.catalog.titles();
        // A concurrent withdrawal may install the prefix buffer before e3 reads.
        // Finish this request with its original values, never its storage mutations.
        Session saved = rear ? pinned(active, mode) : null;
        if (saved != null && saved.model.get() == model
                && original == (types ? saved.view.files : saved.view.names))
            return types ? saved.view.catalog.types() : saved.view.catalog.titles();
        if (rear && MODE.equals(mode) && extension != null) refresh();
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
        if (types && batch != null && batch.model == model && batch.active == active)
            batch.pinned = s.view;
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
        if (extension != null && s.view == extension.full && !extended(s)) return false;
        int start = s.view.catalog.baseSize();
        Object active = s.mode.get();
        if (active == null || s.owner.get() == null) return false;
        if (colors) {
            paletteIssued = true;
            state = "added:" + ITEMS.size();
        }
        if (source != null) remember(s);
        if (colors) issued = issueRange(issued, s.owner, s.mode, start);
        return true;
    }

    static List<Issued> issueRange(List<Issued> prior, WeakReference<Object> owner,
                                   WeakReference<Object> mode, int start) {
        // A presenter binding survives catalog rebuilds. Only the mode reference
        // is allocated anew for each Session, even when its referent is reused.
        Object active = mode.get();
        if (active == null || owner.get() == null) return prior;
        for (var i : prior) {
            if (i.owner == owner && i.mode == mode && i.first == start
                    && i.end == start + ITEMS.size()) return prior;
        }
        var pending = new ArrayList<Issued>();
        for (var i : prior) {
            Object previous = i.mode.get();
            if (previous != null && (previous != active || i.first != start)) pending.add(i);
        }
        pending.add(new Issued(owner, mode, start, start + ITEMS.size()));
        return List.copyOf(pending);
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
        if (directorPalette(uri)) {
            if (extended(s)) return s.memory;
            // A clear/write that passed bb.d just before withdrawal must never fall through.
            return discarded;
        }
        if (!colors && PALETTE.contains(uri.getFragment() == null ? "" : uri.getFragment())) return null;
        if (s == null || !owns(uri.getScheme(), uri.getAuthority(), uri.getPath(), uri.getFragment(),
                local != null, local != null && local.preset)) return null;
        return s.memory;
    }

    // A late palette callback must not create a preference for a retired LUT. In a bound
    // write transaction an unrecognised partition also must not receive a synthetic index.
    boolean rejectMutation(Uri uri) {
        String key = uri.getFragment();
        if (directorPalette(uri)) return !extended(
                transaction.get() == null ? session : transaction.get().session);
        if ((!paletteIssued && frozen == null) || key == null || !KEYS.contains(key) || !"com.oplus.camera".equals(uri.getAuthority()))
            return false;
        Scope scope = transaction.get();
        if (PALETTE.contains(key)) return colors && lookup(uri) == null
                && owns(uri.getScheme(), uri.getAuthority(), uri.getPath(), key, false, false);
        if (scope == null || (PRESET.equals(key) && !scope.preset) || PREVIOUS.equals(key)) return false;
        return lookup(uri) == null;
    }
}
