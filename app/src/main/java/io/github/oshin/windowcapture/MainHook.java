// SPDX-License-Identifier: AGPL-3.0-or-later
// Behavior independently adapted to PHY110 from the installed ColorOS implementation.
package io.github.oshin.windowcapture;

import android.app.ActivityOptions;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;
import io.github.libxposed.api.XposedInterface;

public final class MainHook extends XposedModule {
    private static final String TAG="WindowCapture", WM="com.android.server.wm.";
    private final AtomicBoolean installed=new AtomicBoolean();
    private final AtomicBoolean configRetryQueued=new AtomicBoolean();
    private volatile SharedPreferences prefs;
    private final WindowConfigConnection configConnection=new WindowConfigConnection();
    private final WindowListScope listScope=new WindowListScope();
    private final WindowSplitScope splitScope=new WindowSplitScope();
    private ClassLoader loader;
    private int hooks;
    private final Set<String> reported=ConcurrentHashMap.newKeySet();
    private final CaptionVisibilityTracker<View> hiddenViews=new CaptionVisibilityTracker<>(View.VISIBLE,View.INVISIBLE);
    private final WindowParkedTasks parked=new WindowParkedTasks();
    private final EdgeCountPolicy edgeCountPolicy=new EdgeCountPolicy();
    private final ThreadLocal<Integer> minimizing=ThreadLocal.withInitial(()->0);
    private final ThreadLocal<ArrayDeque<LaunchContext>> launchContext=ThreadLocal.withInitial(ArrayDeque::new);
    private record SoundCaller(String packageName,int targetUid){}
    private final ThreadLocal<SoundCaller> soundCaller=new ThreadLocal<>();
    private String registeringFeature="Window.Framework";
    private final java.util.concurrent.atomic.AtomicInteger pendingLaunchChecks=new java.util.concurrent.atomic.AtomicInteger();
    private record LaunchContext(Object controller,Object target,Object source,Object task,Object existingTask,
                                 Context context,Object edge,LaunchPolicy.Kind kind) {}
    private final SharedPreferences.OnSharedPreferenceChangeListener listener=(p,k)->{
        WindowDiagnostics.configurationChanged(k);
        if(k==null||Config.HIDE_BOTTOM.equals(k)||Config.HIDE_TOP.equals(k))restoreViews();
        // Restore parked task surfaces before returning to the normal exit path.
        if((k==null||Config.FOREGROUND.equals(k))&&!bool(Config.FOREGROUND)) {
            new Handler(Looper.getMainLooper()).post(()->{
                if(bool(Config.FOREGROUND))return;
                for(var entry:parked.snapshot()) restoreTask(entry);
            });
        }
    };
    @Override public void onSystemServerStarting(XposedModuleInterface.SystemServerStartingParam param) {
        if(!installed.compareAndSet(false,true))return;
        loader=param.getClassLoader();
        boolean supported=CompatibilityPolicy.rom(android.os.Build.MODEL,android.os.Build.VERSION.SDK_INT,android.os.Build.DISPLAY);WindowDiagnostics.compatibility(supported);
        installFeature("Window.Status",()->installDiagnostics(supported));
        if(supported){
            Looper main=Looper.getMainLooper();
            connectWindowConfig(main==null?null:new Handler(main));
        }
    }
    private void connectWindowConfig(Handler retryHandler) {
        try {
            configConnection.connect(()->{
                SharedPreferences value=getRemotePreferences(Config.PREFS);
                value.getAll();
                value.registerOnSharedPreferenceChangeListener(listener);
                prefs=value;
            },this::installWindowFeatures);
        } catch(Throwable error) {
            log(Log.WARN,TAG,"Window framework initialization incomplete",error);
            if(prefs==null && retryHandler!=null && configRetryQueued.compareAndSet(false,true))
                retryHandler.postDelayed(()->{
                    configRetryQueued.set(false);
                    connectWindowConfig(retryHandler);
                },configConnection.retryDelayMs());
        }
    }
    private void installWindowFeatures() {
        installFeature("Window.Capture",this::installCapture);installFeature("Window.Layout",this::installWindows);
        installFeature("Window.AppList",this::installAppList);
        new WindowAppearanceHooks(this,loader,prefs).install();
        installFeature("Window.Split",this::installSplit);installFeature("Window.Launch",this::installLaunch);
        installFeature("Window.Caption",this::installCaption);installFeature("Window.Edge",this::installEdge);
        installFeature("Sound.Startup",this::installSoundStartup);
        log(Log.INFO,TAG,"Installed "+hooks+" hooks; version="+BuildConfig.VERSION_NAME+" code="+BuildConfig.VERSION_CODE
                +" device="+android.os.Build.MODEL+" API="+android.os.Build.VERSION.SDK_INT);
    }
    private Class<?> cls(String name){try{return Class.forName(name,false,loader);}catch(Throwable t){return null;}}
    private interface Installer { XposedInterface.Hooker create(Method m); }
    private void installFeature(String feature,Runnable installer){registeringFeature=feature;try{installer.run();}catch(Throwable error){WindowDiagnostics.fail(feature);log(Log.WARN,TAG,"Feature disabled after incomplete installation: "+feature,error);}finally{WindowDiagnostics.seal(feature);}}
    private void hook(String className,String name,java.util.function.Predicate<Method> shape,Installer factory) {
        String feature=registeringFeature,path=className+"#"+name;
        final Method[] methods;
        try {
            methods=Class.forName(className,false,loader).getDeclaredMethods();
        } catch(ClassNotFoundException absent) {
            WindowDiagnostics.unavailable(feature,path,FeatureReadiness.Issue.CLASS_ABSENT);
            return;
        } catch(LinkageError | RuntimeException lookup) {
            WindowDiagnostics.unavailable(feature,path,FeatureReadiness.Issue.LOOKUP_FAILED);
            return;
        }
        int found=0;
        boolean matched=false;
        for(Method m:methods)if(m.getName().equals(name)&&shape.test(m)) {
            matched=true;
            try {m.setAccessible(true);XposedInterface.Hooker delegate=factory.create(m);hook(m).intercept(chain->{if(!WindowDiagnostics.ready(feature))return chain.proceed();WindowDiagnostics.trigger(feature);return delegate.intercept(chain);});hooks++;found++;WindowDiagnostics.register(feature,path,true);info("hook "+m);}
            catch(Throwable t){log(Log.WARN,TAG,"Hook failed "+m,t);}
        }
        if(found==0){
            WindowDiagnostics.unavailable(feature,path, matched
                    ? FeatureReadiness.Issue.REGISTRATION_FAILED : FeatureReadiness.Issue.SIGNATURE_MISMATCH);
            info("Unavailable: "+path);
        }
    }
    private void hook(String c,String n,Installer f){hook(c,n,m->true,f);}
    private boolean bool(String k){
        try{
            if(prefs==null || !prefs.getBoolean(k,false))return false;
            return !Config.CAPTURE.equals(k) || !WindowDiagnostics.captureStopped();
        }catch(Throwable t){return false;}
    }
    private int number(String k){try{return prefs.getInt(k,-1);}catch(Throwable t){return -1;}}
    private float ratio(){try{return prefs.getFloat(Config.RATIO,-1f);}catch(Throwable t){return -1f;}}
    private int count(){int n=number(Config.COUNT);return n>=1?Math.min(n,Config.MAX_COUNT):-1;}
    private void info(String s){if(bool(Config.LOG))log(Log.INFO,TAG,s);}
    private void hit(String key){
        if(!bool(Config.LOG)||!reported.add(key))return;
        String event="Applied: "+key;
        log(Log.INFO,TAG,event);
        // Some framework builds omit per-module messages from their log viewer.
        // Mirror only first-use feature names, without caller or task identifiers.
        Log.i(TAG,event);
    }
    private void installSoundStartup(){
        String manager="com.android.server.am.OplusAppStartupManager";
        Class<?> owner=cls(manager);
        if(owner==null)throw new IllegalStateException("Startup manager unavailable");
        final Class<?> strategy;
        try{strategy=owner.getDeclaredField("mOplusStartupStrategy").getType();}
        catch(ReflectiveOperationException error){throw new IllegalStateException(error);}
        hook(manager,"isAllowStartFromProvider",m->m.getReturnType()==boolean.class&&Arrays.equals(
                Arrays.stream(m.getParameterTypes()).map(Class::getName).toArray(String[]::new),
                new String[]{"com.android.server.am.ProcessRecord","com.android.server.am.ContentProviderRecord","android.content.pm.ApplicationInfo","java.lang.String","int"}),m->chain->{
            SoundCaller previous=soundCaller.get(),current=null;
            if(bool(SoundPolicy.KEY)){
                Object process=chain.getArg(0),record=chain.getArg(1),value=chain.getArg(2);
                Object name=Reflect.field(record,"name");
                if(value instanceof ApplicationInfo info&&name instanceof android.content.ComponentName component&&SoundStartupPolicy.APP.equals(component.getPackageName())){
                    String caller=(String)chain.getArg(3);
                    if(SoundStartupPolicy.caller(true,(Integer)chain.getArg(4),Reflect.integer(process,"uid",-1),
                            (String)Reflect.field(process,"processName"),caller,info.packageName,component.getClassName(),info.uid,
                            (info.flags&(ApplicationInfo.FLAG_STOPPED|ApplicationInfo.FLAG_SUSPENDED))!=0))current=new SoundCaller(caller,info.uid);
                }
            }
            if(current==null)soundCaller.remove();else soundCaller.set(current);
            try{return chain.proceed();}finally{if(previous==null)soundCaller.remove();else soundCaller.set(previous);}
        });
        // Override only the final association list decision. The native provider
        // path still applies thermal, force-stop, suspension and enterprise checks.
        hook(strategy.getName(),"isAllowAssociateByList",m->m.getReturnType()==boolean.class&&Arrays.equals(
                m.getParameterTypes(),new Class<?>[]{int.class,String.class,String.class,String.class,String.class,String.class,int.class,int.class,int.class,int.class,int.class}),m->chain->{
            Object nativeValue=chain.proceed();SoundCaller caller=soundCaller.get();
            if(Boolean.FALSE.equals(nativeValue)&&caller!=null&&SoundStartupPolicy.association(bool(SoundPolicy.KEY),
                    (Integer)chain.getArg(0),(String)chain.getArg(1),(String)chain.getArg(2),(String)chain.getArg(3),
                    (String)chain.getArg(5),(Integer)chain.getArg(8),(Integer)chain.getArg(10),caller.packageName(),caller.targetUid())){
                hit("sound provider association");return true;
            }
            return nativeValue;
        });
        for(Method method:owner.getDeclaredMethods())if(Set.of("shouldPreventStartProvider","isAllowStartFromProvider").contains(method.getName()))deoptimize(method);
        for(Method method:strategy.getDeclaredMethods())if(method.getName().equals("isAllowAssociateByList"))deoptimize(method);
    }
    private void flag(String c,String n,String key,boolean value) {
        hook(c,n,m->m.getReturnType()==boolean.class,m->chain->{if(!bool(key))return chain.proceed();hit(n);return value;});
    }
    private void installCapture() {
        // The live hook dump confirms WindowState#isSecureLocked().
        hook(WM+"WindowState","isSecureLocked",m->m.getReturnType()==boolean.class
                &&m.getParameterCount()==0&&!java.lang.reflect.Modifier.isStatic(m.getModifiers()),m->chain->{
            if(!bool(Config.CAPTURE))return chain.proceed();
            hit("isSecureLocked");return false;
        });
        // OEM capture clients also inspect LayoutParams directly. Work on a private copy,
        // preserving all other window attributes and the caller's FLAG_SECURE request.
        for(String name:List.of("addWindow","relayoutWindow"))hook(WM+"WindowManagerService",name,m->{
            Class<?>[] args=m.getParameterTypes();
            return m.getReturnType()==int.class && !java.lang.reflect.Modifier.isStatic(m.getModifiers())
                    && args.length>=3 && args[0].getName().equals(WM+"Session")
                    && args[1].getName().equals("android.view.IWindow")
                    && args[2]==WindowManager.LayoutParams.class
                    && Arrays.stream(args).filter(t->t==WindowManager.LayoutParams.class).count()==1;
        },m->chain->{
            if(!bool(Config.CAPTURE))return chain.proceed();
            Object[] args=chain.getArgs().toArray();boolean changed=false;
            for(int i=0;i<args.length;i++)if(args[i] instanceof WindowManager.LayoutParams p&&(p.flags&WindowManager.LayoutParams.FLAG_SECURE)!=0) {
                WindowManager.LayoutParams copy=new WindowManager.LayoutParams();copy.copyFrom(p);
                copy.flags&=~WindowManager.LayoutParams.FLAG_SECURE;args[i]=copy;changed=true;
            }
            if(changed){hit("strip FLAG_SECURE on "+name);return chain.proceed(args);}
            return chain.proceed();
        });
        for(String[] entry:new String[][]{{"WindowSurfaceController","setSecure"},{"WindowState","setSecureLocked"},{"Task","setSecure"}})
            hook(WM+entry[0],entry[1],m->m.getParameterCount()==1&&m.getParameterTypes()[0]==boolean.class
                    &&m.getReturnType()==void.class&&!java.lang.reflect.Modifier.isStatic(m.getModifiers()),m->chain->{
                if(!bool(Config.CAPTURE))return chain.proceed();
                hit(entry[0]+"."+entry[1]);return chain.proceed(new Object[]{false});
            });
        // Defeat boot-image inlining at real callers instead of depending on debug builds.
        for(String c:List.of("WindowStateAnimator","WindowManagerService","WindowSurfaceController","TaskSnapshotController"))deopt(WM+c,
                "createSurfaceLocked","relayoutWindow","setSecure","createTaskSnapshot","isScreenCaptureAllowed");
    }
    private void hook(WindowQuery query, Installer installer) {
        hook(query.owner,query.method,query::matches,installer);
    }
    private void installAppList() {
        // PHY110 funnels all six support overloads through this one native decision.
        hook(WindowQuery.SUPPORT,m->chain->listScope.support(bool(Config.UNLOCK),
                (String)chain.getArg(0),(String)chain.getArg(1),(Integer)chain.getArg(2),chain::proceed));
        hook(WindowQuery.ZOOM_ENABLED,m->chain->{
            Object result=chain.proceed();
            listScope.observeSwitch(result);
            return result;
        });
        hook(WindowQuery.APP_LIST,m->chain->listScope.check((String)chain.getArg(0),
                (String)chain.getArg(1),chain::proceed,()->{
                    WindowDiagnostics.listApplied();
                    hit("flexible app list");
                }));
        // Keep the native switch read observable even when ART inlines short getters.
        deopt(WindowQuery.APP_LIST.owner,WindowQuery.APP_LIST.method);
        deopt(WindowQuery.SUPPORT.owner,WindowQuery.SUPPORT.method);
    }
    private void installWindows() {
        String u=WM+"FlexibleWindowUtils", f=WM+"FlexibleWindowManagerService";
        for(String n:List.of("isUnSupportCallerFlexibleWindow","isInMultiWindowFlexibleBlackList","isFlexibleTaskInPSBlackList"))flag(u,n,Config.UNLOCK,false);
        hook(u,"getUnSupportRatiosInFlexibleTask",m->m.getReturnType()==String.class,m->chain->{if(!bool(Config.UNLOCK))return chain.proceed();return "";});
        for(String n:List.of("isSupportMultiMode"))hook(u,n,m->m.getReturnType()==boolean.class,m->chain->{
            if(bool(Config.MULTI)&&flexibleCaller()){hit(n);return true;}return chain.proceed();
        });
        hook(WM+"FlexibleTaskInfo","getRatio",m->m.getReturnType()==float.class&&m.getParameterCount()==0,m->chain->{
            float v=ratio();if(!Float.isFinite(v)||v<0.25f||v>3f)return chain.proceed();hit("custom ratio");return v;
        });
        hook(f,"getMaxWinNum",m->Arrays.equals(m.getParameterTypes(),new Class<?>[]{int.class})&&m.getReturnType()==int.class,m->chain->{
            int n=count();if(n<1||((Integer)chain.getArg(0))!=1)return chain.proceed();hit("count "+n);return n;
        });
        hook(f,"getTasksNumber",m->m.getParameterCount()==0&&m.getReturnType()==int.class,m->chain->{Object r=chain.proceed();int n=count();return n<1?r:Math.max((Integer)r,n+3);});
        for(String n:List.of("getMaxWinNum","getMaxFlexibleTaskNum"))hook(u,n,m->m.getParameterCount()==0&&m.getReturnType()==int.class,m->chain->{
            int c=count();if(c<1)return chain.proceed();hit("panorama "+n+"="+c);return n.equals("getMaxFlexibleTaskNum")?c:Math.max((Integer)chain.proceed(),c+3);
        });
        hook(WM+"OplusFlexibleTaskLayoutPolicy","avoidOverlappingAreas",m->m.getParameterCount()==5,m->chain->{
            Object result=chain.proceed();if(count()<2)return result;
            try {cascade(chain.getThisObject(),chain.getArgs());}catch(Throwable t){info("cascade skipped: "+t);}
            return result;
        });
        deopt(WM+"FlexibleTaskController","updateTaskMaxNumWhenFocusChangedInPanoramic","adjustOptionsForSmartMultiWindow","isSupportMultiMode");
    }
    private boolean flexibleCaller(){
        boolean flexible=false;StackTraceElement[] frames=Thread.currentThread().getStackTrace();
        for(int i=0;i<Math.min(frames.length,18);i++) {
            String c=frames[i].getClassName();
            if(c.equals(WM+"OplusSplitScreenManagerService")||c.equals(WM+"TaskExtImpl"))return false;
            if(c.equals(WM+"FlexibleWindowManagerService")||c.equals(WM+"FlexibleTaskController")||c.equals(WM+"PhoneCanvasTaskLayoutPolicy"))flexible=true;
        }return flexible;
    }
    private void cascade(Object owner,List<Object> a) {
        if(!(a.get(0) instanceof Rect r)||!(a.get(1) instanceof List<?> occupied)||!(a.get(3) instanceof Float scale)||!Float.isFinite(scale)||scale<=0)return;
        if(!(Reflect.field(owner,"mWindowBounds") instanceof Rect screen)||r.isEmpty())return;
        Rect status=(Rect)Reflect.field(owner,"mStatusBarFrame"),nav=(Rect)Reflect.field(owner,"mNaviBarFrame");
        Context context=(Context)Reflect.field(owner,"mContext");float density=context==null?android.content.res.Resources.getSystem().getDisplayMetrics().density:context.getResources().getDisplayMetrics().density;
        int gap=Math.max(1,Math.round(32*density)),min=Math.max(screen.top,status==null?screen.top:status.bottom),bottom=screen.bottom;
        if(nav!=null&&!nav.isEmpty()&&nav.width()>screen.width()/2&&nav.bottom>=screen.bottom)bottom=Math.min(bottom,nav.top);
        int max=bottom-Math.round(r.height()*scale),top=r.top;
        for(int attempt=0;attempt<=occupied.size()&&top<=max;attempt++) {
            int next=top;for(Object item:occupied)if(item instanceof Rect other&&r.left<other.right&&r.left+Math.round(r.width()*scale)>other.left&&Math.abs((long)other.top-top)<gap)next=Math.max(next,other.top+gap);
            if(next==top)break;top=next;
        }
        if(top>=min&&top<=max)r.offsetTo(r.left,top);
    }
    private void installSplit() {
        // Only change the nested size checks. Preserve the system's final policy result.
        for(WindowQuery query:List.of(WindowQuery.ACTIVITY,WindowQuery.TASK))
            hook(query,method->{
                if(query==WindowQuery.TASK)deoptTaskInfoWriter(method.getDeclaringClass());
                return chain->{
                    if(!bool(Config.SPLIT))return chain.proceed();
                    Object target=chain.getThisObject();
                    return splitScope.query(standardSplitTarget(target),target,chain.getArg(0),chain::proceed);
                };
            });
        // Each extension receives the result of supportsMultiWindowInDisplayArea.
        // Relax the resize input for the exact enclosing target, not the policy's return value.
        for(WindowQuery query:List.of(WindowQuery.ACTIVITY_SIZE,WindowQuery.TASK_SIZE))
            hook(query,m->chain->{
                Object target=chain.getArg(0);
                if(!splitScope.canRelax(target,chain.getArg(1))||!bool(Config.SPLIT)
                        ||!multiWindowSupported(target))return chain.proceed();
                hit(query==WindowQuery.TASK_SIZE?"split task size":"split activity size");
                return chain.proceed(new Object[]{target,true});
            });
        // This distinct OEM helper checks only the system task's resize capability.
        // Its caller separately rejects forbidden activities and privacy UI.
        hook(WindowQuery.SYSTEM_TASK_SIZE,m->chain->{
            Object result=chain.proceed();
            if(!bool(Config.SPLIT)||!Boolean.FALSE.equals(result))return result;
            Object task=chain.getArg(0);
            try {
                if(standard(task)&&multiWindowSupported(task)
                        &&standard(Reflect.call(task,"getTopNonFinishingActivity")))return true;
            } catch(RuntimeException ignored){/* Preserve the native result. */}
            return result;
        });
        deopt(WM+"ActivityRecord","supportsSplitScreenWindowingMode",WindowQuery.ACTIVITY.method);
        deopt(WM+"Task","supportsSplitScreenWindowingModeInDisplayArea",WindowQuery.TASK.method);
        installPhoneCanvasLayout();
    }
    // PHY110 can inline both Task queries into this writer. Use the class
    // already verified for the Task hook and leave its other overloads alone.
    private void deoptTaskInfoWriter(Class<?> task) {
        String path=task.getName()+"#fillTaskInfo";
        try {
            for(Method method:task.getDeclaredMethods())if(WindowQuery.isTaskInfoWriter(method)) {
                if(deoptimize(method))WindowDiagnostics.register(registeringFeature,path,true);
                else WindowDiagnostics.unavailable(registeringFeature,path,FeatureReadiness.Issue.REGISTRATION_FAILED);
                return;
            }
            WindowDiagnostics.unavailable(registeringFeature,path,FeatureReadiness.Issue.SIGNATURE_MISMATCH);
        } catch(LinkageError | RuntimeException lookup) {
            WindowDiagnostics.unavailable(registeringFeature,path,FeatureReadiness.Issue.LOOKUP_FAILED);
        }
    }
    // The vendor Canvas policy reads this exact integer on an ActivityInfo copy.
    // Public ActivityInfo has no resize-mode setter. Reject changed field layouts.
    @android.annotation.SuppressLint("DiscouragedPrivateApi")
    private static Field canvasResizeField() throws ReflectiveOperationException {
        Field field=ActivityInfo.class.getDeclaredField("resizeMode");
        int modifiers=field.getModifiers();
        if(field.getType()!=int.class || java.lang.reflect.Modifier.isStatic(modifiers)
                || java.lang.reflect.Modifier.isFinal(modifiers))
            throw new NoSuchFieldException("Unexpected resizeMode field");
        field.setAccessible(true);
        return field;
    }

