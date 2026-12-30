package io.github.oshin.windowcapture;
import java.nio.file.Files;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
public class SoundStatusPolicyTest {
    @Rule public final TemporaryFolder temp=new TemporaryFolder();
    @Test public void stableMinuteNeedsSevenWritesIncludingInitial(){int writes=0;long last=-1;String previous=null;for(long now=0;now<=60_000;now+=1000)if(SoundStatusPolicy.write(now,last,previous,"active")){writes++;last=now;previous="active";}assertEquals(7,writes);}
    @Test public void changeAndClockResetWriteImmediately(){assertTrue(SoundStatusPolicy.write(1001,1000,"active","restored"));assertTrue(SoundStatusPolicy.write(0,1000,"active","active"));}
    @Test public void bothReadersShareHeartbeatFreshness(){assertTrue(SoundStatusPolicy.fresh(15_000,0,19,19));assertFalse(SoundStatusPolicy.fresh(15_001,0,19,19));assertTrue(SoundStatusPolicy.FRESH_MS>SoundStatusPolicy.HEARTBEAT_MS);assertTrue(SoundStatusPolicy.FRESH_MS<SoundPolicy.LEASE_MS);}
    @Test public void oldBuildAndFutureTimestampAreNeverHealthy(){assertFalse(SoundStatusPolicy.fresh(1000,0,18,19));assertFalse(SoundStatusPolicy.fresh(0,1000,19,19));assertFalse(SoundStatusPolicy.fresh(0,-1,19,19));}
    @Test public void quickReenableWaitsForHeartbeatAfterStopButKeepsRecoveryReports() {
        var active=java.util.List.of("1000","已生效","24","201000");
        assertEquals("已生效",SoundStatusPolicy.current(active,2000,202000,24));
        assertNull(SoundStatusPolicy.current(active,2000,202000,24,1000));
        assertNull(SoundStatusPolicy.current(active,2000,202000,24,1500));
        assertEquals("已生效",SoundStatusPolicy.current(active,2000,202000,24,999));
        for(String message:new String[]{"已恢复系统原生应用范围","恢复失败","未生效"}) {
            var report=java.util.List.of("1000",message,"24","201000");
            assertEquals(message,SoundStatusPolicy.current(report,2000,202000,24,1500));
        }
    }
    @Test public void displayRequiresCurrentLeaseAndExpansionMarker() throws Exception {
        var dir=temp.newFolder();
        var lease=dir.toPath().resolve("lease");
        var marker=dir.toPath().resolve("expanded");
        String apk="/app/current/base.apk";
        String version=String.valueOf(BuildConfig.VERSION_CODE);
        String active=version+"\n10000\n123\n"+apk;
        Files.writeString(lease,active);
        assertFalse(SoundController.activeLease(dir,apk,40000));
        Files.createFile(marker);
        assertTrue(SoundController.activeLease(dir,apk,40000));
        assertFalse(SoundController.activeLease(dir,apk,40001));
        assertFalse(SoundController.activeLease(dir,apk,9999));
        assertFalse(SoundController.activeLease(dir,"/app/old/base.apk",40000));
        for(String invalid:new String[]{"disabled\n",active+"\nextra","invalid\n10000\n123\n"+apk,
                (BuildConfig.VERSION_CODE-1)+"\n10000\n123\n"+apk,version+"\ninvalid\n123\n"+apk,
                version+"\n10000\n0\n"+apk,version+"\n10000\nwrong\n"+apk}){
            Files.writeString(lease,invalid);
            assertFalse(invalid,SoundController.activeLease(dir,apk,40000));
        }
        Files.delete(lease);
        assertFalse(SoundController.activeLease(dir,apk,40000));
    }
    @Test public void staleOrLegacyRecordsDoNotDescribeTheCurrentBoot() {
        long sameUptime = 20_000, wall = 1_000_000;
        for(String message : new String[]{"已生效","已恢复系统原生应用范围","未生效","恢复失败"}) {
            var oldBoot = java.util.List.of("19500",message,"24","950000");
            assertNull(SoundStatusPolicy.current(oldBoot,sameUptime,wall,24));
            assertNull(SoundStatusPolicy.current(oldBoot.subList(0,3),sameUptime,wall,24));
            assertNull(SoundStatusPolicy.current(java.util.List.of("19500",message,"23","999500"),sameUptime,wall,24));
        }
    }
    @Test public void activeStatusTransientErrorsAndRecoveryHaveDifferentLifetimes() {
        String restored="已恢复系统原生应用范围";
        assertEquals("已生效",SoundStatusPolicy.current(java.util.List.of("1000","已生效","24","201000"),16_000,216_000,24));
        assertNull(SoundStatusPolicy.current(java.util.List.of("1000","已生效","24","201000"),16_001,216_001,24));
        assertEquals("未生效",SoundStatusPolicy.current(java.util.List.of("1000","未生效","24","201000"),61_000,261_000,24));
        assertNull(SoundStatusPolicy.current(java.util.List.of("1000","未生效","24","201000"),61_001,261_001,24));
        assertEquals(restored,SoundStatusPolicy.current(java.util.List.of("1000",restored,"24","201000"),501_000,701_000,24));
        assertEquals("恢复失败",SoundStatusPolicy.current(java.util.List.of("1000","恢复失败","24","201000"),501_000,701_000,24));
    }
    @Test public void reconnectionStartsImmediatelyThenBacksOffToOneMinute() {
        var retry=new SoundStatusPolicy.Retry();
        long now=0;
        for(long delay:new long[]{10_000,20_000,40_000,60_000,60_000}) {
            assertTrue(retry.ready(now));
            retry.failed(now);
            assertFalse(retry.ready(now+delay-1));
            now+=delay;
        }
        retry.reset();
        assertTrue(retry.ready(1));
        retry.failed(1);
        assertTrue(retry.ready(10_001));
    }
    @Test public void switchAndPendingRestorationQualifyTheLastReport() {
        String waiting="开关已开启，正在等待声音组件连接", stopping="开关已关闭，等待原生状态确认";
        assertEquals(waiting,SoundStatusPolicy.describe(true,null,true));
        assertEquals(waiting,SoundStatusPolicy.describe(true,"已恢复系统原生应用范围",false));
        assertEquals("已生效",SoundStatusPolicy.describe(true,"已生效",true));
        assertEquals(waiting,SoundStatusPolicy.describe(true,"已生效",false));
        assertEquals(stopping,SoundStatusPolicy.describe(false,"已生效",true));
        assertEquals(stopping,SoundStatusPolicy.describe(false,null,true));
        assertEquals(stopping,SoundStatusPolicy.describe(false,"已恢复系统原生应用范围",true));
        assertEquals("声音增强已关闭",SoundStatusPolicy.describe(false,null,false));
        assertEquals("恢复失败",SoundStatusPolicy.describe(false,"恢复失败",true));
        assertEquals(stopping,SoundStatusPolicy.describe(false,"未生效",true));
        assertEquals("声音增强已关闭",SoundStatusPolicy.describe(false,"未生效",false));
        assertEquals("声音增强已关闭",SoundStatusPolicy.describe(false,"恢复失败",false));
        assertEquals(waiting,SoundStatusPolicy.describe(true,"恢复失败",false));
    }
    @Test public void interruptedRecoveryIsVisibleBeforeOrAfterTheLegacyMarker() throws Exception {
        var directory=temp.newFolder();
        assertFalse(SoundPolicyRoot.hasRecoveryWork(directory));
        for(String marker:new String[]{"native-recovery-plan","expanded",SoundPolicyMount.JOURNAL,SoundPolicyMount.SOURCE}) {
            var path=Files.createFile(directory.toPath().resolve(marker));
            assertTrue(marker,SoundPolicyRoot.hasRecoveryWork(directory));
            Files.delete(path);
        }
        Files.createFile(directory.toPath().resolve("native-active-baseline"));
        assertFalse(SoundPolicyRoot.hasRecoveryWork(directory));
    }
}
