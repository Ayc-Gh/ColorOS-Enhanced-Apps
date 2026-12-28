// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import com.op.aod.enhance.AodApplication;
import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

final class SettingsBridge {
    private static final String CONNECTING = "未连接 LSPosed。请启用模块并勾选相应作用域。";
    private static final Handler main=new Handler(Looper.getMainLooper());
    private static final ExecutorService worker=Executors.newSingleThreadExecutor();
    private static final CopyOnWriteArraySet<Runnable> observers=new CopyOnWriteArraySet<>();
    static volatile SharedPreferences prefs;
    static volatile Set<String> scope=Set.of();
    static volatile String status=CONNECTING;
    private static volatile Boolean committedSound;
    private static volatile XposedService service;
    private static SharedPreferences uncertainPreferences; // Accessed only on the worker.

    static void init(AodApplication application) {
        XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
            public void onServiceBind(XposedService current) {
                main.post(()->{
                    if(service==current) return;
                    XposedService previous=service;
                    prefs=null;
                    committedSound=null;
                    service=current;
                    scope=Set.of();
                    status=CONNECTING;
                    notifyObservers();
                    worker.execute(()->{
                        if(previous!=null) application.onServiceDied(previous);
                        connect(application,current);
                    });
                });
            }
            public void onServiceDied(XposedService current) {
                main.post(()->{
                    if(service!=current) return;
                    service=null;
                    prefs=null;
                    committedSound=null;
                    scope=Set.of();
                    status="框架连接已断开，请重新打开。";
                    notifyObservers();
                    worker.execute(()->application.onServiceDied(current));
                });
            }
        });
    }

    private static void connect(AodApplication application,XposedService current) {
        if(service!=current) return;
        try {
            int api=current.getApiVersion();
            if(api<102) throw new IllegalStateException("需要支持 API 102 的框架");
            if(service!=current) return;
            application.onServiceBind(current);
            SharedPreferences value=current.getRemotePreferences(Config.PREFS);
            var retired=RetiredSettings.presentKeys(value.getAll().keySet());
            String cleanup="";
            if(!retired.isEmpty()){
                SharedPreferences.Editor editor=value.edit();
                retired.forEach(editor::remove);
                try {
                    if(!editor.commit()) cleanup="\n旧设置清理未完成，下次连接时会重试。";
                } catch (RuntimeException error) {
                    cleanup="\n旧设置清理未完成，下次连接时会重试。";
                }
            }
            String framework=current.getFrameworkName();
            Set<String> enabled=Set.of();
            String summary="暂时无法查询已勾选的作用域。";
            try {
                var selected=current.getScope();
                if(selected.contains("com.oplus.cast")) {
                    try {
                        current.removeScope(List.of("com.oplus.cast"));
                        selected=current.getScope();
                        if(selected.contains("com.oplus.cast"))
                            cleanup+="\n旧投屏作用域清理未完成，下次连接时会重试。";
                    } catch (RuntimeException error) {
                        cleanup+="\n旧投屏作用域清理未完成，下次连接时会重试。";
                    }
                }
                enabled=Set.copyOf(selected);
                summary=SettingsScope.summary(application.getApplicationInfo().sourceDir,enabled);
            } catch (RuntimeException error) {
                android.util.Log.w("ColorOSEnhance", "Cannot read module scope", error);
            }
            var resolvedScope=enabled;
            boolean soundEnabled=Boolean.TRUE.equals(value.getAll().get(SoundPolicy.KEY));
            String message="配置服务已连接 "+framework+" · API "+api+"\n"+summary+cleanup
                +"\n请在功能运行状态中确认宿主已加载的版本。";
            main.post(()->{
                if(service!=current) return;
                committedSound=soundEnabled;
                prefs=value;
                scope=resolvedScope;
                status=message;
                notifyObservers();
            });
        } catch(RuntimeException error) {
            main.post(()->{
                if(service!=current) return;
                status="连接失败："+error.getMessage();
                notifyObservers();
            });
        }
    }

    static Boolean committedSoundEnabled() { return committedSound; }
    static void observe(Runnable r) { observers.add(r); }
    static void unobserve(Runnable r) { observers.remove(r); }
    private static void notifyObservers() { for(Runnable r:observers)r.run(); }
    static void save(Consumer<SharedPreferences.Editor> edit, Consumer<Boolean> done) {
        SharedPreferences target=prefs;
        worker.execute(()->{
            boolean attempted=false,ok=false;
            Boolean verifiedSound=null;
            try {
                if(target!=null&&prefs==target&&uncertainPreferences!=target){
                    SharedPreferences.Editor editor=target.edit();
                    edit.accept(editor);
                    if(prefs==target) {
                        attempted=true;
                        ok=editor.commit();
                        // A binder disconnect can also occur when reading the post-commit snapshot.
                        if(ok) verifiedSound=Boolean.TRUE.equals(target.getAll().get(SoundPolicy.KEY));
                    }
                }
            } catch(RuntimeException error) {
                android.util.Log.w("ColorOSEnhance", "Cannot save module settings", error);
            }
            boolean committed=ok&&verifiedSound!=null,invalid=attempted&&!committed;
            if(invalid) uncertainPreferences=target;
            boolean soundEnabled=Boolean.TRUE.equals(verifiedSound);
            main.post(()->{
                boolean current=prefs==target;
                if(invalid&&current){
                    // libxposed updates its in-process map before the binder write returns.
                    prefs=null;
                    status="未能核实保存结果。请强行停止模块应用后重新打开，以重新读取框架配置。";
                    notifyObservers();
                }else if(committed&&current){
                    committedSound=soundEnabled;
                    notifyObservers();
                }
                done.accept(committed&&current);
            });
        });
    }
}
