// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import org.junit.Test;
import static org.junit.Assert.*;

public class FirmwareUpgradeTest {
    @Test public void oldAndNewChineseBuildsAndLocalOtasCanProbe() {
        for (String display : new String[]{CompatibilityPolicy.ROM, CompatibilityPolicy.ROM_300,
                "PHY110_17.0.2.301(CN01)", "PHY110_17.1.0.100(CN01)"})
            assertTrue(display, CompatibilityPolicy.rom("PHY110", 37, display));
        assertFalse(CompatibilityPolicy.verifiedRom("PHY110_17.0.2.301(CN01)"));
        assertTrue(CompatibilityPolicy.verifiedRom(CompatibilityPolicy.ROM_300));
    }

    @Test public void rejectOtherHardwareRegionsPlatformsAndMalformedDisplays() {
        for (String display : new String[]{null, "", "PHY110_17.0.2.300", "PHY110_17.0.2.300(EX01)",
                "PHY110_17.0.2.300(CN01) beta", "PHY110_17x0x2x300(CN01)",
                "PHY110_17.0.2.300(CN01)\n", "PHY110_18.0.0.100(CN01)", "PHY110_16.0.2.300(CN01)"})
            assertFalse(display, CompatibilityPolicy.rom("PHY110", 37, display));
        assertFalse(CompatibilityPolicy.rom("PHZ110", 37, CompatibilityPolicy.ROM_300));
        assertFalse(CompatibilityPolicy.rom("PHY110", 38, CompatibilityPolicy.ROM_300));
        assertFalse(CompatibilityPolicy.rom("PHY110", 36, CompatibilityPolicy.ROM_300));
    }

    @Test public void updatedHostsKeepDistinctBaselines() {
        assertTrue(CompatibilityPolicy.host("com.oplus.trafficmonitor", 17007001));
        assertTrue(CompatibilityPolicy.host("com.oplus.audio.effectcenter", 17000025));
        assertTrue(CompatibilityPolicy.host("com.oplus.aod", 170010026));
        assertTrue(CompatibilityPolicy.host(GalleryPolicy.HOST, 17031014));
        assertTrue(CompatibilityPolicy.host(AimemoryPolicy.HOST, 17010000));
        assertTrue(CompatibilityPolicy.host("com.oplus.trafficmonitor", 17003005));
        assertTrue(CompatibilityPolicy.host("com.oplus.audio.effectcenter", 17000018));
        assertTrue(CompatibilityPolicy.host("com.oplus.aod", 170010021));
    }

    @Test public void onlyMatchingPackageFamiliesCanTryACompatibleInterface() {
        assertFalse(CompatibilityPolicy.host(GalleryPolicy.HOST, 17031015));
        assertTrue(CompatibilityPolicy.candidate(GalleryPolicy.HOST, 17031015, "17.31.15"));
        assertFalse(CompatibilityPolicy.candidate(GalleryPolicy.HOST, 17031015, "18.0.0"));
        assertFalse(CompatibilityPolicy.candidate(GalleryPolicy.HOST, 18031015, "17.31.15"));
        assertFalse(CompatibilityPolicy.candidate(GalleryPolicy.HOST, 17031015, null));
        assertFalse(CompatibilityPolicy.candidate(GalleryPolicy.HOST, 0, "17.31.15"));
        assertFalse(CompatibilityPolicy.candidate("unknown", 17031015, "17.31.15"));
        assertFalse(CompatibilityPolicy.candidate(null, 17031015, "17.31.15"));
        assertTrue(CompatibilityPolicy.candidate("com.oplus.aod", 170010027, "17.001.0027"));
        assertTrue(CompatibilityPolicy.candidate("com.oplus.trafficmonitor", 17007002, "17.7.2"));
        assertTrue(CompatibilityPolicy.candidate("com.oplus.audio.effectcenter", 17000026, "17.0.26"));
        assertTrue(CompatibilityPolicy.candidate("com.android.systemui", 179903, "17.99.03.1020"));
        assertTrue(CompatibilityPolicy.candidate("com.oplus.keyboard", 1519026, "1.9.26.17-mkt"));
        assertTrue(CompatibilityPolicy.candidate("com.oplus.gesture", 8601, "8.6.1"));
    }

