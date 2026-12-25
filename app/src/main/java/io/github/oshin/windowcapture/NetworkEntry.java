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

/** UI-only adapters for TrafficMonitor. Native policy writes are untouched. */
public final class NetworkEntry extends XposedModule {
    private final AtomicBoolean installed=new AtomicBoolean();
    private final NetworkPolicy.ScreenScope screen=new NetworkPolicy.ScreenScope();
    private volatile SharedPreferences prefs;
    private String processName;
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
            NetworkApi api=InterfaceProbe.unique(new Boolean[]{true,false}, indexed -> resolve(loader,indexed));
            boolean indexed=api.indexed();
            Class<?> adapter=api.adapter(),common=api.common();
            Method dataApp=api.dataApp();
            var classifiers=api.classifiers();
            var options=api.options();
            var flags=api.flags();
            for(Method method:classifiers)wrap(method,true);
            for(Method method:options)wrap(method,false);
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
            for(Method method:flags){
                hook(method).intercept(chain->screen.options()&&enabled()?false:chain.proceed());
            }
            // No device-policy lists, INTERNET checks, UID identities or firewall setters are replaced.
            if(!indexed)for(Method method:adapter.getDeclaredMethods())deoptimize(method);
            var indirect=indexed?java.util.Set.of("G","H"):java.util.Set.of("V","W");
            for(Method method:common.getDeclaredMethods())if(indirect.contains(method.getName()))deoptimize(method);
            config.registerOnSharedPreferenceChangeListener(listener);
            prefs=config;
            runtime.loaded();
            log(Log.INFO,"ColorOSEnhance-Network","Installed v"+BuildConfig.VERSION_NAME+"; native networking policies retained");
        }catch(Throwable error){runtime.failed("联网选项接口不完整，已保留原生行为");prefs=null;log(Log.ERROR,"ColorOSEnhance-Network","Adapter unavailable; keep native behavior",error);}
    }
    private record NetworkApi(boolean indexed, Class<?> adapter, Class<?> common, Method dataApp,
                              java.util.List<Method> classifiers, java.util.List<Method> options,
                              java.util.List<Method> flags) {}

    private static NetworkApi resolve(ClassLoader loader,boolean indexed) throws ReflectiveOperationException {
        Class<?> details=Class.forName("com.oplus.trafficmonitor.view.datausagelist.appdatausage.OplusAppDataUsage",false,loader);
        Class<?> model=Class.forName(indexed?"com.oplus.trafficmonitor.model.b":
                "com.oplus.trafficmonitor.model.NetworkControlDataModel",false,loader);
        Method dataApp=trafficMonitorClassifier(loader);
        Class<?> common=Class.forName(indexed?"cq":"G3.k",false,loader);
        var classifiers=new java.util.ArrayList<Method>();
        var options=new java.util.ArrayList<Method>();
        var flags=new java.util.ArrayList<Method>();
        classifiers.add(require(details.getDeclaredMethod("onCreate",Bundle.class),void.class,false));
        Class<?> adapter;
        if(indexed){
            // 17.7.1 inlines the old g0() check into onCreate(). Only these UI
            // callers read the OTA and GMS flags for a row or its detail page.
            Class<?>[] params={android.content.pm.PackageInfo.class,Context.class,PackageManager.class,
                    int.class,Integer.class,boolean.class,boolean.class};
            classifiers.add(require(model.getDeclaredMethod("l",params),java.util.HashMap.class,false));
            Class<?>[] withIndex=java.util.Arrays.copyOf(params,8);
            withIndex[7]=int.class;
            classifiers.add(require(model.getDeclaredMethod("m",withIndex),java.util.HashMap.class,false));
            options.add(NetworkPolicy.optionsQuery(model,Context.class,Class.forName("du",false,loader)));
            adapter=Class.forName("c21",false,loader);
            options.add(require(adapter.getDeclaredMethod("onBindViewHolder",
                    Class.forName("androidx.recyclerview.widget.q",false,loader),int.class),void.class,false));
            options.add(require(adapter.getDeclaredMethod("b",adapter,int.class,
                    Class.forName("b21",false,loader),String.class),void.class,true));
        }else{
            classifiers.add(details.getDeclaredMethod("g0",int.class));
            for(Method m:model.getDeclaredMethods()){
                Class<?>[] p=m.getParameterTypes();
                if(java.util.Map.class.isAssignableFrom(m.getReturnType())&&(p.length==7||p.length==8)
                        &&p[0]==android.content.pm.PackageInfo.class&&p[1]==Context.class&&p[2]==PackageManager.class)
                    classifiers.add(m);
            }
            if(classifiers.size()!=4)throw new NoSuchMethodException("Incomplete TrafficMonitor callers");
            adapter=Class.forName("com.oplus.trafficmonitor.view.networkcontrol.a",false,loader);
            Class<?> holder=Class.forName(adapter.getName()+"$b",false,loader);
            options.add(model.getDeclaredMethod("w",Context.class,Class.forName("g5.A",false,loader),Class.forName("N4.c",false,loader)));
            options.add(adapter.getDeclaredMethod("n",holder,int.class));
            options.add(adapter.getDeclaredMethod("t",holder,int.class));
        }
        for(String name:indexed?new String[]{"E","F"}:new String[]{"T","U"})
            flags.add(require(common.getDeclaredMethod(name,String.class),boolean.class,true));
        // Validate the two obfuscated methods against this ROM's constant data.
        boolean ota=false,gms=false;
        for(java.lang.reflect.Field field:common.getDeclaredFields())if(java.lang.reflect.Modifier.isStatic(field.getModifiers())&&(field.getType()==String[].class||java.util.List.class.isAssignableFrom(field.getType()))){
            field.setAccessible(true);Object value=field.get(null);
            if(value instanceof java.util.List<?> list&&list.equals(java.util.List.of("com.oplus.ota")))ota=true;
            if(value instanceof String[] names&&java.util.Arrays.equals(names,new String[]{"com.google.android.gms","com.google.android.gsf","com.android.vending"}))gms=true;
        }
        if(!ota||!gms)throw new NoSuchMethodException("Unrecognized TrafficMonitor adapter");
        return new NetworkApi(indexed,adapter,common,dataApp,classifiers,options,flags);
    }

    // This is the Settings utility bundled in TrafficMonitor's APK. Despite its
    // package prefix, it is not the Android SDK class or part of the boot API.
    @android.annotation.SuppressLint("PrivateApi")
    private static Method trafficMonitorClassifier(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> utils=Class.forName("com.android.settings.datausage.DataUsageUtils",false,loader);
        Method method=utils.getDeclaredMethod("isDataApp",Context.class,int.class);
        return require(method,boolean.class,true);
    }

    private static Method require(Method method,Class<?> result,boolean isStatic)throws NoSuchMethodException{
        int flags=method.getModifiers();
        if(method.getReturnType()!=result || java.lang.reflect.Modifier.isAbstract(flags)
                || java.lang.reflect.Modifier.isStatic(flags)!=isStatic)
            throw new NoSuchMethodException("Unexpected TrafficMonitor signature: "+method.getName());
        return method;
    }

    private void wrap(Method method,boolean classifiesApps){
        method.setAccessible(true);deoptimize(method);
        hook(method).intercept(chain->screen.during(classifiesApps,chain::proceed));
        runtime.path();
    }
}
