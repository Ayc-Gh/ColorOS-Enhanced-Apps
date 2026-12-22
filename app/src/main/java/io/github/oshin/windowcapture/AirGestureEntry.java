// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import android.content.SharedPreferences;
import android.util.Log;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;
import java.lang.reflect.Method;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** This entry deliberately never installs anything in com.aiunit.aon. */
public final class AirGestureEntry extends XposedModule {
    private static final String TAG="ColorOSEnhance-Gesture";
    private final AtomicBoolean installed=new AtomicBoolean();
    private final Set<String> reported=ConcurrentHashMap.newKeySet();
    private SharedPreferences prefs;
    private final AdapterRuntime runtime=new AdapterRuntime(AirGesturePolicy.PACKAGE);
    private boolean requested(){try{return prefs!=null&&prefs.getBoolean(Config.AIR_GESTURE,false);}catch(Throwable ignored){return false;}}
    private final AtomicReference<Boolean> initialSetting=new AtomicReference<>();
    private final SharedPreferences.OnSharedPreferenceChangeListener listener=(p,k)->{};
    private boolean enabled(){return runtime.ready()&&requested();}
    @Override public void onPackageReady(XposedModuleInterface.PackageReadyParam param) {
        if(!AirGesturePolicy.PACKAGE.equals(param.getPackageName())||!installed.compareAndSet(false,true))return;
        runtime.arm(this,this::requested,data->{
            Boolean initial=initialSetting.get();
            boolean current=enabled();
            data.put("gesture",new org.json.JSONObject().put("enabled",current)
                    .put("menuMayBeCached",initial!=null && initial!=current).put("nativeEngine",true));
        });
        if(!runtime.checkHost())return;
        try {
            prefs=getRemotePreferences(Config.PREFS);prefs.registerOnSharedPreferenceChangeListener(listener);
            ClassLoader loader=param.getClassLoader();
            Class<?> manager=Class.forName("com.oplus.content.OplusFeatureConfigManager",false,loader);
            Method feature=manager.getDeclaredMethod("hasFeature",String.class);
            if(feature.getReturnType()!=boolean.class)throw new NoSuchMethodException("Unexpected feature signature");
            hook(feature).intercept(chain->{
                Object nativeValue=chain.proceed();
                String name=(String)chain.getArg(0);
                boolean current=enabled();
                boolean expose=AirGesturePolicy.expose(current,param.getPackageName(),name);
                if(initialSetting.get()==null&&runtime.ready()&&AirGesturePolicy.expose(true,param.getPackageName(),name))
                    initialSetting.compareAndSet(null,current);
                if(name!=null&&name.startsWith("oplus.software.aon_")&&reported.size()<32&&reported.add(name+":"+expose))
                    log(Log.INFO,TAG,"feature="+name+" native="+nativeValue+" expose="+expose);
                if(expose)runtime.hit();return expose?Boolean.TRUE:nativeValue;
            });
            // Cached UI decisions are recomputed by restarting only the OEM components.
            // Deoptimize the verified call sites; do not replace their native implementation.
            try {
                Class<?> util=Class.forName("com.oplus.gesture.util.GestureUtil",false,loader);
                deoptimizeGate(util.getDeclaredMethod("hasfeature",String.class));
                deoptimizeGate(util.getDeclaredMethod("isSupportAonSpaceGesture"));
            } catch(ReflectiveOperationException|LinkageError|RuntimeException error){
                log(Log.WARN,TAG,"Optional GestureUtil callers unavailable",error);
            }
            try {
                deoptimizeSettings(loader);
            } catch(ReflectiveOperationException|LinkageError|RuntimeException error){
                log(Log.WARN,TAG,"Optional gesture settings callers unavailable",error);
            }
            runtime.path();runtime.loaded();
            log(Log.INFO,TAG,"Installed UI feature hook v"+BuildConfig.VERSION_NAME+" enabled="+enabled()+"; AONService unchanged");
        } catch(Throwable t){runtime.failed("手势入口校验失败，已保留原生识别与设置");log(Log.ERROR,TAG,"Gesture controls unavailable; keep native behavior",t);}
    }

    // Both APKs report 8600. Identify the settings helper by its three static queries.
    private void deoptimizeSettings(ClassLoader loader) throws ReflectiveOperationException {
        try {
            Class<?> settings=Class.forName("mb.f",false,loader);
            Method side=settings.getDeclaredMethod("c");
            Method menu=settings.getDeclaredMethod("d",android.content.Context.class);
            Method press=settings.getDeclaredMethod("e");
            if (staticGate(side) && staticGate(menu) && staticGate(press)) {
                deoptimizeGate(side);
                deoptimizeGate(menu);
                deoptimizeGate(press);
                return;
            }
        } catch(ClassNotFoundException|NoSuchMethodException legacy){
            // The original APK uses a different helper.
        }
        Class<?> original=Class.forName("lb.i",false,loader);
        for(Method method:original.getDeclaredMethods())if(staticGate(method))deoptimizeGate(method);
    }
    private static boolean staticGate(Method m){
        return m.getReturnType()==boolean.class && java.lang.reflect.Modifier.isStatic(m.getModifiers());
    }
    private void deoptimizeGate(Method method){
        if(staticGate(method))deoptimize(method);
    }
}
