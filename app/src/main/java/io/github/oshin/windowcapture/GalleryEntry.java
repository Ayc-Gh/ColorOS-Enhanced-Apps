// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import android.content.SharedPreferences;
import android.util.Log;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;

/** Restore the editor entry, preserving Gallery's own service, consent and save flow. */
public final class GalleryEntry extends XposedModule {
    private final AdapterRuntime runtime=new AdapterRuntime(GalleryPolicy.HOST);
    private volatile SharedPreferences prefs;
    private String processName;
    private boolean installed;
    private volatile Boolean nativeSupport;
    private volatile boolean expanded;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener=(p,key)->{if(key==null||GalleryPolicy.KEY.equals(key))expanded=false;};
    private boolean requested(){try{return prefs!=null&&prefs.getBoolean(GalleryPolicy.KEY,false);}catch(Throwable ignored){return false;}}
    private boolean enabled(){return runtime.ready()&&requested();}
    @Override public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param){processName=param.getProcessName();}
    @Override public void onPackageLoaded(XposedModuleInterface.PackageLoadedParam param){install(param.getPackageName(),param.getDefaultClassLoader());}
    @Override public void onPackageReady(XposedModuleInterface.PackageReadyParam param){install(param.getPackageName(),param.getClassLoader());}
    private synchronized void install(String pkg,ClassLoader loader){
        if(installed||!GalleryPolicy.HOST.equals(pkg)||!GalleryPolicy.HOST.equals(processName))return;
        runtime.arm(this,this::requested,data->{
            var gallery=new org.json.JSONObject().put("enabled",enabled()).put("expanded",enabled()&&expanded);
            if(nativeSupport!=null)gallery.put("nativeSupport",nativeSupport.booleanValue());
            data.put("gallery",gallery);
        });
        if(!runtime.checkHost())return;
        if(runtime.verifiedHostVersion()>=GalleryPolicy.EDITOR_17_24_84){
            installEditorMenu(loader,runtime.verifiedHostVersion()>=17031014);
            return;
        }
        Method getter,delegate,support,menu;
        try{
            Class<?> config=Class.forName("com.oplus.aiunit.vision.qab",false,loader);
            getter=config.getDeclaredMethod("b",String.class,boolean.class,boolean.class);
            delegate=config.getDeclaredMethod("c",int.class,String.class,boolean.class);
            support=Class.forName("com.oplus.aiunit.vision.sd2",false,loader).getDeclaredMethod("b");
            menu=Class.forName("com.oplus.gallery.photoeditor.editingvvm.menu.MenuVM",false,loader).getDeclaredMethod("u",List.class);
            if(getter.getReturnType()!=boolean.class||!Modifier.isStatic(getter.getModifiers())||
                    delegate.getReturnType()!=boolean.class||support.getReturnType()!=boolean.class||menu.getReturnType()!=void.class)
                throw new NoSuchMethodException("Unexpected Gallery interface");
        }catch(ReflectiveOperationException error){runtime.failed("相册适配接口不可用，已保留原生行为");log(Log.WARN,"ColorOSEnhance-Gallery","Gallery interface resolution failed",error);return;}
        installed=true;
        try{
            prefs=getRemotePreferences(Config.PREFS);
            prefs.registerOnSharedPreferenceChangeListener(listener);
            hook(getter).intercept(chain->{
                Object value=chain.proceed();
                String key=(String)chain.getArg(0);
                if(!GalleryPolicy.FEATURE.equals(key))return value;
                nativeSupport=Boolean.TRUE.equals(value);
                if(GalleryPolicy.unlock(enabled(),key,Boolean.TRUE.equals(value))){expanded=true;runtime.hit();return true;}
                return value;
            });
            runtime.path();
            // Compiled callers must read the same narrowly scoped gate.
            for(Method caller:new Method[]{delegate,support,menu}){deoptimize(caller);runtime.path();}
            runtime.loaded();
            log(Log.INFO,"ColorOSEnhance-Gallery","Installed v"+BuildConfig.VERSION_NAME+"; native retouch service and saving retained");
        }catch(Throwable error){prefs=null;runtime.failed("相册适配接口不可用，已保留原生行为");log(Log.ERROR,"ColorOSEnhance-Gallery","Gallery adapter unavailable",error);}
    }

    private void installEditorMenu(ClassLoader loader,boolean modern){
        Method flag,menu;
        try{
            Class<?> config=Class.forName(modern?"com.oplus.aiunit.vision.g8e":"com.oplus.aiunit.vision.exb",false,loader);
            flag=config.getDeclaredMethod("c",int.class,String.class,boolean.class);
            Class<?> editor=Class.forName(modern?"com.oplus.aiunit.vision.f7x"
                    :"com.oplus.gallery.photoeditor.editingvvm.menu.MenuVM",false,loader);
            menu=editor.getDeclaredMethod(modern?"u":"t",List.class);
            if(flag.getReturnType()!=boolean.class||!Modifier.isStatic(flag.getModifiers())
                    ||menu.getReturnType()!=void.class||Modifier.isStatic(menu.getModifiers())
                    ||Modifier.isAbstract(menu.getModifiers())) throw new NoSuchMethodException("Unexpected editor interface");
        }catch(ReflectiveOperationException | LinkageError | SecurityException error){
            runtime.failed("相册编辑菜单接口不匹配，保留原生行为");
            log(Log.WARN,"ColorOSEnhance-Gallery","Editor method lookup failed",error);
            return;
        }
        installed=true;
        try{
            prefs=getRemotePreferences(Config.PREFS);
            prefs.registerOnSharedPreferenceChangeListener(listener);
            // The same lookup also appears in Settings. Restrict this adapter to the
            // synchronous editor menu computation, including reentrant calls.
            ThreadLocal<Boolean> inMenu=new ThreadLocal<>();
            deoptimize(menu);
            hook(menu).intercept(chain->{
                Boolean old=inMenu.get();
                inMenu.set(Boolean.TRUE);
                try{return chain.proceed();}
                finally{if(old==null)inMenu.remove();else inMenu.set(old);}
            });
            runtime.path();
            hook(flag).intercept(chain->{
                Object value=chain.proceed();
                if(!GalleryPolicy.FEATURE.equals(chain.getArg(1)))return value;
                boolean menuActive=Boolean.TRUE.equals(inMenu.get());
                if(!menuActive)return value;
                boolean nativeValue=Boolean.TRUE.equals(value);
                nativeSupport=nativeValue;
                if(!GalleryPolicy.menuOverride(menuActive,enabled(),(String)chain.getArg(1),nativeValue))return value;
                expanded=true;runtime.hit();return true;
            });
            runtime.path();
            runtime.loaded();
            log(Log.INFO,"ColorOSEnhance-Gallery","Installed Gallery "+runtime.hostVersionName()+" editor menu adapter");
        }catch(Throwable error){
            prefs=null;
            runtime.failed("相册编辑菜单适配不可用，保留原生行为");
            log(Log.ERROR,"ColorOSEnhance-Gallery","Editor menu adapter unavailable",error);
        }
    }
}
