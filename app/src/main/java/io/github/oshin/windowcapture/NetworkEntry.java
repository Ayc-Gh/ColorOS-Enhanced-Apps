// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.util.Log;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

/** UI-only adapter for TrafficMonitor 17.3.5. Native policy writes are untouched. */
public final class NetworkEntry extends XposedModule {
    private final AtomicBoolean installed=new AtomicBoolean();
    private final NetworkPolicy.ScreenScope screen=new NetworkPolicy.ScreenScope();
    private volatile SharedPreferences prefs;
    private String processName;
    private int registered;
    private volatile int expanded;
    private final AdapterRuntime runtime=new AdapterRuntime(NetworkPolicy.HOST);
    private boolean requested(){try{return prefs!=null&&prefs.getBoolean(NetworkPolicy.KEY,false);}catch(Throwable ignored){return false;}}
    private boolean enabled(){return runtime.ready()&&requested();}
    private final SharedPreferences.OnSharedPreferenceChangeListener listener=(p,k)->{if(k==null||NetworkPolicy.KEY.equals(k))expanded=0;};
    @Override public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param){processName=param.getProcessName();}
    @Override public void onPackageReady(XposedModuleInterface.PackageReadyParam param){
        if(!NetworkPolicy.HOST.equals(param.getPackageName())||!NetworkPolicy.HOST.equals(processName)||!installed.compareAndSet(false,true))return;
        runtime.arm(this,this::requested,data->data.put("network",new org.json.JSONObject().put("enabled",enabled()).put("expanded",expanded).put("nativePolicy",true)));
        if(!runtime.checkHost())return;
        try{
            SharedPreferences config=getRemotePreferences(Config.PREFS);
            ClassLoader loader=param.getClassLoader();
            Class<?> details=Class.forName("com.oplus.trafficmonitor.view.datausagelist.appdatausage.OplusAppDataUsage",false,loader);
            Class<?> model=Class.forName("com.oplus.trafficmonitor.model.NetworkControlDataModel",false,loader);
            Method dataApp=trafficMonitorClassifier(loader);
            Class<?> common=Class.forName("G3.k",false,loader);
            // Validate the two obfuscated methods against this ROM's constant data.
            boolean ota=false,gms=false;
            for(java.lang.reflect.Field field:common.getDeclaredFields())if(java.lang.reflect.Modifier.isStatic(field.getModifiers())&&(field.getType()==String[].class||java.util.List.class.isAssignableFrom(field.getType()))){
                field.setAccessible(true);Object value=field.get(null);
                if(value instanceof java.util.List<?> list&&list.equals(java.util.List.of("com.oplus.ota")))ota=true;
                if(value instanceof String[] names&&java.util.Arrays.equals(names,new String[]{"com.google.android.gms","com.google.android.gsf","com.android.vending"}))gms=true;
            }
            if(!ota||!gms)throw new IllegalStateException("Unrecognized TrafficMonitor adapter");
            wrap(details.getDeclaredMethod("onCreate",Bundle.class),true);
            wrap(details.getDeclaredMethod("g0",int.class),true);
            for(Method m:model.getDeclaredMethods()){
                Class<?>[] p=m.getParameterTypes();
                if(java.util.Map.class.isAssignableFrom(m.getReturnType())&&(p.length==7||p.length==8)&&p[0]==android.content.pm.PackageInfo.class&&p[1]==Context.class&&p[2]==PackageManager.class)wrap(m,true);
            }
            if(registered!=4)throw new IllegalStateException("Incomplete TrafficMonitor callers");
            // The list builder and its two row binders also ask T/U outside the per-app model calls.
            Class<?> adapter=Class.forName("com.oplus.trafficmonitor.view.networkcontrol.a",false,loader);
            Class<?> holder=Class.forName(adapter.getName()+"$b",false,loader);
            wrap(model.getDeclaredMethod("w",Context.class,Class.forName("g5.A",false,loader),Class.forName("N4.c",false,loader)),false);
            wrap(adapter.getDeclaredMethod("n",holder,int.class),false);
            wrap(adapter.getDeclaredMethod("t",holder,int.class),false);
            hook(dataApp).intercept(chain->{
                Object nativeValue=chain.proceed();if(Boolean.TRUE.equals(nativeValue)||!screen.dataApps()||!enabled())return nativeValue;
                Context context=(Context)chain.getArg(0);int uid=(Integer)chain.getArg(1);
                if(context==null||!NetworkPolicy.eligible(true,uid,true))return nativeValue;
                try {
                    PackageManager manager=context.getPackageManager();
                    String[] packages=manager.getPackagesForUid(uid);
                    if(packages!=null)for(String pkg:packages){
                        if(manager.checkPermission("android.permission.INTERNET",pkg)!=PackageManager.PERMISSION_GRANTED)continue;
                        expanded=1;runtime.hit();return true;
                    }
                } catch(RuntimeException error) {
                    // Preserve the stock classification if package metadata becomes unavailable.
                }
                return nativeValue;
            });
            for(String name:new String[]{"T","U"}){
                Method method=common.getDeclaredMethod(name,String.class);
                if(method.getReturnType()!=boolean.class)throw new IllegalStateException("Unexpected option classifier");
                hook(method).intercept(chain->screen.options()&&enabled()?false:chain.proceed());
            }
            // No device-policy lists, INTERNET checks, UID identities or firewall setters are replaced.
            for(Method method:adapter.getDeclaredMethods())deoptimize(method);
            for(Method method:common.getDeclaredMethods())if(method.getName().equals("V")||method.getName().equals("W"))deoptimize(method);
            config.registerOnSharedPreferenceChangeListener(listener);
            prefs=config;
            runtime.loaded();
            log(Log.INFO,"ColorOSEnhance-Network","Installed v"+BuildConfig.VERSION_NAME+"; native networking policies retained");
        }catch(Throwable error){runtime.failed("联网选项接口不完整，已保留原生行为");prefs=null;log(Log.ERROR,"ColorOSEnhance-Network","Adapter unavailable; keep native behavior",error);}
    }
    // This is the Settings utility bundled in TrafficMonitor's APK. Despite its
    // package prefix, it is not the Android SDK class or part of the boot API.
    @android.annotation.SuppressLint("PrivateApi")
    private static Method trafficMonitorClassifier(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> utils=Class.forName("com.android.settings.datausage.DataUsageUtils",false,loader);
        Method method=utils.getDeclaredMethod("isDataApp",Context.class,int.class);
        if(method.getReturnType()!=boolean.class || java.lang.reflect.Modifier.isAbstract(method.getModifiers()))
            throw new NoSuchMethodException("Unexpected TrafficMonitor classifier");
        return method;
    }

    private void wrap(Method method,boolean classifiesApps){
        method.setAccessible(true);deoptimize(method);
        hook(method).intercept(chain->screen.during(classifiesApps,chain::proceed));
        registered++;runtime.path();
    }
}
