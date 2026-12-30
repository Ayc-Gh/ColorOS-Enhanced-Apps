package io.github.oshin.windowcapture;
import org.junit.Test;
import static org.junit.Assert.*;
public class NetworkPolicyTest {
    static final class TrafficModel {
        Object e(String context,Runnable receiver,kotlin.coroutines.jvm.internal.ContinuationImpl next) {return null;}
        Object e(String context,Runnable receiver,Object next) {return null;}
    }
    static final class WrongModel {
        Object e(String context,Runnable receiver,Object next) {return null;}
        static Object e(String context,Runnable receiver,kotlin.coroutines.jvm.internal.ContinuationImpl next) {return null;}
    }
    @Test public void resolvesTheHostsActualCoroutineParameter() throws Exception {
        var method=NetworkPolicy.optionsQuery(TrafficModel.class,String.class,Runnable.class);
        assertEquals(kotlin.coroutines.jvm.internal.ContinuationImpl.class,method.getParameterTypes()[2]);
    }
    @Test(expected=NoSuchMethodException.class) public void rejectsStaticOrUnrelatedOverload() throws Exception {
        NetworkPolicy.optionsQuery(WrongModel.class,String.class,Runnable.class);
    }
    @Test(expected=NoSuchMethodException.class) public void rejectsChangedCallback() throws Exception {
        NetworkPolicy.optionsQuery(TrafficModel.class,String.class,AutoCloseable.class);
    }
    @Test public void disabledKeepsNative(){assertFalse(NetworkPolicy.eligible(false,10085,true));}
    @Test public void internetSystemAppCanBeManaged(){assertTrue(NetworkPolicy.eligible(true,10085,true));}
    @Test public void noInternetIsNotForged(){assertFalse(NetworkPolicy.eligible(true,10123,false));}
    @Test public void coreUidIsNotMisrepresentedAsOneApp(){assertFalse(NetworkPolicy.eligible(true,1000,true));}
    @Test public void isolatedUidIsNotAnApp(){assertFalse(NetworkPolicy.eligible(true,99000,true));}
    @Test public void secondaryUserAppIdentityPreserved(){assertTrue(NetworkPolicy.eligible(true,1010085,true));}
    private static org.json.JSONObject report(String state, Boolean enabled, int expanded) throws Exception {
        var adapter=new org.json.JSONObject().put("state",state).put("enabled",!Boolean.TRUE.equals(enabled));
        var data=new org.json.JSONObject().put("adapter",adapter);
        NetworkPolicy.report(data,enabled,expanded);
        return data;
    }
    @Test public void oneSwitchSnapshotDescribesTheAdapterAndNativeRules() throws Exception {
        for(boolean enabled:new boolean[]{true,false}){
            var data=report("ready",enabled,1);
            var network=data.getJSONObject("network");
            assertEquals(enabled,data.getJSONObject("adapter").getBoolean("enabled"));
            assertEquals(enabled,network.getBoolean("enabled"));
            assertEquals(enabled?1:0,network.getInt("expanded"));
            assertTrue(network.getBoolean("nativePolicy"));
            assertFalse(data.has("configurationRead"));
        }
        assertEquals(0,report("ready",true,0).getJSONObject("network").getInt("expanded"));
    }
    @Test public void failedReadNeverReportsTheOptionAsOff() throws Exception {
        var data=report("ready",null,1);
        assertEquals("failed",data.getString("configurationRead"));
        assertFalse(data.getJSONObject("adapter").has("enabled"));
        assertFalse(data.has("network"));
    }
    @Test public void unreadyAdapterDoesNotClaimSwitchOrReadFailure() throws Exception {
        for(String state:new String[]{"loading","failed","unsupported"}){
            var data=report(state,null,1);
            assertFalse(data.getJSONObject("adapter").has("enabled"));
            assertFalse(data.has("network"));
            assertFalse(data.has("configurationRead"));
        }
    }
    @Test public void classifiersAreLimitedToTheCurrentScreenCall()throws Throwable{
        var screen=new NetworkPolicy.ScreenScope();
        assertFalse(screen.options());
        screen.during(false,()->{
            assertTrue(screen.options());assertFalse(screen.dataApps());
            screen.during(true,()->{assertTrue(screen.options());assertTrue(screen.dataApps());return null;});
            assertFalse(screen.dataApps());
            var other=new java.util.concurrent.FutureTask<Boolean>(screen::options);
            new Thread(other).start();assertFalse(other.get());
            return null;
        });
        assertFalse(screen.options());assertFalse(screen.dataApps());
    }
    @Test public void failedScreenCallLeavesRestoreAndBackgroundCallersNative()throws Throwable{
        var screen=new NetworkPolicy.ScreenScope();
        try{screen.during(true,()->{throw new IllegalStateException();});fail();}
        catch(IllegalStateException expected){assertFalse(screen.options());assertFalse(screen.dataApps());}
    }
}
