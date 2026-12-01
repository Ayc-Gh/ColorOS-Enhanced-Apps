// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import android.content.pm.ApplicationInfo;

/** Only the audio host may bootstrap this module's leased sound provider. */
final class SoundStartupPolicy {
    static final String APP=BuildConfig.APPLICATION_ID;
    static final String AUTHORITY=APP+".sound-policy";
    static final String PROVIDER=SoundBridgeProvider.class.getName();
    private SoundStartupPolicy(){}
    static boolean available(boolean enabled, int flags) {
        return enabled && (flags & (ApplicationInfo.FLAG_STOPPED | ApplicationInfo.FLAG_SUSPENDED)) == 0;
    }
    static boolean caller(boolean enabled,int callingUid,int processUid,String process,
                          String caller,String target,String component,int targetUid,boolean stopped){
        return enabled&&!stopped&&callingUid==1000&&processUid==1000&&SoundPolicy.PROCESS.equals(process)
                &&(SoundPolicy.HOST.equals(caller)||"com.oplus.atlas".equals(caller))
                &&APP.equals(target)&&PROVIDER.equals(component)&&targetUid>=10000&&targetUid<20000;
    }
    static boolean association(boolean enabled,int type,String caller,String target,String component,
                               String process,int user,int uid,String scopedCaller,int scopedUid){
        return enabled&&type==64&&user==0&&uid==scopedUid&&caller!=null&&caller.equals(scopedCaller)
                &&APP.equals(target)&&PROVIDER.equals(component)&&APP.equals(process);
    }
}
