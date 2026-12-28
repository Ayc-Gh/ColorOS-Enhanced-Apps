// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import android.content.Context;
import android.content.SharedPreferences;
import io.github.oshin.windowcapture.CompatibilityPolicy;
import io.github.oshin.windowcapture.InterfaceProbe;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Set;

/** Read the already initialized local OEM SDK and the exact preference used by CameraManager.V1. */
final class DirectorSource implements DirectorPhotos.Source {
    private static final String S="com.oplus.ocs.camera.";
    private static final String IP=S+"ipusdk.processunit.filter.";
    private static final String A="com.oplus.camera.";
    static boolean accepts(Context context) {
        return context != null && "com.oplus.camera".equals(context.getPackageName())
                && CompatibilityPolicy.device(android.os.Build.MODEL);
    }

    private final SharedPreferences prefs;
    private final Field inited, key, group, back;
    private final Method raw, keys, effective, instance, getter, v1, filters;
    private volatile boolean created, generated;

    DirectorSource(ClassLoader loader, SharedPreferences prefs) throws ReflectiveOperationException {
        this.prefs=prefs;
        var aps=Class.forName(S+"consumer.apsAdapter.adapter.ApsUtils",false,loader);
        var manager=Class.forName(IP+"list.FilterGroupManager",false,loader);
        var fg=Class.forName(IP+"list.FilterGroup",false,loader);
        var repo=Class.forName(A+"data.DataManager",false,loader);
        var dk=Class.forName(A+"data.DataKey",false,loader);
        var ck=Class.forName("cg.a",false,loader);
        inited=InterfaceProbe.field(aps.getDeclaredField("inited"),true,boolean.class);
        inited.setAccessible(true);
        group=InterfaceProbe.field(manager.getField("sFilterGroup"),true,fg);
        back=InterfaceProbe.field(fg.getField("mBackTypeList"),false,List.class);
        raw=InterfaceProbe.method(aps.getDeclaredMethod("getVendorTagConfig",String.class),true,String.class);
        keys=InterfaceProbe.method(aps.getDeclaredMethod("getAllVendorTagConfigKeys"),true,Set.class);
        effective=InterfaceProbe.method(manager.getDeclaredMethod("getConfigBooleanValue",String.class),true,boolean.class);
        key=InterfaceProbe.field(ck.getField("U"),true,dk);
        instance=InterfaceProbe.method(repo.getDeclaredMethod("getInstance"),true,repo);
        getter=InterfaceProbe.method(repo.getDeclaredMethod("c",dk),false,Object.class);
        v1=InterfaceProbe.method(Class.forName(A+"CameraManager",false,loader).getDeclaredMethod("V1"),false,void.class);
        filters=InterfaceProbe.method(Class.forName(IP+"FilterProcessUnitSDK",false,loader)
                .getDeclaredMethod("getAllFilters"),false,void.class);
    }
    void attach(StreetFilterAdapter.Attach hooks) {
        hooks.add(v1,chain -> {
            created=false;
            Object r=chain.proceed();
            created=true;
            return r;
        });
        hooks.add(filters,chain -> {
            generated=false;
            Object r=chain.proceed();
            generated=true;
            return r;
        });
    }
    @Override public boolean ready() { return created && generated; }

    private DirectorPhotos.Tag tag(Set<?> known, String k) throws ReflectiveOperationException {
        return new DirectorPhotos.Tag(known.contains(k), (String) raw.invoke(null, k), (boolean) effective.invoke(null, k));
    }
    DirectorPhotos.Source video() {
        return new DirectorPhotos.Source() {
            @Override public boolean ready() { return DirectorSource.this.ready(); }
            @Override public DirectorPhotos.Reading read() throws ReflectiveOperationException {
                return DirectorSource.this.read(CameraOption.DIRECTOR_VIDEO);
            }
        };
    }

    @Override public DirectorPhotos.Reading read() throws ReflectiveOperationException {
        return read(CameraOption.DIRECTOR);
    }

    private DirectorPhotos.Reading read(CameraOption option) throws ReflectiveOperationException {
        if (!ready() || !option.selected(prefs) || !inited.getBoolean(null))
            throw new IllegalStateException();
        List<?> list=(List<?>)back.get(group.get(null));
        if (list.isEmpty() || !"default".equals(list.get(0)) || DirectorPhotos.occupied(list))
            throw new IllegalStateException();
        Object dataKey=key.get(null);
        if (dataKey==null) throw new IllegalStateException();
        String pref=(String)getter.invoke(instance.invoke(null),dataKey);
        // The SDK returns an empty set for an uninitialized map. Require both
        // product and policy keys before interpreting an absent older-project flag.
        Set<?> known = (Set<?>) keys.invoke(null);
        return new DirectorPhotos.Reading(tag(known, "com.oplus.director.filter.support"),
                tag(known, "com.oplus.director.filter.rus"), tag(known, "com.oplus.older.project"), pref);
    }
}
