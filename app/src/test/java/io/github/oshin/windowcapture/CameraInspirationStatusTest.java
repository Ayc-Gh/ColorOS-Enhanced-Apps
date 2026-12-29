// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class CameraInspirationStatusTest {
    private static final String CLOUD = CameraInspirationPolicy.SUPPORT;
    private static final String LOCAL = "com.oplus.feature.aicomposition.realscene.support";
    private static final CameraInspirationRegistryPatch.Result ADDED =
            new CameraInspirationRegistryPatch.Result(new Object(), 5, 0, 0);

    private static CameraInspirationStatus started() {
        var status = new CameraInspirationStatus();
        status.start(true);
        status.installed();
        return status;
    }

    private static String message(CameraInspirationStatus s, Boolean desired) throws Exception {
        return CameraInspirationPolicy.describe(s.report(desired), desired);
    }

    @Test public void requestsCannotReplaceVisibleEvidence() throws Exception {
        var s = started();
        assertFalse(s.answer(CLOUD));
        assertTrue(message(s, true).contains("尚未确认相机功能表"));
        s.preparing(ADDED);
        assertTrue(s.answer(CLOUD));
        assertFalse(s.answer(LOCAL));
        assertFalse(s.answer(CLOUD + ".extra"));
        assertFalse(s.answer(null));
        assertFalse(s.report(true).getBoolean("inspirationInitialized"));
        s.accepted(ADDED);
        assertFalse(s.report(true).getBoolean("expanded"));
        assertTrue(message(s, true).contains("尚未确认按钮"));
        s.buttonDrawn();
        assertTrue(s.report(true).getBoolean("expanded"));
        assertTrue(message(s, true).contains("尚未确认推荐列表"));
        s.listPopulated();
        assertTrue(message(s, true).contains("可用的推荐图卡"));
    }

    @Test public void failureDuringInitializationCannotBeReportedAsApplied() throws Exception {
        var s = started();
        s.preparing(ADDED);
        s.answer(CLOUD);
        s.fail();
        s.listPopulated();
        s.buttonDrawn();
        assertFalse(s.answer(CLOUD));
        assertTrue(s.isolated());
        assertFalse(s.report(true).getBoolean("expanded"));
        assertTrue(message(s, true).contains("失败"));
    }

    @Test public void offAtLaunchCannotBePartiallyEnabled() throws Exception {
        var s = new CameraInspirationStatus();
        s.start(false);
        assertFalse(s.answer(CLOUD));
        assertTrue(message(s, false).contains("已关闭"));
        assertTrue(message(s, true).contains("重新启动"));
        assertFalse(s.enabled());
        assertTrue(message(s, null).contains("读不到"));
    }

    @Test public void liveChangePreservesProcessStateUntilRestart() throws Exception {
        var s = started();
        s.preparing(ADDED);
        s.accepted(ADDED);
        s.buttonDrawn();
        assertTrue(s.isolated());
        assertTrue(message(s, false).contains("重新启动"));
        assertTrue(CameraInspirationPolicy.describe(s.report(true), false).contains("重新启动"));
        assertTrue(s.report(false).getBoolean("expanded"));
        assertTrue(s.answer(CLOUD));
        assertFalse(s.answer(LOCAL));
        assertFalse(new CameraInspirationStatus().report(false).getBoolean("expanded"));
    }

    @Test public void noEligibleRoleLeavesTheSupportQueryNative() throws Exception {
        var s = started();
        var none = new CameraInspirationRegistryPatch.Result(new Object(), 0, 0, 0);
        s.preparing(none);
        s.accepted(none);
        assertFalse(s.isolated());
        assertFalse(s.answer(CLOUD));
        assertTrue(message(s, true).contains("未找到"));
    }

    @Test public void compatibleStockRowsKeepStockStorageAndLocalMode() throws Exception {
        var s = started();
        var existing = new CameraInspirationRegistryPatch.Result(new Object(), 0, 3, 0);
        s.preparing(existing);
        s.accepted(existing);
        assertFalse(s.isolated());
        assertFalse(s.answer(LOCAL));
        assertTrue(message(s, true).contains("原厂已有"));
    }

    @Test public void rc8ReportCannotClaimSuccess() throws Exception {
        JSONObject old = new JSONObject().put("expanded", true).put("enabled", true);
        assertTrue(CameraInspirationPolicy.describe(old, true).contains("尚未报告"));
    }

    @Test public void scopedStorageExcludesConsentAndUnrelatedModes() {
        String camera = "com.oplus.camera", store = "/com.oplus.camera_preferences";
        String key = CameraInspirationPolicy.SETTING;
        for (String scheme : new String[]{"sp", "mmkv"}) {
            assertTrue(CameraInspirationPolicy.ownsSetting(key, scheme, camera, store + "_0"));
            assertTrue(CameraInspirationPolicy.ownsSetting("ai_composition_last_mode", scheme, camera, store));
            for (String path : new String[]{store + "_1", store + "_0_from_other_app", "/mmkv", null})
                assertFalse(CameraInspirationPolicy.ownsSetting(key, scheme, camera, path));
            assertFalse(CameraInspirationPolicy.ownsSetting(key, scheme, "other", store + "_0"));
            assertFalse(CameraInspirationPolicy.ownsSetting("ai_composition_entry_guide_shown_v2", scheme, camera, store));
            assertFalse(CameraInspirationPolicy.ownsSetting(null, scheme, camera, store));
        }
    }

    @Test public void replayKeepsTheSameStoragePolicyUntilProcessExit() throws Exception {
        var s = started();
        assertFalse(s.buttonDrawn());
        assertFalse(s.listPopulated());
        s.preparing(ADDED);
        s.accepted(ADDED);
        var same = new CameraInspirationRegistryPatch.Result(new Object(), 0, 5, 0);
        s.preparing(same);
        s.accepted(same);
        assertTrue(s.isolated());
        assertTrue(s.buttonDrawn());
        assertTrue(s.listPopulated());
        assertEquals(5, s.report(true).getInt("inspirationAdded"));
        s.fail();
        assertTrue(s.isolated());
        assertFalse(s.answer(CLOUD));
        assertFalse(s.report(true).getBoolean("inspirationList"));
    }

    @Test public void onlyKnownHintsAppearInRunningStatus() throws Exception {
        var s = started();
        s.hint(CameraInspirationStatus.Hint.NETWORK);
        assertEquals("", CameraInspirationPolicy.hint(s.report(true)));
        s.preparing(ADDED);
        s.accepted(ADDED);
        s.hint(CameraInspirationStatus.Hint.EMPTY);
        var first = s.report(true);
        assertTrue(CameraInspirationPolicy.hint(first).contains("暂无灵感推荐"));
        assertTrue(CameraInspirationPolicy.hint(first).contains("请求显示"));
        assertFalse(first.getBoolean("inspirationList"));
        s.hint(CameraInspirationStatus.Hint.PORTRAIT);
        assertTrue(CameraInspirationPolicy.hint(s.report(true)).contains("人像"));
        s.hint(CameraInspirationStatus.Hint.NETWORK);
        assertTrue(CameraInspirationPolicy.hint(s.report(true)).contains("网络"));
        s.fail();
        assertEquals("", CameraInspirationPolicy.hint(s.report(true)));
        assertEquals("", CameraInspirationPolicy.hint(new JSONObject().put("inspirationHint", "unknown")));
    }

    private static final class ValidSelector {
        public int getImageCardCount() { return 2; }
        public void update(int position, java.util.List<?> objects, boolean animate) {}
    }

    private static final class OldSelector {
        public java.util.List<?> getItems() { return java.util.List.of(); }
        public void update(int position, java.util.List<?> objects, boolean animate) {}
    }

    private static final class AmbiguousSelector {
        public int getImageCardCount() { return 0; }
        public void update(int position, java.util.List<?> objects, boolean animate) {}
        public void clear(int position, java.util.List<?> objects, boolean animate) {}
    }

    @Test public void placeholdersAloneAreNotAnImageContract() throws Exception {
        assertEquals("update", CameraInspirationViews.listUpdate(ValidSelector.class).getName());
        assertThrows(NoSuchMethodException.class, () -> CameraInspirationViews.listUpdate(OldSelector.class));
        assertThrows(NoSuchMethodException.class, () -> CameraInspirationViews.listUpdate(AmbiguousSelector.class));
    }
}
