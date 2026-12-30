// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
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
    private volatile AirGesturePolicy.MenuCache menuCache;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener=(p,k)->{
        if (k!=null && !Config.AIR_GESTURE.equals(k)) return;
        var cache=menuCache;
        if (cache==null || !runtime.ready()) return;
        // Serialize with the OEM menu's onCreate. Do not open, recreate or stop a page.
        new Handler(Looper.getMainLooper()).post(()->{
            if (menuCache!=cache) return;
            try {
                cache.invalidate();
            } catch (ReflectiveOperationException|LinkageError|RuntimeException error) {
                menuCache=null;
                log(Log.WARN,TAG,"Gesture menu cache unavailable; keep native caching",error);
            }
        });
    };
    private boolean enabled(){return runtime.ready()&&requested();}
    @Override public void onPackageReady(XposedModuleInterface.PackageReadyParam param) {
        if(!AirGesturePolicy.PACKAGE.equals(param.getPackageName())||!installed.compareAndSet(false,true))return;
        runtime.arm(this,data->{
            Boolean sample=HostConfiguration.readSwitch(prefs,Config.AIR_GESTURE);
            if(!HostConfiguration.reportSwitch(data,sample))return;
            Boolean initial=initialSetting.get();
            boolean current=sample;
            data.put("gesture",new org.json.JSONObject().put("enabled",current)
                    .put("menuMayBeCached",initial!=null && initial!=current).put("nativeEngine",true));
        });
        if(!runtime.checkHost())return;
        try {
            prefs=getRemotePreferences(Config.PREFS);prefs.registerOnSharedPreferenceChangeListener(listener);
            ClassLoader loader=param.getClassLoader();
            Class<?> manager=Class.forName("com.oplus.content.OplusFeatureConfigManager",false,loader);
            Method feature=manager.getDeclaredMethod("hasFeature",String.class);
            InterfaceProbe.method(feature,false,boolean.class);
            hook(feature).intercept(chain->{
                Object nativeValue=chain.proceed();
                String name=(String)chain.getArg(0);
                boolean current=enabled();
                boolean expose=AirGesturePolicy.expose(current,param.getPackageName(),name);
                if(menuCache!=null && runtime.ready() && AirGesturePolicy.MENU.equals(name))
                    initialSetting.set(current); // mb.f.d queried the feature again.
                else if(initialSetting.get()==null&&runtime.ready()&&AirGesturePolicy.expose(true,param.getPackageName(),name))
                    initialSetting.compareAndSet(null,current);
                if(name!=null&&name.startsWith("oplus.software.aon_")&&reported.size()<32&&reported.add(name+":"+expose))
                    log(Log.INFO,TAG,"feature="+name+" native="+nativeValue+" expose="+expose);
                if(expose)runtime.hit();return expose?Boolean.TRUE:nativeValue;
            });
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

    // Identify the settings helper by its three static queries.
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
                // Optional cache refresh only. Keep the existing feature hook on other layouts.
                try {
                    if (staticGate(settings.getDeclaredMethod("g",android.content.Context.class)))
                        menuCache=new AirGesturePolicy.MenuCache(settings);
                } catch (ReflectiveOperationException unavailable) {
                    log(Log.WARN,TAG,"Unknown gesture menu cache layout; keep native caching",unavailable);
                }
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
