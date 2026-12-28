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
    private final GalleryReverseAdapter reverse = new GalleryReverseAdapter();
    private final GalleryLensAdapter lens = new GalleryLensAdapter();
    private final GalleryFrameAdapter frame = new GalleryFrameAdapter();
    private volatile SharedPreferences prefs;
    private String processName;
    private boolean installed;
    private volatile Boolean nativeSupport;
    private volatile boolean expanded;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener=(p,key)->{
        if (key == null || GalleryPolicy.KEY.equals(key)) expanded = false;
        if (key == null || GalleryReversePolicy.KEY.equals(key)) reverse.refresh(p);
        if (key == null || GalleryLensPolicy.KEY.equals(key)) lens.refresh(p);
        if (key == null || GalleryFramePolicy.KEY.equals(key)) frame.refresh(p);
    };
    private boolean requested(){try{return prefs!=null&&prefs.getBoolean(GalleryPolicy.KEY,false);}catch(Throwable ignored){return false;}}
    private boolean enabled(){return runtime.ready()&&requested();}
    @Override public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param){processName=param.getProcessName();}
    @Override public void onPackageLoaded(XposedModuleInterface.PackageLoadedParam param){install(param.getPackageName(),param.getDefaultClassLoader());}
    @Override public void onPackageReady(XposedModuleInterface.PackageReadyParam param){
        String pkg = param.getPackageName();
        ClassLoader loader = param.getClassLoader();
        install(pkg, loader);
        // Probe the viewer and watermark page independently of the retouch menu.
        if (!param.isFirstPackage() || !GalleryPolicy.HOST.equals(pkg)
                || !pkg.equals(processName) || !runtime.checkHost()) return;
        SharedPreferences settings = prefs;
        try {
            if (settings == null) {
                settings = getRemotePreferences(Config.PREFS);
                settings.registerOnSharedPreferenceChangeListener(listener);
            }
        } catch (RuntimeException | LinkageError | io.github.libxposed.api.error.XposedFrameworkError error) {
            lens.unsupported(null);
            frame.unsupported(null);
            return;
        }
        try {
            lens.install(this, pkg, processName, loader, settings);
        } catch (RuntimeException | LinkageError | io.github.libxposed.api.error.XposedFrameworkError error) {
            lens.unsupported(settings);
        }
        try {
            frame.install(this, pkg, processName, loader, settings);
        } catch (RuntimeException | LinkageError | io.github.libxposed.api.error.XposedFrameworkError error) {
            frame.unsupported(settings);
        }
    }
    private synchronized void install(String pkg,ClassLoader loader){
        if(installed||!GalleryPolicy.HOST.equals(pkg)||!GalleryPolicy.HOST.equals(processName))return;
        runtime.arm(this, () -> requested() || reverse.requested() || lens.requested() || frame.requested(), data -> {
            var gallery=new org.json.JSONObject().put("enabled",enabled()).put("expanded",enabled()&&expanded);
            if(nativeSupport!=null)gallery.put("nativeSupport",nativeSupport.booleanValue());
            gallery.put("reverse", reverse.status());
            gallery.put("lens", lens.status());
            gallery.put("frame", frame.status());
            data.put("gallery",gallery);
        });
        if(!runtime.checkHost())return;
        EditorApi api;
        try {
            api=InterfaceProbe.unique(Menu.values(), layout -> resolveEditor(loader,layout));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            runtime.failed("无法唯一匹配相册编辑菜单接口，已保留原生行为");
            log(Log.WARN,"ColorOSEnhance-Gallery","Editor method lookup failed",error);
            return;
        }
        if (api.delegate()==null) {
            installEditorMenu(api.flag(),api.menu(),loader);
            return;
        }
        Method getter=api.flag(),delegate=api.delegate(),support=api.support(),menu=api.menu();
        installed=true;
        try{
            prefs=getRemotePreferences(Config.PREFS);
            prefs.registerOnSharedPreferenceChangeListener(listener);
            reverse.unsupportedLayout(prefs);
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

    private enum Menu { GETTER, MENU_VM, EDITOR }
    private record EditorApi(Method flag,Method menu,Method delegate,Method support) {}

    private static EditorApi resolveEditor(ClassLoader loader, Menu layout) throws ReflectiveOperationException {
        String configName=switch(layout) {
            case GETTER -> "qab";
            case MENU_VM -> "exb";
            case EDITOR -> "g8e";
        };
        Class<?> config=Class.forName("com.oplus.aiunit.vision."+configName,false,loader);
        Class<?> editor=Class.forName(layout==Menu.EDITOR?"com.oplus.aiunit.vision.f7x"
                :"com.oplus.gallery.photoeditor.editingvvm.menu.MenuVM",false,loader);
        Method menu=InterfaceProbe.method(editor.getDeclaredMethod(layout==Menu.MENU_VM?"t":"u",List.class),false,void.class);
        Method flag=InterfaceProbe.method(config.getDeclaredMethod("c",int.class,String.class,boolean.class),true,boolean.class);
        if (layout!=Menu.GETTER) return new EditorApi(flag,menu,null,null);
        Method getter=InterfaceProbe.method(config.getDeclaredMethod("b",String.class,boolean.class,boolean.class),true,boolean.class);
        Method support=Class.forName("com.oplus.aiunit.vision.sd2",false,loader).getDeclaredMethod("b");
        if (support.getReturnType()!=boolean.class || Modifier.isAbstract(support.getModifiers()))
            throw new NoSuchMethodException("Unexpected Gallery capability");
        return new EditorApi(getter,menu,flag,support);
    }

    private void installEditorMenu(Method flag,Method menu,ClassLoader loader){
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
                Object value=reverse.flag(chain);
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
            reverse.install(this, GalleryPolicy.HOST, processName, loader, flag, prefs);
            log(Log.INFO,"ColorOSEnhance-Gallery","Installed Gallery editor menu adapter");
        }catch(Throwable error){
            prefs=null;
            reverse.unsupportedLayout(null);
            runtime.failed("相册编辑菜单适配不可用，保留原生行为");
            log(Log.ERROR,"ColorOSEnhance-Gallery","Editor menu adapter unavailable",error);
        }
    }
}
