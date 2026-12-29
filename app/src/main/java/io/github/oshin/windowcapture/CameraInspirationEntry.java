// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Log;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;
import io.github.oshin.x7ucamera.CameraModule;
import io.github.oshin.x7ucamera.CameraOption;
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
    private final CameraInspirationStatus inspiration = new CameraInspirationStatus();
    private volatile boolean logSessionReady;
    private volatile boolean logExpanded;
    private volatile boolean logSessionUnavailable;
    private final CameraLogSession logSession=new CameraLogSession();
    private volatile CameraFilterAdapter filterAdapter;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener=(p,key)->{
        if((key==null||Config.CAMERA_LOG.equals(key))&&!value(Config.CAMERA_LOG))logSession.clear();
    };
    private boolean value(String key){try{return prefs!=null&&prefs.getBoolean(key,false);}catch(Throwable ignored){return false;}}
    private boolean requested(){return value(CameraInspirationPolicy.KEY)||value(Config.CAMERA_LOG)||value(Config.CAMERA_FILTERS)||value(Config.CAMERA_X7U_ENHANCEMENTS)||additionalRequested()||Config.CAMERA_PHOTO_KEYS.stream().anyMatch(this::value);}
    private boolean additionalRequested() {
        for (CameraOption option : CameraOption.values())
            if (!option.bundled() && value(option.key())) return true;
        return false;
    }
    private Boolean inspirationRequested() {
        try { return prefs == null ? null : prefs.getBoolean(CameraInspirationPolicy.KEY, false); }
        catch (RuntimeException | LinkageError unreadable) { return null; }
    }
    private boolean logEnabled(){return runtime.ready()&&value(Config.CAMERA_LOG);}
    @Override public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam p){processName=p.getProcessName();}
    @Override public void onPackageLoaded(XposedModuleInterface.PackageLoadedParam p){install(p.getPackageName(),p.getDefaultClassLoader());}
    @Override public void onPackageReady(XposedModuleInterface.PackageReadyParam p){install(p.getPackageName(),p.getClassLoader());}
    private synchronized void install(String pkg,ClassLoader loader){
        if(installed||!CameraInspirationPolicy.HOST.equals(pkg)||!CameraInspirationPolicy.HOST.equals(processName))return;
        runtime.arm(this,this::requested,this::reportCameraStatus);
        if(!runtime.checkHost())return;
        try {
            prefs=getRemotePreferences(Config.PREFS);
            prefs.registerOnSharedPreferenceChangeListener(listener);
        } catch (RuntimeException | LinkageError error) {
            runtime.failed("无法读取相机设置，保留原生菜单");
            return;
        }
        installed=true;
        inspiration.start(Boolean.TRUE.equals(inspirationRequested()));
        try {
            filterAdapter=new CameraFilterAdapter(this,value(Config.CAMERA_FILTERS));
            filterAdapter.install(loader);
            runtime.path();
        } catch (Exception | LinkageError error) {
            log(Log.WARN,"ColorOSEnhance-Filters","Filter adapter unavailable; retaining native filters",error);
        }

        // Only inspiration and Log share this table. Neither controls filters or capture sessions.
        boolean registryReady=false;
        try {
            installRegistry(loader);
            registryReady=true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            log(Log.WARN,"ColorOSEnhance-Camera","Camera feature table unavailable",error);
        }
        if (registryReady) {
            if (inspiration.startup()) try {
                installInspiration(loader);
                inspiration.installed();
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                inspiration.fail();
                log(Log.WARN, "ColorOSEnhance-Camera", "Inspiration adapter unavailable", error);
            }
            if (value(Config.CAMERA_LOG)) try {
                installVideoFormatSettings(loader);
                logSessionReady=true;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                log(Log.WARN,"ColorOSEnhance-Camera","Log storage unavailable; keeping native formats",error);
            }
        }
        logSessionUnavailable=value(Config.CAMERA_LOG)&&!logSessionReady;
        runtime.loaded();
        log(Log.INFO,"ColorOSEnhance-Camera","Camera menus checked: inspiration="+inspiration.enabled()+" Log="+logSessionReady);
    }

    private void installRegistry(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> configure=Class.forName("com.oplus.ocs.camera.configure.CameraConfigure",false,loader);
        Class<?> table=Class.forName("com.oplus.ocs.camera.configure.ProtobufFeatureConfig$FeatureTable",false,loader);
        Method registry=InterfaceProbe.method(configure.getDeclaredMethod("initFeatureTable",table),true,void.class);
        table.getMethod("toBuilder");
        table.getMethod("getCameraFeatureTable");
        table.getMethod("getStrPoolList");
        hook(registry).intercept(chain->{
            Object original=chain.getArg(0),patched=original;
            CameraInspirationRegistryPatch.Result registration = null;
            if (runtime.ready() && inspiration.enabled()) try {
                registration = CameraInspirationRegistryPatch.apply(original, loader);
                patched = registration.table();
                inspiration.preparing(registration);
            } catch (Exception | LinkageError error) {
                inspiration.fail();
                log(Log.WARN, "ColorOSEnhance-Camera", "Inspiration registry unavailable", error);
            }
            boolean applyLog = logSessionReady && logEnabled();
            boolean logAdded = false;
            if (applyLog) try {
                Object next=CameraLogRegistryPatch.apply(patched,loader);
                logAdded = next != patched;
                patched = next;
            }catch(Exception|LinkageError error){
                applyLog = false;
                logSessionUnavailable=true;
                log(Log.WARN,"ColorOSEnhance-Camera","Log registry unavailable; preserving native rows",error);
            }
            Object result;
            try {
                result = patched == original ? chain.proceed() : chain.proceed(new Object[]{patched});
            } catch (Throwable hostFailure) {
                if (registration != null) inspiration.fail();
                if (applyLog) logSessionUnavailable = true;
                throw hostFailure;
            }
            if (applyLog) {
                logExpanded |= logAdded;
                logSessionUnavailable = false;
                runtime.hit();
            }
            if (registration != null) {
                inspiration.accepted(registration);
                if (registration.usable()) runtime.hit();
            }
            return result;
        });runtime.path();
    }

    private void installInspiration(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> config=Class.forName("com.oplus.camera.configure.CameraConfig",false,loader);
        var api=CameraProfile.findInspiration(config,layout -> Class.forName(
                layout.pick("com.oplus.ocs.camera.consumer.apsAdapter.adapter.ApsUtils",
                        "com.oplus.ocs.camera.appinterface.adapter.CameraUnitUtils"),false,loader));
        // The per-key table and the camera's capability cache live for the whole process.
        // Do not attach half of the feature after a live settings change.
        var storage = CameraProfile.findStorage(loader);
        Object session = storage.buffer().newInstance("x7u-inspiration");
        XposedInterface.Hooker inspirationGate = chain -> {
            if (runtime.ready() && inspiration.answer(chain.getArg(0))) {
                runtime.hit();
                return "1";
            }
            return chain.proceed();
        };
        var hooks = new ArrayList<XposedInterface.HookHandle>();
        try {
            deoptimize(storage.lookup());
            hooks.add(hook(storage.lookup()).intercept(chain -> {
                if (inspiration.isolated() && chain.getArg(0) instanceof Uri uri
                        && CameraInspirationPolicy.ownsSetting(uri.getFragment(), uri.getScheme(),
                        uri.getAuthority(), uri.getPath())) return session;
                return chain.proceed();
            }));
            hooks.add(hook(api.config()).intercept(inspirationGate));
            hooks.add(hook(api.vendor()).intercept(inspirationGate));
        } catch (RuntimeException | LinkageError error) {
            hooks.forEach(XposedInterface.HookHandle::unhook);
            throw error;
        }
        for (var ignored : hooks) runtime.path();
        CameraInspirationViews.observe(this, loader, inspiration);
    }

    private void installVideoFormatSettings(ClassLoader loader) throws ReflectiveOperationException {
        var repository = CameraProfile.findRepository(loader);
        Method read = repository.read();
        Method write = repository.write();
        Method clear = repository.clear();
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
        JSONObject desired = new JSONObject();
        SharedPreferences current = prefs;
        Boolean master = CameraOption.masterForStatus(current);
        Boolean anyRequested = master;
        for (CameraOption option : CameraOption.values()) {
            Boolean request = option.requestedForStatus(current, master);
            desired.put(option.id(), request != null ? request : JSONObject.NULL);
            if (!option.bundled()) anyRequested = CameraOptionStatus.combine(anyRequested, request);
        }
        report.put("camera", inspiration.report(inspirationRequested())
                .put("nativeOptionState", new JSONObject(CameraModule.originalOptions()))
                .put("x7uAnyRequested", anyRequested == null ? JSONObject.NULL : anyRequested)
                .put("x7uStartupRequested", CameraModule.requestedAtStartup())
                .put("x7uOptions", new JSONObject(CameraModule.requestedOptions()))
                .put("x7uDesired", desired)
                .put("x7uFeatures", new JSONObject(CameraModule.features()))
                .put("logEnabled", logEnabled()).put("logExpanded", logExpanded)
                .put("logSessionUnavailable", logSessionUnavailable)
                .put("filtersRequested", value(Config.CAMERA_FILTERS))
                .put("filters", filterAdapter == null ? JSONObject.NULL : filterAdapter.diagnostics())
                .put("photoFeatures", photos)
                .put("x7uRequested", master != null ? master : JSONObject.NULL)
                .put("x7uStartup", CameraModule.startupState())
                .put("x7uLutMonitorInstalled", CameraModule.lutMonitorInstalled())
                .put("x7uGpu", CameraModule.gpuState()));
    }
}
