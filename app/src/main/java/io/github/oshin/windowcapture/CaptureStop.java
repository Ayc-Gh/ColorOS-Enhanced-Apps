// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import android.content.Intent;

/** Request the existing safety stop immediately, before persisting the change. */
final class CaptureStop {
    private CaptureStop() {}

    static void stopInFramework(android.content.Context context){
        if(android.os.Build.VERSION.SDK_INT<34)return;
        try{
            Intent intent=new Intent(CaptureSafety.STOP).setPackage("android")
                    .addFlags(Intent.FLAG_RECEIVER_FOREGROUND);
            context.getApplicationContext().sendBroadcast(intent,null,android.app.BroadcastOptions.makeBasic()
                    .setShareIdentityEnabled(true)
                    .setDeferralPolicy(android.app.BroadcastOptions.DEFERRAL_POLICY_NONE).toBundle());
        }catch(RuntimeException unavailable){
            android.util.Log.w("WindowCapture","Could not request the safety stop; restart required",unavailable);
        }
    }
}
