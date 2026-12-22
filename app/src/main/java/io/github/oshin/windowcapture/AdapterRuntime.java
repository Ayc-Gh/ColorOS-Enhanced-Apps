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
    private volatile String state="loading",reason="正在核对接口",hostVersion="unknown";
    private volatile Application application;
    Application application(){return application;}
    private final AtomicBoolean attached=new AtomicBoolean();
    private final AtomicBoolean armed=new AtomicBoolean();
    private final AtomicBoolean reportFailed=new AtomicBoolean();
    private final long startedAt=android.os.SystemClock.elapsedRealtime();
    private volatile int paths,hits;
    private volatile long verifiedHostVersion;
    private volatile boolean probing;
    String hostVersionName(){return hostVersion;}
    long verifiedHostVersion(){return verifiedHostVersion;}
    AdapterRuntime(String host){this.host=host;}
    boolean ready(){return state.equals("ready");}
    void loaded(){state="ready";reason=probing?"同系列版本，已通过当前功能接口校验":"版本与适配接口已校验";}
    void failed(String detail){state="failed";reason=detail;}
    void path(){paths++;}
    void hit(){hits=1;}
    boolean check(Context context){
        if(!CompatibilityPolicy.rom(Build.MODEL,Build.VERSION.SDK_INT,Build.DISPLAY)){state="unsupported";reason="系统版本尚未适配，已保留原生行为";return false;}
        try{var info=context.getPackageManager().getPackageInfo(host,0);hostVersion=info.versionName;
            long code=info.getLongVersionCode();
            if(!CompatibilityPolicy.candidate(host,code,info.versionName)){
                state="unsupported";reason="宿主版本不在兼容范围内，已保留原生行为";return false;
            }
            probing=!CompatibilityPolicy.verifiedRom(Build.DISPLAY)||!CompatibilityPolicy.host(host,code)
                    || (CameraInspirationPolicy.HOST.equals(host)&&CameraProfile.named(info.versionName)==null);
            if(AimemoryPolicy.HOST.equals(host)){
                var wechat=context.getPackageManager().getPackageInfo(AimemoryPolicy.WECHAT,0);
                if(!AimemoryPolicy.candidate(code,info.versionName,wechat.getLongVersionCode(),wechat.versionName)){
                    state="unsupported";reason="微信版本尚未适配，已保留原生记账流程";return false;
                }
                probing|=!AimemoryPolicy.supported(code,wechat.getLongVersionCode());
            }
            verifiedHostVersion=info.getLongVersionCode();
            return true;
        }catch(Exception error){state="unsupported";reason="无法核对宿主版本，已保留原生行为";return false;}
    }
    boolean checkHost(){
        Context context = HostEnvironment.versionContext(host, application);
        if (context != null) return check(context);
        state="unsupported";
        reason="无法核对当前系统或宿主版本，已保留原生行为";
        return false;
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
                        .put("adapter",new JSONObject().put("state",state).put("reason",reason).put("hostVersion",hostVersion).put("enabled",enabled.getAsBoolean()).put("paths",paths).put("hits",hits));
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
