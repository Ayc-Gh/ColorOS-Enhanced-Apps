// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import android.content.Context;
import android.os.SystemClock;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.concurrent.Executors;

/** The module app owns Root authorization; injected system code never invokes su. */
final class SoundController {
    private static boolean launching;
    private static volatile long lastStop=-1;
    private static final SoundStatusPolicy.Retry retry = new SoundStatusPolicy.Retry();
    private static final java.util.concurrent.ExecutorService worker=Executors.newSingleThreadExecutor();
    private static File directory(Context c)throws IOException {
        File files=c.createDeviceProtectedStorageContext().getFilesDir();
        if(files==null)throw new IOException("无法读取声音配置目录");
        return new File(files,"sound-policy");
    }
    static synchronized void pulse(Context c,int hostPid){
        try{
            Boolean enabled=SettingsBridge.committedSoundEnabled();
            if(enabled==null)return; // LSPosed may still be binding after a normal launch.
            if(!enabled){stop(c);return;}
            File dir=directory(c);
            Files.createDirectories(dir.toPath());
            String apk=c.getApplicationInfo().sourceDir;
            SoundPolicyRoot.atomic(new File(dir,"lease"),BuildConfig.VERSION_CODE+"\n"+SystemClock.elapsedRealtime()+"\n"+hostPid+"\n"+apk);
            String state=currentStatus(dir);
            if(state!=null&&state.startsWith("已生效")&&new File(dir,"expanded").isFile()){retry.reset();return;}
            if(launching||!retry.ready(SystemClock.elapsedRealtime()))return;
            launching=true;
            worker.execute(()->runCompanion(dir,apk));
        }catch(Exception ignored){}
    }
    private static void runCompanion(File dir,String apk) {
        try {
            String command=SoundCompanionCommand.script(dir.getPath(),apk,SoundPolicyRoot.ROOT_CLASS);
            Process process=new ProcessBuilder("su","-c",command).redirectErrorStream(true).start();
            try(InputStream in=process.getInputStream()){in.transferTo(OutputStream.nullOutputStream());}
            if (process.waitFor() != 0) {
                String state = currentStatus(dir);
                if (state == null || state.startsWith("已恢复") || state.startsWith("已生效")) {
                    SoundPolicyRoot.writeStatus(dir, "声音辅助进程异常退出，请检查运行状态和 Root 授权");
                }
            }
        } catch(Exception error) {
            try{SoundPolicyRoot.writeStatus(dir,"无法启动声音适配，请检查 Root 授权");}catch(IOException ignored){}
        } finally {
            synchronized(SoundController.class) {
                launching=false;
                String state=currentStatus(dir);
                if(state==null||(!state.startsWith("已恢复")&&!state.startsWith("已生效")))retry.failed(SystemClock.elapsedRealtime());
            }
        }
    }
    static synchronized void stop(Context c){
        retry.reset();
        lastStop=SystemClock.elapsedRealtime();
        try {
            File dir=directory(c);
            if(dir.isDirectory())SoundPolicyRoot.atomic(new File(dir,"lease"),"disabled\n");
        } catch(IOException ignored){}
    }

    private static String currentStatus(File dir) {return currentStatus(dir,-1);}
    private static String currentStatus(File dir,long activeAfter) {
        try {
            File file=new File(dir,"status");
            if(file.isFile())return SoundStatusPolicy.current(Files.readAllLines(file.toPath()),SystemClock.elapsedRealtime(),System.currentTimeMillis(),BuildConfig.VERSION_CODE,activeAfter);
        } catch(IOException ignored){}
        return null;
    }
    // Display only. The companion still independently verifies the live audio process.
    static boolean activeLease(File dir,String apk,long now) {
        var lease=dir.toPath().resolve("lease");
        if(!Files.isRegularFile(dir.toPath().resolve("expanded"),LinkOption.NOFOLLOW_LINKS)
                ||!Files.isRegularFile(lease,LinkOption.NOFOLLOW_LINKS))return false;
        try {
            var lines=Files.readAllLines(lease);
            return lines.size()==4&&lines.get(3).equals(apk)
                    &&Integer.parseInt(lines.get(0))==BuildConfig.VERSION_CODE
                    &&SoundPolicy.leaseCurrent(now,Long.parseLong(lines.get(1)),Integer.parseInt(lines.get(2)));
        }catch(IOException|NumberFormatException unavailable){return false;}
    }
    static String state(Context c) {
        try {
            Boolean enabled=SettingsBridge.committedSoundEnabled();
            if(enabled==null)return "等待配置服务连接";
            File dir=directory(c);
            String current=currentStatus(dir,lastStop);
            if(enabled&&current!=null&&current.startsWith("已生效")
                    &&!activeLease(dir,c.getApplicationInfo().sourceDir,SystemClock.elapsedRealtime()))current=null;
            return SoundStatusPolicy.describe(enabled,current,SoundPolicyRoot.hasRecoveryWork(dir));
        } catch(Exception e){return "等待声音组件响应";}
    }
    private SoundController(){}
}
