// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Log;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;
import io.github.oshin.x7ucamera.CameraModule;
import java.lang.reflect.Method;
import java.util.ArrayList;
import org.json.JSONException;
import org.json.JSONObject;

/** Restores the native inspiration entry after validating the camera configuration path. */
public final class CameraInspirationEntry extends XposedModule {
    private final AdapterRuntime runtime=new AdapterRuntime(CameraInspirationPolicy.HOST);
    private volatile SharedPreferences prefs;
    private String processName;
    private boolean installed;
    private volatile boolean expanded;
    private volatile boolean logExpanded;
    private volatile boolean logSessionUnavailable;
    private final CameraLogSession logSession=new CameraLogSession();
    private volatile CameraFilterAdapter filterAdapter;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener=(p,key)->{
        if(key==null||CameraInspirationPolicy.KEY.equals(key))expanded=false;
        if((key==null||Config.CAMERA_LOG.equals(key))&&!value(Config.CAMERA_LOG))logSession.clear();
    };
    private boolean value(String key){try{return prefs!=null&&prefs.getBoolean(key,false);}catch(Throwable ignored){return false;}}
    private boolean requested(){return value(CameraInspirationPolicy.KEY)||value(Config.CAMERA_LOG)||value(Config.CAMERA_FILTERS)||value(Config.CAMERA_X7U_ENHANCEMENTS)||Config.CAMERA_PHOTO_KEYS.stream().anyMatch(this::value);}
    private boolean enabled(){return runtime.ready()&&value(CameraInspirationPolicy.KEY);}
    private boolean logEnabled(){return runtime.ready()&&value(Config.CAMERA_LOG);}
    @Override public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam p){processName=p.getProcessName();}
    @Override public void onPackageLoaded(XposedModuleInterface.PackageLoadedParam p){install(p.getPackageName(),p.getDefaultClassLoader());}
    @Override public void onPackageReady(XposedModuleInterface.PackageReadyParam p){install(p.getPackageName(),p.getClassLoader());}
    private synchronized void install(String pkg,ClassLoader loader){
        if(installed||!CameraInspirationPolicy.HOST.equals(pkg)||!CameraInspirationPolicy.HOST.equals(processName))return;
        runtime.arm(this,this::requested,this::reportCameraStatus);
        if(!runtime.checkHost())return;
        try{
            Class<?> config=Class.forName("com.oplus.camera.configure.CameraConfig",false,loader);
            Class<?> configure=Class.forName("com.oplus.ocs.camera.configure.CameraConfigure",false,loader);
            Class<?> table=Class.forName("com.oplus.ocs.camera.configure.ProtobufFeatureConfig$FeatureTable",false,loader);
            CameraProfile profile=CameraProfile.named(runtime.hostVersionName());
            if(profile==null){
                // Only lightweight menu features may probe a later 7.006 patch.
                var candidate=config.getDeclaredMethod("y",String.class,boolean.class);
                if(candidate.getReturnType()!=String.class)throw new NoSuchMethodException("Camera config");
                profile=CameraProfile.CURRENT;
            }
            Class<?> aps=Class.forName(profile.pick("com.oplus.ocs.camera.consumer.apsAdapter.adapter.ApsUtils",
                    "com.oplus.ocs.camera.appinterface.adapter.CameraUnitUtils"),false,loader);
            Method gate=config.getDeclaredMethod(profile.pick("w","y"),String.class,boolean.class);
            Method vendor=aps.getDeclaredMethod("getVendorTagConfig",String.class);
            Method registry=configure.getDeclaredMethod("initFeatureTable",table);
            if(gate.getReturnType()!=String.class || vendor.getReturnType()!=String.class
                    || registry.getReturnType()!=void.class || !java.lang.reflect.Modifier.isStatic(gate.getModifiers())
                    || !java.lang.reflect.Modifier.isStatic(vendor.getModifiers())
                    || !java.lang.reflect.Modifier.isStatic(registry.getModifiers()))
                throw new NoSuchMethodException("Camera configuration signature changed");
            installed=true;
            prefs=getRemotePreferences(Config.PREFS);prefs.registerOnSharedPreferenceChangeListener(listener);
            try{filterAdapter=new CameraFilterAdapter(this,value(Config.CAMERA_FILTERS));filterAdapter.install(loader);}
            catch(Throwable error){log(Log.WARN,"ColorOSEnhance-Filters","Filter adapter unavailable; retaining native filters",error);}
            boolean logSessionReady=false;
            if(value(Config.CAMERA_LOG))try{
                installVideoFormatSettings(loader,profile);
                logSessionReady=true;
            }catch(ReflectiveOperationException|RuntimeException|LinkageError error){
                logSessionUnavailable=true;
                log(Log.WARN,"ColorOSEnhance-Camera","Log data repository unavailable; keeping native formats",error);
            }
            XposedInterface.Hooker inspirationGate=chain->{
                Object key=chain.getArg(0);
                if(enabled()&&"com.oplus.feature.aicomposition.inspiration.support".equals(key)){
                    expanded=true;
                    runtime.hit();
                    return "1";
                }
                if(enabled()&&"com.oplus.feature.aicomposition.realscene.support".equals(key))return "0";
                return chain.proceed();
            };
            hook(gate).intercept(inspirationGate);runtime.path();
            hook(vendor).intercept(inspirationGate);runtime.path();
            boolean canRegisterLog=logSessionReady;
            hook(registry).intercept(chain->{
                Object original=chain.getArg(0),patched=original;
                if(enabled())try{
                    patched=CameraInspirationRegistryPatch.apply(original,loader);
                    expanded|=patched!=original;
                    runtime.hit();
                }catch(Exception|LinkageError error){
                    log(Log.WARN,"ColorOSEnhance-Camera","Inspiration registry unavailable; preserving native rows",error);
                }
                if(canRegisterLog&&logEnabled())try{
                    Object next=CameraLogRegistryPatch.apply(patched,loader);
                    logExpanded|=next!=patched;
                    logSessionUnavailable=false;
                    patched=next;
                    runtime.hit();
                }catch(Exception|LinkageError error){
                    logSessionUnavailable=true;
                    log(Log.WARN,"ColorOSEnhance-Camera","Log registry unavailable; preserving native rows",error);
                }
                return patched==original?chain.proceed():chain.proceed(new Object[]{patched});
            });runtime.path();
            runtime.loaded();log(Log.INFO,"ColorOSEnhance-Camera","Cloud recommendation and native Log registry adapter loaded");
        }catch(Throwable error){runtime.failed("相机灵感推荐接口不可用，已保留原生行为");log(Log.ERROR,"ColorOSEnhance-Camera","Camera inspiration adapter unavailable",error);}
    }

    private void installVideoFormatSettings(ClassLoader loader, CameraProfile profile) throws ReflectiveOperationException {
        Class<?> repository = Class.forName(profile.pick("xa.e","bb.d"), false, loader);
        Method read = repository.getDeclaredMethod("a", Uri.class, Class.class, Object.class);
        Method write = repository.getDeclaredMethod("d", Uri.class, Class.class, Object.class, boolean.class);
        Method clear = repository.getDeclaredMethod("c", Uri.class);
        var hooks = new ArrayList<XposedInterface.HookHandle>();
        try {
            hooks.add(hook(read).intercept(chain -> {
                Object stored = chain.proceed();
                if (logExpanded && chain.getArg(0) instanceof Uri uri && CameraLogSession.targets(uri.getFragment())) {
                    return logSession.read(uri.toString(), uri.getFragment(), stored, logEnabled());
                }
                return stored;
            }));
            hooks.add(hook(write).intercept(chain -> {
                if (!(chain.getArg(0) instanceof Uri uri) || !CameraLogSession.targets(uri.getFragment())) {
                    return chain.proceed();
                }
                // Select the original or isolated backing store before writing the native value.
                if (!CameraModule.prepareVideoFormatStorage(uri)) return null;
                if (!logExpanded) return chain.proceed();
                Object[] arguments = chain.getArgs().toArray();
                arguments[2] = logSession.write(uri.toString(), uri.getFragment(), arguments[2], logEnabled());
                return chain.proceed(arguments);
            }));
            hooks.add(hook(clear).intercept(chain -> {
                if (!(chain.getArg(0) instanceof Uri uri) || !CameraLogSession.targets(uri.getFragment())) {
                    return chain.proceed();
                }
                if (!CameraModule.prepareVideoFormatStorage(uri)) return null;
                Object result = chain.proceed();
                logSession.forget(uri.toString());
                return result;
            }));
        } catch (RuntimeException | LinkageError error) {
            hooks.forEach(XposedInterface.HookHandle::unhook);
            throw error;
        }
        for (var ignored : hooks) runtime.path();
        log(Log.INFO, "ColorOSEnhance-Camera", "Shared camera video format settings installed");
    }

    private void reportCameraStatus(JSONObject report) throws JSONException {
        var photos = new JSONObject();
        for (String key : Config.CAMERA_PHOTO_KEYS) {
            photos.put(key, new JSONObject().put("requested", value(key))
                    .put("loaded", CameraPhotoFeatures.loaded(key))
                    .put("unavailable", CameraPhotoFeatures.unavailable(key))
                    .put("supersededBy", CameraPhotoFeatures.supersededBy(key)));
        }
        report.put("camera", new JSONObject()
                .put("enabled", enabled()).put("expanded", enabled() && expanded)
                .put("logEnabled", logEnabled()).put("logExpanded", logExpanded)
                .put("logSessionUnavailable", logSessionUnavailable)
                .put("filtersRequested", value(Config.CAMERA_FILTERS))
                .put("filters", filterAdapter == null ? JSONObject.NULL : filterAdapter.diagnostics())
                .put("photoFeatures", photos)
                .put("x7uRequested", value(Config.CAMERA_X7U_ENHANCEMENTS))
                .put("x7uStartup", CameraModule.startupState())
                .put("x7uLutMonitorInstalled", CameraModule.lutMonitorInstalled())
                .put("x7uGpu", CameraModule.gpuState()));
    }
}