    @Test public void knownCodesMustStillHaveCompatibleNames() {
        assertTrue(CompatibilityPolicy.candidate("com.oplus.keyboard",1519025,"1.9.25.17-mkt"));
        assertTrue(CompatibilityPolicy.candidate("com.oplus.gesture",8600,"8.6.0"));
        assertTrue(CompatibilityPolicy.candidate("com.android.systemui",179902,"17.99.02.1020"));
        assertTrue(CompatibilityPolicy.candidate("com.oplus.aod",170010026,"17.001.0026"));
        assertFalse(CompatibilityPolicy.candidate("com.oplus.keyboard",1519025,"2.0.25.17-mkt"));
        assertFalse(CompatibilityPolicy.candidate("com.oplus.gesture",8600,"9.0.0"));
        assertFalse(CompatibilityPolicy.candidate("com.oplus.audio.effectcenter",17000025,"18.0.25"));
        assertFalse(CompatibilityPolicy.candidate("com.android.systemui",179902,null));
        assertFalse(CompatibilityPolicy.candidate(GalleryPolicy.HOST,17031014,""));
        assertFalse(AimemoryPolicy.candidate(17010000,"17.10.0",3204,"8.1.0"));
        assertFalse(AimemoryPolicy.candidate(17010000,"17.10.0",3220,null));
        assertTrue(AimemoryPolicy.candidate(17008000,"17.8.0",3182,"8.0.79"));
        assertTrue(AimemoryPolicy.candidatePage(17010000,"17.10.0",3205,"8.0.80",
                "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI",n->true));
    }

    @Test public void sameCameraVersionCodeDoesNotGrantSessionChanges() {
        assertTrue(CompatibilityPolicy.candidate("com.oplus.camera", 60000, "7.006.433"));
        assertFalse(CompatibilityPolicy.candidate("com.oplus.camera", 60000, "7.007.432"));
        assertNull(CameraProfile.named("7.006.433"));
        assertNull(CameraProfile.verified(null));
        assertNull(CameraProfile.verified("0".repeat(64)));
        assertSame(CameraProfile.CURRENT, CameraProfile.verified("857edbdde6e62b2a554f13ac48ba48f7149c87895aa3a18286174c022c5094d1"));
        assertSame(CameraProfile.ORIGINAL, CameraProfile.verified("9eed439a83d6f4e9e666619626cd5371cc31da7db31a05138f35745cc8c2aa97"));
        assertEquals("7.006.432", CameraProfile.CURRENT.version);
        assertEquals("7.006.191", CameraProfile.ORIGINAL.version);
    }

    @Test public void quickCaptureIsLimitedToOrdinaryRearMainOnTheNewCamera() {
        var current = CameraProfile.CURRENT;
        var original = CameraProfile.ORIGINAL;
        assertTrue(current.supportsOrdinaryLive("common", 0, "rear_main", 0, "rear_main"));
        assertTrue(original.supportsOrdinaryLive("common", 2, "rear_sat", 0, "rear_main"));
        assertFalse(original.supportsOrdinaryLive("common", 0, "rear_main", 0, "rear_main"));
        assertFalse(current.supportsOrdinaryLive("highPixel", 0, "rear_main", 0, "rear_main"));
        assertFalse(current.supportsOrdinaryLive("common", 0, "rear_main", 1, "front_main"));
        assertFalse(current.supportsOrdinaryLive("common", 0, "front_main", 0, "front_main"));
        assertFalse(current.supportsOrdinaryLive("common", 1, "rear_main", 1, "rear_main"));
        assertFalse(current.supportsOrdinaryLive("common", 0, null, 0, "rear_main"));
    }

    @Test public void build3204AndFutureCandidatesStillNeedKnownDeclaredPages() {
        String page="com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI";
        assertTrue(AimemoryPolicy.supported(17010000,3204));
        assertTrue(AimemoryPolicy.candidatePage(17010000,"17.10.0",3204,"8.0.80",page,page::equals));
        assertFalse(AimemoryPolicy.candidatePage(17010000,"17.10.0",3204,"8.0.80",page,n->false));
        assertFalse(AimemoryPolicy.candidatePage(17010000,"17.10.0",3204,"8.0.80","arbitrary",n->true));
        assertTrue(AimemoryPolicy.candidatePage(17010001,"17.10.1",3250,"8.0.81",page,page::equals));
        assertFalse(AimemoryPolicy.candidatePage(17010001,"17.10.1",3250,"8.0.81",page,n->false));
        assertFalse(AimemoryPolicy.candidatePage(17010001,"17.10.1",3250,"8.1.0",page,n->true));
    }
}