    private void installPhoneCanvasLayout() {
        // This phone policy builds the Canvas layout bundle before the pair is attached. Other
        // window modes have separate calculators. Keep the manifest and TaskInfo untouched.
        final Field resizeMode;
        final int resizable;
        try {
            resizeMode=canvasResizeField();
            resizable=ActivityInfo.class.getField("RESIZE_MODE_RESIZEABLE").getInt(null);
            if(resizable<=0)throw new NoSuchFieldException("Unexpected resizable mode");
        } catch(ReflectiveOperationException | RuntimeException | LinkageError unavailable){
            WindowDiagnostics.register(registeringFeature,"android.content.pm.ActivityInfo#resizeMode",false);
            return;
        }
        String policy=WM+"PhoneCanvasTaskLayoutPolicy";
        Class<?> display=cls(WM+"DisplayContent");
        hook(policy,"calculateFlexibleWindowBounds",m->m.getReturnType()==Bundle.class&&Arrays.equals(m.getParameterTypes(),
                new Class<?>[]{int.class,Intent.class,int.class,display,ActivityInfo.class,boolean.class}),m->chain->{
            if(!bool(Config.SPLIT)||!(chain.getArg(1) instanceof Intent intent)||!(chain.getArg(4) instanceof ActivityInfo info))return chain.proceed();
            ActivityInfo copy=null;
            try {
                if(resizeMode.getInt(info)==0&&isCanvasStandardTask(chain.getThisObject(),chain.getArg(3),intent,info)) {
                    copy=new ActivityInfo(info);
                    resizeMode.setInt(copy,resizable);
                }
            } catch(ReflectiveOperationException|RuntimeException e){copy=null;}
            if(copy==null)return chain.proceed();
            // The native state check still handles snapshot editing, one-handed mode and vendor exclusions.
            Object[] args=chain.getArgs().toArray();args[4]=copy;
            hit("split phone Canvas layout");
            return chain.proceed(args);
        });
        deopt(WM+"FlexibleWindowManagerService","calculateFlexibleWindowBounds");
    }
    private static WindowSplitScope.CanvasActivity canvasActivity(ActivityInfo info) {
        return info==null||info.applicationInfo==null?null:
                new WindowSplitScope.CanvasActivity(info.packageName,info.name,info.applicationInfo.uid);
    }
    private boolean isCanvasStandardTask(Object policy,Object display,Intent intent,ActivityInfo info) {
        int displayId=Reflect.integer(display,"mDisplayId",-1);
        // Both the Canvas client and the service's per-app mirror intents tag split sizing with scenario 2.
        if(!WindowSplitScope.isPhoneCanvasRequest(displayId,intent.getIntExtra("androidx.activity.LaunchScenario",-1)))return false;
        WindowSplitScope.CanvasActivity target=canvasActivity(info);
        if(target==null||intent.hasCategory(Intent.CATEGORY_HOME)||intent.hasCategory(Intent.CATEGORY_SECONDARY_HOME))return false;
        int requestedId=intent.getIntExtra("androidx.activity.LaunchEmbeddedTaskId",-1);
        Object lock=Reflect.field(Reflect.field(policy,"mAtms"),"mGlobalLock");
        if(lock==null)return false;
        synchronized(lock) {
            java.util.function.Predicate<Object> matches=task->{
                int id=Reflect.integer(task,"mTaskId",-1);
                if(requestedId!=-1&&requestedId!=id)return false;
                Object top=Reflect.call(task,"getTopNonFinishingActivity");
                if(top==null||Reflect.call(top,"getTask")!=task||!(Reflect.field(top,"info") instanceof ActivityInfo actual))return false;
                Object type=Reflect.call(task,"getActivityType");
                return type instanceof Integer activityType&&WindowSplitScope.canvasTask(requestedId,id,activityType,target,canvasActivity(actual));
            };
            return Reflect.call(display,"getTask",matches)!=null;
        }
    }
    private boolean standard(Object task){Object type=Reflect.call(task,"getActivityType");return type instanceof Integer&&((Integer)type)==1;}
    private static boolean multiWindowSupported(Object target) {
        try {
            Object service=Reflect.field(target,"mAtmService");
            return Boolean.TRUE.equals(Reflect.field(service,"mSupportsMultiWindow"));
        } catch(RuntimeException | LinkageError unavailable){return false;}
    }
    private boolean standardSplitTarget(Object target){
        try{return standard(target);}
        catch(RuntimeException error){
            info("Keep native split task: "+error.getClass().getSimpleName());
            return false;
        }
    }
    private void deopt(String c,String...names){Class<?> type=cls(c);if(type==null)return;Set<String> set=new HashSet<>(Arrays.asList(names));for(Method m:type.getDeclaredMethods())if(set.contains(m.getName()))try{deoptimize(m);}catch(Throwable ignored){}}
    private void installLaunch() {
        String controller=WM+"FlexibleTaskController";
        hook(controller,"adjustOptionsForSmartMultiWindow",m->m.getParameterCount()==6,m->chain->{
            if(!bool(Config.JUMP)&&!bool(Config.NOTIFICATION)&&!bool(Config.LAUNCHER)&&!bool(Config.REMEMBER))return proceedNativeLaunch(chain);
            LaunchContext current;
            String targetPackage;
            try{
                Object owner=chain.getThisObject(),target=chain.getArg(0),source=chain.getArg(3),request=chain.getArg(5);
                Object task=source==null?Reflect.call(owner,"getLaunchFromTask",target,source,request):Reflect.call(source,"getTask");
                Object value=Reflect.field(owner,"mContext");Context context=value instanceof Context c?c:null;
                targetPackage=(String)Reflect.field(target,"packageName");
                String caller=launchCaller(owner,request,source),sourcePackage=(String)Reflect.field(source,"packageName");
                if(source==null&&targetPackage!=null&&targetPackage.equals(caller))sourcePackage=(String)Reflect.call(task,"getBasePackageName");
                Object edge=null;
                if(bool(Config.REMEMBER)&&targetPackage!=null){
                    Object handle=Reflect.call(cls(WM+"FloatHandleController"),"getInstance");
                    edge=Reflect.call(handle,"getFloatInfoByPkgAndUid",targetPackage,Reflect.integer(target,"mUserId",0));
                }
                boolean home=Integer.valueOf(2).equals(Reflect.call(task,"getActivityType"));
                LaunchPolicy.Kind kind=targetPackage!=null&&context!=null&&allowPackage(targetPackage,context)?
                        LaunchPolicy.choose(bool(Config.JUMP),bool(Config.NOTIFICATION),bool(Config.LAUNCHER),bool(Config.REMEMBER),
                            new LaunchPolicy.Origin(caller,home,standard(task),source!=null,LaunchPolicy.sameAppNavigation(targetPackage,sourcePackage,caller,home),edge!=null)):
                        LaunchPolicy.Kind.NATIVE;
                current=new LaunchContext(owner,target,source,task,chain.getArg(4),context,edge,kind);
            }catch(RuntimeException error){
                info("Keep native launch preflight: "+error.getClass().getSimpleName());
                return proceedNativeLaunch(chain);
            }
            LaunchPolicy.Kind kind=current.kind();
            ArrayDeque<LaunchContext> stack=launchContext.get();stack.push(current);
            try {
                Object result=chain.proceed();
                if(kind==LaunchPolicy.Kind.NATIVE)return result;
                ActivityOptions options=result instanceof ActivityOptions o?o:null;
                Object mode=Reflect.call(options,"getLaunchWindowingMode");
                if(!Integer.valueOf(100).equals(mode)){
                    // A SystemUI PendingIntent without a source task can return unspecified
                    // options. Preserve explicit modes and the native lock checks.
                    if(!LaunchPolicy.canRequestFloating(kind,mode))return result;
                    if(!mayRepairLaunch(current,targetPackage))return result;
                    if(options==null)options=ActivityOptions.makeBasic();
                    Reflect.call(options,"setLaunchWindowingMode",100);
                    if(!Integer.valueOf(100).equals(Reflect.call(options,"getLaunchWindowingMode")))return result;
                }
                Object extra=Reflect.call(options,"getExtraBundle");Bundle bundle=extra instanceof Bundle b?b:new Bundle();
                if(!(extra instanceof Bundle))Reflect.call(options,"setExtraBundle",bundle);
                bundle.putInt("androidx.activity.LaunchScenario",1);bundle.putBoolean("androidx.activity.HasCaption",true);
                boolean across=kind==LaunchPolicy.Kind.JUMP||kind==LaunchPolicy.Kind.NOTIFICATION;
                bundle.putBoolean("key_flexible_smart_across_task_jump",across);
                if(!across)bundle.putBoolean("key_flexible_smart_inner_task_jump",false);
                Reflect.call(Reflect.field(options,"mActivityOptionsExt"),"setZoomLaunchFlags",kind==LaunchPolicy.Kind.NOTIFICATION?5:24);
                if(kind==LaunchPolicy.Kind.REMEMBER)options=restoreEdgeOptions(current,options);
                hit(kind.name().toLowerCase(java.util.Locale.ROOT)+" floating");observeLaunch(current);
                return options;
            } finally {stack.pop();if(stack.isEmpty())launchContext.remove();}
        });
        hook(WM+"OplusSplitScreenAppReader","isSupportLightOpen",m->m.getReturnType()==boolean.class&&m.getParameterCount()==2,m->chain->{
            ArrayDeque<LaunchContext> stack=launchContext.get();
            if(stack.isEmpty()||!qualifiesLaunch(stack.peek()))return chain.proceed();
            // The argument is the SOURCE package (often the desktop), not the target.
            hit("light open target policy");return true;
        });
        hook(WM+"OplusSplitScreenAppReader","inInnerTaskJumpList",m->m.getReturnType()==boolean.class,m->chain->{ArrayDeque<LaunchContext> stack=launchContext.get();if(stack.isEmpty()||stack.peek().kind()!=LaunchPolicy.Kind.JUMP)return chain.proceed();return false;});
        hook(controller,"isFlexibleAcrossTaskJump",m->m.getReturnType()==boolean.class,m->chain->{
            Object result=chain.proceed();ArrayDeque<LaunchContext> stack=launchContext.get();
            if(!stack.isEmpty()&&qualifiesLaunch(stack.peek()))return true;return result;
        });
        hook(controller,"getReusableOptionsForFreeForm",m->m.getReturnType()==ActivityOptions.class&&m.getParameterCount()==7,m->chain->{
            Object target=chain.getArg(0),task=chain.getArg(3),owner=chain.getThisObject();int id=Reflect.integer(task,"mTaskId",-1);
            var parkedTask=parked.get(id);
            if(bool(Config.REMEMBER)&&parkedTask!=null&&parkedTask.task==task&&chain.getArg(2) instanceof ActivityOptions options){
                Object extra=Reflect.call(options,"getExtraBundle");
                if(extra instanceof Bundle bundle&&id==bundle.getInt("key_start_float_handle_view_task_id",-1)&&"coloros-enhance-reopen".equals(bundle.getString("key_start_float_handle_view_reason"))){
                    Object value=Reflect.field(owner,"mContext");String pkg=(String)Reflect.field(target,"packageName");
                    Object handle=Reflect.call(cls(WM+"FloatHandleController"),"getInstance"),edge=Reflect.call(handle,"getFloatHandleInfo",id);
                    if(value instanceof Context context&&edge!=null&&pkg!=null&&pkg.equals(Reflect.call(task,"getBasePackageName"))&&allowPackage(pkg,context)){
                        LaunchContext current=new LaunchContext(owner,target,null,null,task,context,edge,LaunchPolicy.Kind.REMEMBER);
                        if(mayRepairLaunch(current,pkg)){
                            // Parking retains the mini task. Restore the native saved
                            // state as well as bounds/scale before options are reused.
                            Object saved=Reflect.field(edge,"flexibleTaskInfo"),state=Reflect.call(saved,"getFlexibleState");
                            if(state instanceof Integer n&&(n==1||n==2))Reflect.call(Reflect.call(owner,"getFlexibleInfoManager",task),"setTaskState",n);
                            hit("keep parked window on reopen");return restoreEdgeOptions(current,options);
                        }
                    }
                }
            }
            return chain.proceed();
        });
    }
    private Object proceedNativeLaunch(XposedInterface.Chain chain)throws Throwable{
        ArrayDeque<LaunchContext> stack=launchContext.get();
        if(stack.isEmpty()){
            launchContext.remove();
            return chain.proceed();
        }
        // Separate this native start from any enhanced start higher on the same thread.
        stack.push(new LaunchContext(null,null,null,null,null,null,null,LaunchPolicy.Kind.NATIVE));
        try{return chain.proceed();}finally{stack.pop();}
    }
    private boolean qualifiesLaunch(LaunchContext context){return context.kind()!=LaunchPolicy.Kind.NATIVE;}
    private String launchCaller(Object owner,Object request,Object source){
        String caller=(String)Reflect.field(request,"callingPackage");
        if(source==null){
            // A PendingIntent keeps its creator as callingPackage. Its actual
            // sender identifies a notification click or a desktop shortcut.
            try{Object atms=Reflect.field(owner,"mAtms"),process=Reflect.call(atms,"getProcessController",Reflect.integer(request,"realCallingPid",-1),Reflect.integer(request,"realCallingUid",-1));
                Object value=Reflect.field(process,"mInfo");if(value instanceof ApplicationInfo info&&(LaunchPolicy.isLauncher(info.packageName)||"com.android.systemui".equals(info.packageName)))return info.packageName;
            }catch(Throwable ignored){/* Keep the native caller when its process is unavailable. */}
        }
        return caller;
    }
    private boolean mayRepairLaunch(LaunchContext context,String pkg){
        try{
            if(!Boolean.FALSE.equals(Reflect.call(context.controller(),"isKeyGuardShowing")))return false;
            Object locked=Reflect.call(cls(WM+"FlexibleWindowUtils"),"isActivityLock",context.target());
            Object encrypted=Reflect.call(cls(WM+"FlexibleWindowUtils"),"isEncryptPkg",pkg,Reflect.integer(context.target(),"mUserId",0));
            return Boolean.FALSE.equals(locked)&&Boolean.FALSE.equals(encrypted);
        }catch(Throwable t){info("Keep native launch: "+t.getClass().getSimpleName());return false;}
    }
    private ActivityOptions restoreEdgeOptions(LaunchContext context,ActivityOptions options){
        try{
        Object saved=Reflect.field(context.edge(),"flexibleTaskInfo");
        // Use the OEM's float-open metadata, including MaintainTaskState. A task
        // retained in the foreground must not be mistaken for a fullscreen start.
        Object prepared=Reflect.call(cls(WM+"FlexibleWindowUtils"),"setFlexibleTaskOptions",options,saved);
        if(prepared instanceof ActivityOptions value)options=value;
        Object extra=Reflect.call(options,"getExtraBundle");Bundle bundle=extra instanceof Bundle b?b:new Bundle();
        if(!(extra instanceof Bundle))Reflect.call(options,"setExtraBundle",bundle);
        Reflect.call(Reflect.field(options,"mActivityOptionsExt"),"setZoomLaunchFlags",4);
        bundle.putBoolean("key_flexible_smart_across_task_jump",false);bundle.putBoolean("key_flexible_smart_inner_task_jump",false);
        bundle.putString("key_start_float_handle_view_reason","coloros-enhance-reopen");
        Object bounds=Reflect.call(saved,"getLaunchBounds");
        int id=Reflect.integer(context.edge(),"taskId",-1);if(id>=0)bundle.putInt("key_start_float_handle_view_task_id",id);
        if(bounds instanceof Rect rect&&!rect.isEmpty()){
            Rect copy=new Rect(rect);Reflect.call(options,"setLaunchBounds",copy);
            Object scale=Reflect.field(saved,"mScale");if(scale instanceof Float f&&Float.isFinite(f)&&f>0)bundle.putFloat("androidx.activity.LaunchScale",f);
            Object handle=Reflect.call(cls(WM+"FloatHandleController"),"getInstance");Reflect.call(handle,"fillFloatPositionRect",context.edge(),copy);
        }
        }catch(Throwable t){log(Log.WARN,TAG,"Saved edge position unavailable",t);}
        return options;
    }
    private void observeLaunch(LaunchContext context){
        if(pendingLaunchChecks.incrementAndGet()>8){pendingLaunchChecks.decrementAndGet();return;}
        long generation=WindowDiagnostics.generation();WindowDiagnostics.launch(context.kind().name(),"requested",generation);
        new Handler(Looper.getMainLooper()).postDelayed(()->{
            try{Object atms=Reflect.field(context.controller(),"mAtms"),lock=Reflect.field(atms,"mGlobalLock");
                if(lock==null){WindowDiagnostics.launch(context.kind().name(),"unknown",generation);return;}
                synchronized(lock){Object task=Reflect.call(context.target(),"getTask");if(task==null)task=context.existingTask();
                    Object visible=Reflect.call(task,"isVisible"),floating=Reflect.call(context.controller(),"isFlexibleTaskAndHasCaption",task);
                    Object handle=Reflect.call(cls(WM+"FloatHandleController"),"getInstance"),edge=Reflect.call(handle,"isInFloatingList",Reflect.integer(task,"mTaskId",-1));
                    WindowDiagnostics.launch(context.kind().name(),Boolean.TRUE.equals(visible)?(Boolean.TRUE.equals(floating)&&Boolean.FALSE.equals(edge)?"floating":"not_observed"):"unknown",generation);
                }
            }catch(Throwable t){WindowDiagnostics.launch(context.kind().name(),"unknown",generation);}
            finally{pendingLaunchChecks.decrementAndGet();}
        },1200);
    }
    private void installDiagnostics(boolean supported){
        hook(WM+"WindowManagerService","systemReady",m->m.getParameterCount()==0,m->chain->{
            Object result=chain.proceed();
            Object value=Reflect.field(chain.getThisObject(),"mContext");
            if(value instanceof Context context){
                try{WindowDiagnostics.attach(context,()->prefs,()->getRemotePreferences("aod_runtime_status"));}
                catch(Throwable error){log(Log.WARN,TAG,"Runtime status receiver unavailable",error);}
                if(supported && prefs==null)connectWindowConfig(new Handler(context.getMainLooper()));
            }
            return result;
        });
    }
    private boolean allowPackage(String pkg,Context context){
        if(Set.of("android","com.android.systemui","com.android.launcher","com.android.settings",getModuleApplicationInfo().packageName).contains(pkg))return false;
        if(bool(Config.EXCLUDE_SYSTEM))try{ApplicationInfo app=context.getPackageManager().getApplicationInfo(pkg,0);if((app.flags&(ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0)return false;}catch(Throwable t){return false;}
        return true;
    }
    private void installCaption(){
        for(String[] item:new String[][]{{"FlexibleTaskCaptionView","initCaptionView"},{"FlexibleCaptionView","updateThreeButtonVisibility"}})hook(WM+item[0],item[1],m->chain->{Object r=chain.proceed();applyCaption(chain.getThisObject());return r;});
    }
    private void applyCaption(Object owner){
        for(String[] entry:new String[][]{{"mBottomHandleView",Config.HIDE_BOTTOM},{"mControlView",Config.HIDE_TOP},{"mControlBackgroundView",Config.HIDE_TOP}}) {
            Object v=Reflect.field(owner,entry[0]);if(!(v instanceof View view))continue;
            if(bool(entry[1])){
                if(hiddenViews.hideVisible(view,entry[1],view.getVisibility(),View::setVisibility))hit(entry[0]);
            }else hiddenViews.reconcileOne(view,view.getVisibility(),this::bool,View::setVisibility);
        }
    }
    private void restoreViews(){for(View view:hiddenViews.views())view.post(()->hiddenViews.reconcileOne(view,view.getVisibility(),this::bool,View::setVisibility));}
    private void installEdge(){
        String handle=WM+"FloatHandleController",controller=WM+"FlexibleTaskController";
        hook(handle,"getLimitMaxFloatNum",m->m.getReturnType()==int.class&&m.getParameterCount()==0,m->chain->{
            int nativeLimit=(Integer)chain.proceed(),value=number(Config.EDGE_COUNT);
            if(!edgeCountPolicy.needsSize(value))return nativeLimit;
            Object size=Reflect.call(chain.getThisObject(),"getFloatInfoSize");
            if(!(size instanceof Integer currentSize))return nativeLimit;
            int limit=edgeCountPolicy.limit(value,nativeLimit,currentSize);
            if(limit!=nativeLimit)hit("edge count "+limit);
            return limit;
        });
        deopt(handle,"updateInfoMapForAdd");
        // PHY110 already grants the native floating-lock permission. Keep its
        // permission result; foreground retention is handled by task parking.
        hook(handle,"shouldForceLaunchIfTaskInFloatHandle",m->m.getReturnType()==boolean.class,m->chain->{
            Object nativeResult=chain.proceed();if(!bool(Config.REMEMBER)&&!bool(Config.FOREGROUND))return nativeResult;
            if(bool(Config.REMEMBER)){hit("remember edge");return false;}
            if(chain.getArgs().isEmpty()||!(chain.getArg(0) instanceof ActivityInfo ai))return nativeResult;
            Object manager=Reflect.call(cls(WM+"FlexibleWindowManagerService"),"getInstance",(Object)null);
            return Boolean.TRUE.equals(Reflect.call(manager,"isSpuerLockTask",ai.packageName))?true:nativeResult;
        });
        hook(controller,"exitFlexibleTask",m->Arrays.equals(Arrays.stream(m.getParameterTypes()).map(Class::getName).toArray(String[]::new),new String[]{WM+"Task","boolean","int","int"}),m->chain->{
            Object task=chain.getArg(0);int id=Reflect.integer(task,"mTaskId",-1),reason=(Integer)chain.getArg(2);
            if(bool(Config.FOREGROUND)&&reason==16&&id>=0) {
                try{
                    Object manager=Reflect.call(cls(handle),"getInstance");
                    if(Boolean.TRUE.equals(Reflect.call(manager,"isInFloatingList",id))&&parkTask(chain.getThisObject(),task,id)) {hit("park foreground");return null;}
                }catch(RuntimeException error){info("Keep native floating task exit: "+error.getClass().getSimpleName());}
            }
            restoreIfParked(task);
            return chain.proceed();
        });
        hook(controller,"resetFlexibleTaskToFullScreen",m->m.getParameterCount()==1,m->chain->{restoreIfParked(chain.getArg(0));return chain.proceed();});
        hook(WM+"ExitFlexibleTaskToFloatStrategy","onMinimizeAnimationStartInner",m->chain->{
            int old=minimizing.get();minimizing.set(old+1);try{return chain.proceed();}finally{if(old==0)minimizing.remove();else minimizing.set(old);}
        });
        hook(WM+"TaskFragmentExtImpl","pauseInRecentsAnim",m->m.getReturnType()==void.class,m->chain->{if(bool(Config.FOREGROUND)&&minimizing.get()>0)return null;return chain.proceed();});
        for(String n:List.of("windowsAreFocusable","isFocusable"))hook(WM+"ActivityRecord",n,m->m.getReturnType()==boolean.class,m->chain->{
            Object result=chain.proceed();Object task=Reflect.call(chain.getThisObject(),"getTask");
            var entry=parked.get(Reflect.integer(task,"mTaskId",-1));
            if(entry!=null&&entry.task==task)return false;return result;
        });
        hook(handle,"removeFloatHandle",m->m.getParameterCount()==4,m->chain->{
            if(!chain.getArgs().isEmpty()&&chain.getArg(0) instanceof Integer id){var entry=parked.get(id);if(entry!=null)restoreTask(entry);}return chain.proceed();
        });
        hook(WM+"Task","removeImmediately",m->chain->{
            Object task=chain.getThisObject();
            var entry=parked.get(Reflect.integer(task,"mTaskId",-1));
            Object result=chain.proceed();
            if(entry!=null&&entry.task==task&&Reflect.call(task,"getParent")==null)parked.finish(entry);
            return result;
        });
    }
    private boolean parkTask(Object controller,Object task,int id){
        try {
            Object atms=Reflect.field(controller,"mAtms");Object lock=Reflect.call(atms,"getGlobalLock");if(lock==null)return false;
            synchronized(lock){
                if(!bool(Config.FOREGROUND)||!setTaskVisible(task,false))return false;
                parked.park(id,task);
                // A disable sweep may have taken its snapshot before the record was added.
                // Returning false lets the caller restore this surface and run the stock exit.
                if(!bool(Config.FOREGROUND))return false;
                refreshFocus(atms);
                return true;
            }
        }catch(Throwable t){log(Log.WARN,TAG,"Cannot park task",t);return false;}
    }
    private void restoreIfParked(Object task){
        var entry=parked.get(Reflect.integer(task,"mTaskId",-1));
        if(entry!=null&&entry.task==task)restoreTask(entry);
    }
    private boolean setTaskVisible(Object task,boolean visible){
        if(!(Reflect.call(task,"getSurfaceControl") instanceof android.view.SurfaceControl surface)
                ||!(Reflect.call(task,"getParentSurfaceControl") instanceof android.view.SurfaceControl parent)
                ||!(Reflect.call(task,"getSyncTransaction") instanceof android.view.SurfaceControl.Transaction transaction)
                ||!surface.isValid()||!parent.isValid())return false;
        transaction.reparent(surface,parent).setVisibility(surface,visible).apply();
        return true;
    }
    private void refreshFocus(Object atms){
        try{Reflect.call(Reflect.field(atms,"mWindowManager"),"updateFocusedWindowLocked",0,true);}
        catch(RuntimeException error){log(Log.WARN,TAG,"Cannot refresh focus after task visibility changed",error);}
    }
    private void restoreTask(WindowParkedTasks.Entry entry){
        if(!parked.current(entry))return;
        try {
            Object atms=Reflect.field(entry.task,"mAtmService"),lock=Reflect.call(atms,"getGlobalLock");
            if(lock==null)lock=Reflect.field(atms,"mGlobalLock");
            if(lock!=null)synchronized(lock){
                if(!parked.current(entry))return;
                if(setTaskVisible(entry.task,true)){
                    parked.finish(entry);
                    refreshFocus(atms);
                    return;
                }
            }
        }catch(RuntimeException error){info("Cannot yet restore parked task "+entry.id+": "+error.getClass().getSimpleName());}
        parked.retry(entry,(work,delay)->new Handler(Looper.getMainLooper()).postDelayed(work,delay),()->restoreTask(entry));
    }
}
