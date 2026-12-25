// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import android.app.*;
import android.content.*;
import android.os.Build;
import io.github.libxposed.api.XposedModule;
import org.json.JSONObject;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** Shared compatibility state and authenticated on-demand diagnostics for each OEM host. */
final class AdapterRuntime {
    interface Details {void add(JSONObject report)throws Exception;}
    private final String host;
    private volatile String state="loading",reason="正在核对接口";
    private volatile Application application;
    Application application(){return application;}
    private final AtomicBoolean attached=new AtomicBoolean();
    private final AtomicBoolean armed=new AtomicBoolean();
    private final AtomicBoolean reportFailed=new AtomicBoolean();
    private final long startedAt=android.os.SystemClock.elapsedRealtime();
    private volatile int paths,hits;
    AdapterRuntime(String host){this.host=host;}
    boolean ready(){return state.equals("ready");}
    void loaded(){reason="已通过当前功能接口校验";state="ready";}
    void failed(String detail){state="failed";reason=detail;}
    void path(){paths++;}
    void hit(){hits=1;}
    boolean checkHost(){
        if (CompatibilityPolicy.device(Build.MODEL)) return true;
        reason="设备型号不匹配，已保留原生行为";
        state="unsupported";
        return false;
    }

    // A PackageReady callback can precede Application creation. Read metadata only for diagnostics.
    private String versionForReport(Application app) {
        try {
            String name = app.getPackageManager().getPackageInfo(host, 0).versionName;
            if (name != null && !name.isBlank()) return name;
        } catch (Exception | LinkageError ignored) {
            // Package visibility and missing metadata never change a feature decision.
        }
        return "unknown";
    }

    void arm(XposedModule module,BooleanSupplier enabled,Details details){
        if(!armed.compareAndSet(false,true))return;
        try{
            var method=Instrumentation.class.getDeclaredMethod("callApplicationOnCreate",Application.class);
            module.hook(method).intercept(chain->{Object result=chain.proceed();Object app=chain.getArg(0);if(app instanceof Application application&&host.equals(application.getPackageName()))attach(application,enabled,details,module);return result;});
        }catch(Exception error){armed.set(false);module.log(android.util.Log.WARN,"ColorOSEnhance-Status","Runtime receiver unavailable for "+host,error);}
        Application current = HostEnvironment.applicationFor(host);
        if(current!=null)attach(current,enabled,details,module);
    }
    private void attach(Application app,BooleanSupplier enabled,Details details,XposedModule module){
        application=app;
        if(!attached.compareAndSet(false,true))return;
        try{
            app.registerReceiver(new BroadcastReceiver(){@Override public void onReceive(Context context,Intent intent){
                String name=BuildConfig.APPLICATION_ID,nonce=intent.getStringExtra("request_nonce");
                if(!(name+".QUERY_RUNTIME").equals(intent.getAction())||nonce==null||nonce.length()<32||nonce.length()>64)return;
                try{
                    if(Build.VERSION.SDK_INT>=34){
                        int moduleUid=module.getModuleApplicationInfo().uid;
                        if(moduleUid<0||getSentFromUid()!=moduleUid)return;
                    }
                    else if(!nonce.equals(module.getRemotePreferences("aod_runtime_status").getString("request_nonce",null)))return;
                    JSONObject report=new JSONObject().put("host",host).put("version",BuildConfig.VERSION_NAME).put("code",BuildConfig.VERSION_CODE)
                        .put("process",Application.getProcessName()).put("pid",android.os.Process.myPid()).put("startedAt",startedAt).put("sampledAt",android.os.SystemClock.elapsedRealtime())
                        .put("adapter",new JSONObject().put("state",state).put("reason",reason).put("hostVersion",versionForReport(app)).put("enabled",enabled.getAsBoolean()).put("paths",paths).put("hits",hits));
                    details.add(report);
                    Intent reply=new Intent(name+".REPLY_RUNTIME").setPackage(name).putExtra("host",host).putExtra("request_nonce",nonce).putExtra("payload",report.toString());
                    if(Build.VERSION.SDK_INT>=34)context.sendBroadcast(reply,null,BroadcastOptions.makeBasic().setShareIdentityEnabled(true).setDeferralPolicy(BroadcastOptions.DEFERRAL_POLICY_NONE).toBundle());else context.sendBroadcast(reply);
                }catch(Exception error){
                    if(reportFailed.compareAndSet(false,true))
                        module.log(android.util.Log.WARN,"ColorOSEnhance-Status","Cannot answer runtime status for "+host,error);
                }
            }},new IntentFilter(BuildConfig.APPLICATION_ID+".QUERY_RUNTIME"),Context.RECEIVER_EXPORTED);
        }catch(Exception error){attached.set(false);module.log(android.util.Log.WARN,"ColorOSEnhance-Status","Cannot attach runtime receiver",error);}
    }
}
