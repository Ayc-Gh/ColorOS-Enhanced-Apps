// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import static org.junit.Assert.*;

/** Fake host surfaces deliberately contain no APK metadata. */
public class FirmwareUpgradeTest {
    private static class Base {
        public static String w(String key, boolean fallback) { return key; }
    }
    private static class Quick {
        public static String y(String key, boolean fallback) { return key; }
    }
    private static class Ambiguous extends Quick {
        public static String w(String key, boolean fallback) { return key; }
    }
    private static class Drift {
        public static int y(String key, boolean fallback) { return 0; }
        public String w(String key, boolean fallback) { return key; }
    }
    private static class Partial {
        public static String y(String key) { return key; }
    }
    private static Method gate(Class<?> host) throws NoSuchMethodException {
        return CameraProfile.resolve(api -> InterfaceProbe.method(
                host.getMethod(api.pick("w","y"),String.class,boolean.class),true,String.class));
    }

    @Test public void theSameProcessCanUseDifferentContractsForDifferentFeatures() throws Exception {
        assertEquals("w",gate(Base.class).getName());
        assertEquals("y",gate(Quick.class).getName());
        assertEquals("w",gate(Base.class).getName());
    }
    @Test public void unknownLayoutKeepsNativeBehavior() {
        assertThrows(NoSuchMethodException.class, () -> gate(Object.class));
    }
    @Test public void partialSignatureIsNotEnough() {
        assertThrows(NoSuchMethodException.class, () -> gate(Partial.class));
    }
    @Test public void aReturnTypeOrReceiverChangeRejectsTheCandidate() {
        assertThrows(NoSuchMethodException.class, () -> gate(Drift.class));
    }
    @Test public void ambiguousContractsNeverSelectTheFirstByOrder() {
        assertThrows(NoSuchMethodException.class, () -> gate(Ambiguous.class));
    }
    @Test public void ambiguousInstallersHaveNoSideEffects() {
        AtomicInteger count = new AtomicInteger();
        assertThrows(NoSuchMethodException.class, () -> {
            CameraProfile.Installation plan=CameraProfile.resolve(layout -> count::incrementAndGet);
            plan.install();
        });
        assertEquals(0,count.get());
    }
    @Test public void aSingleCompletePlanRunsExactlyOnce() throws Exception {
        AtomicInteger count = new AtomicInteger();
        CameraProfile.Installation plan=CameraProfile.resolve(layout -> {
            if(layout==CameraProfile.BASE)throw new NoSuchFieldException("optional old field");
            return count::incrementAndGet;
        });
        assertEquals(0,count.get());
        plan.install();
        assertEquals(1,count.get());
    }
    @Test public void unavailableDependencyDoesNotPreventAnotherCompleteLayout() throws Exception {
        CameraProfile result=CameraProfile.resolve(layout -> {
            if (layout==CameraProfile.BASE) throw new NoClassDefFoundError("missing optional SDK");
            return layout;
        });
        assertEquals(CameraProfile.QUICK,result);
    }
    @Test public void quickCaptureIsLimitedToOrdinaryRearMainOnTheQuickCapturePath() {
        var current = CameraProfile.QUICK;
        var original = CameraProfile.BASE;
        assertTrue(current.supportsOrdinaryLive("common", 0, "rear_main", 0, "rear_main"));
        assertTrue(original.supportsOrdinaryLive("common", 2, "rear_sat", 0, "rear_main"));
        assertFalse(original.supportsOrdinaryLive("common", 0, "rear_main", 0, "rear_main"));
        assertFalse(current.supportsOrdinaryLive("highPixel", 0, "rear_main", 0, "rear_main"));
        assertFalse(current.supportsOrdinaryLive("common", 0, "rear_main", 1, "front_main"));
        assertFalse(current.supportsOrdinaryLive("common", 0, "front_main", 0, "front_main"));
        assertFalse(current.supportsOrdinaryLive("common", 1, "rear_main", 1, "rear_main"));
        assertFalse(current.supportsOrdinaryLive("common", 0, null, 0, "rear_main"));
    }


    private static final class BothQueries {
        static String w(String key, boolean wait) { return key; }
        static String y(String key, boolean wait) { return key; }
    }
    private static final class LegacyQuery {
        static String w(String key, boolean wait) { return key; }
    }
    private static final class Vendor {
        static String getVendorTagConfig(String key) { return key; }
    }
    private static final class WrongVendor {
        String getVendorTagConfig(String key) { return key; }
    }

    @Test public void cameraUnitAdapterIdentifiesTheVendorQueryWhenBothNamesExist() throws Exception {
        var api = CameraProfile.findInspiration(BothQueries.class, layout -> Vendor.class);
        assertEquals("y", api.config().getName());
        assertEquals("getVendorTagConfig", api.vendor().getName());
    }
    @Test public void legacyAdapterStillWorksWithoutTheAppAdapter() throws Exception {
        var api = CameraProfile.findInspiration(LegacyQuery.class, layout -> {
            if (layout == CameraProfile.QUICK) throw new ClassNotFoundException();
            return Vendor.class;
        });
        assertEquals("w", api.config().getName());
    }
    @Test public void incompleteAppAdapterCannotRedirectHooksToTheCacheWrapper() {
        assertThrows(NoSuchMethodException.class, () ->
                CameraProfile.findInspiration(LegacyQuery.class, layout -> Vendor.class));
        assertThrows(NoSuchMethodException.class, () ->
                CameraProfile.findInspiration(BothQueries.class, layout ->
                        layout == CameraProfile.QUICK ? WrongVendor.class : Vendor.class));
    }
}
