// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import io.github.oshin.x7ucamera.CameraOption;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

public final class CameraOptionStatusTest {
    private static final String MASTER = Config.CAMERA_X7U_ENHANCEMENTS;

    @Test public void legacyOptionInheritsOnlyAnEnabledMaster() {
        for (CameraOption o : CameraOption.values()) {
            assertEquals(false, CameraOptionStatus.desired(Map.of(), o));
            if (!o.bundled()) {
                assertEquals(false, CameraOptionStatus.desired(Map.of(MASTER,true), o));
                assertEquals(true, CameraOptionStatus.desired(Map.of(MASTER,false,o.key(),true), o));
                assertNull(CameraOptionStatus.desired(Map.of(o.key(), 0), o));
                continue;
            }
            assertEquals(true, CameraOptionStatus.desired(Map.of(MASTER,true), o));
            assertEquals(false, CameraOptionStatus.desired(Map.of(MASTER,true,o.key(),false), o));
            assertEquals(false, CameraOptionStatus.desired(Map.of(MASTER,false,o.key(),true), o));
        }
    }

    @Test public void unreadableIsDifferentFromDisabled() {
        CameraOption o = CameraOption.FILM;
        assertNull(CameraOptionStatus.desired(null, o));
        assertNull(CameraOptionStatus.desired(Map.of(MASTER,"yes"), o));
        assertNull(CameraOptionStatus.desired(Map.of(MASTER,true,o.key(),17), o));
        assertTrue(CameraOptionStatus.describe(null, null, true, "ready").contains("未读到"));
        assertTrue(CameraOptionStatus.describe(true, true, null, "ready").contains("未报告"));
    }

    @Test public void independentEffectsAreNotDisabledByTheBundle() {
        assertEquals(true, CameraOptionStatus.combine(false, true));
        assertEquals(true, CameraOptionStatus.combine(true, false));
        assertEquals(true, CameraOptionStatus.combine(null, true));
        assertEquals(true, CameraOptionStatus.combine(true, null));
        assertEquals(false, CameraOptionStatus.combine(false, false));
        assertNull(CameraOptionStatus.combine(null, false));
        assertNull(CameraOptionStatus.combine(false, null));
        assertNull(CameraOptionStatus.combine(null, null));
        assertFalse(CameraOptionStatus.startupSummary(CameraOptionStatus.combine(false, true),
                "ready").contains("恢复"));
    }

    @Test public void failedMasterCannotClaimResetOrReadiness() {
        for (String state : new String[]{"off", "empty", "ready", "partial", "failed", null}) {
            String summary = CameraOptionStatus.startupSummary(null, state);
            assertTrue(summary.contains("未知"));
            assertFalse(summary.contains("已关"));
            assertFalse(summary.contains("已加载"));
        }
        assertTrue(CameraOptionStatus.startupSummary(false, "ready").contains("重开"));
        assertTrue(CameraOptionStatus.startupSummary(true, "ready").contains("均已加载"));
        assertTrue(CameraOptionStatus.startupSummary(false, "off").contains("已关闭"));
    }

    @Test public void savedMasterDistinguishesAbsentFromInvalidOrUnavailable() {
        assertNull(CameraOptionStatus.savedMaster(null));
        assertNull(CameraOptionStatus.savedMaster(Map.of(MASTER, 1)));
        assertEquals(false, CameraOptionStatus.savedMaster(Map.of()));
        assertEquals(true, CameraOptionStatus.savedMaster(Map.of(MASTER, true)));
        var malformed = new java.util.HashMap<String, Object>();
        malformed.put(MASTER, null);
        assertNull(CameraOptionStatus.desired(malformed, CameraOption.GPU));
        malformed.put(MASTER, true);
        malformed.put(CameraOption.LUT.key(), null);
        assertNull(CameraOptionStatus.desired(malformed, CameraOption.LUT));
    }

    @Test public void discrepanciesOverrideStartupSuccess() {
        assertTrue(CameraOptionStatus.describe(false,true,true,"ready").contains("不一致"));
        assertTrue(CameraOptionStatus.describe(true,true,false,"off").contains("等待"));
        assertTrue(CameraOptionStatus.describe(false,false,true,"ready").contains("重开"));
        assertEquals("", CameraOptionStatus.describe(false,false,false,"off"));
    }

    @Test public void allKnownDependencyFailuresAreVisible() {
        for (String state : new String[]{"requires:native","requires:storage","requires:preview",
                "requires:lut", "unavailable", "future", "", null}) {
            String message = CameraOptionStatus.describe(true,true,true,state);
            assertFalse(message.isBlank());
            assertNotEquals(CameraOptionStatus.LOADED, message);
        }
        assertTrue(CameraOptionStatus.reason("requires:lut").contains("LUT"));
    }

    @Test public void onlyConsistentPositiveStateCanShowLoaded() {
        for (Boolean stored : new Boolean[]{null,false,true})
            for (Boolean live : new Boolean[]{null,false,true})
                for (Boolean start : new Boolean[]{null,false,true})
                    for (String result : new String[]{"ready","unavailable","off",null}) {
                        boolean expected = !Boolean.FALSE.equals(stored) && Boolean.TRUE.equals(live)
                                && Boolean.TRUE.equals(start) && "ready".equals(result);
                        assertEquals(expected, CameraOptionStatus.LOADED.equals(
                                CameraOptionStatus.describe(stored,live,start,result)));
                    }
    }
}
