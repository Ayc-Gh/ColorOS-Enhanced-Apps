// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import java.util.ArrayList;
import org.junit.Test;
import static org.junit.Assert.*;

public class CameraFeaturesTest {
    private final ArrayList<String> failures=new ArrayList<>();
    private final CameraFeatures features=new CameraFeatures((name,error)->failures.add(name));

    @Test public void missingPreviewKeepsStorageAndUnrelatedFeatures(){
        assertTrue(features.install("storage",()->{}));
        assertFalse(features.install("lut",()->{throw new NoSuchMethodException();},"storage"));
        assertFalse(features.install("gpu",()->fail("unavailable dependency"),"lut"));
        assertTrue(features.install("openGate",()->{},"storage"));
        assertTrue(features.install("film",()->{}));
        assertEquals("requires:lut",features.snapshot().get("gpu"));
        assertEquals(java.util.List.of("lut"),failures);
        assertEquals("partial",features.state());
    }
    @Test public void failedGpuLeavesPreviewRunning(){
        assertTrue(features.install("lut",()->{}));
        assertFalse(features.install("gpu",()->{throw new NoClassDefFoundError();},"lut"));
        assertEquals("ready",features.snapshot().get("lut"));
        assertEquals("partial",features.state());
    }
    @Test public void missingStorageDoesNotExposeSettingsThatCannotBeIsolated(){
        assertFalse(features.install("storage",()->{throw new IllegalStateException();}));
        assertFalse(features.install("openGate",()->fail("requires storage"),"storage"));
        assertEquals("failed",features.state());
        assertTrue(features.install("native",()->{}));
        assertFalse(features.install("center",()->fail("requires both"),"native","storage"));
        assertEquals("requires:storage",features.snapshot().get("center"));
    }
    @Test public void healthyGroupsAreReportedIndependently(){
        assertTrue(features.install("a",()->{}));
        var snapshot=features.snapshot();
        assertTrue(features.install("b",()->{},"a"));
        assertFalse(snapshot.containsKey("b"));
        assertEquals("ready",features.state());
        assertTrue(failures.isEmpty());
    }
}
