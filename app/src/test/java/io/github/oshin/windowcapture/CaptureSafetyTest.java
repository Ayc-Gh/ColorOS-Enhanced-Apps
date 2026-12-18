// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import org.junit.Test;
import static org.junit.Assert.*;

public class CaptureSafetyTest {
    @Test public void rejectsMissingOrDifferentSender() {
        var safety=new CaptureSafety();
        safety.stopFromManager(-1,-1);
        safety.stopFromManager(0,0);
        safety.stopFromManager(1000,11001);
        safety.stopFromManager(11002,11001);
        assertFalse(safety.stopped());
    }

    @Test public void onceStoppedNoFurtherRequestCanEnableThisProcess() {
        var safety=new CaptureSafety();
        safety.stopFromManager(11001,11001);
        assertTrue(safety.stopped());
        safety.stopFromManager(11002,11001);
        safety.stopFromManager(-1,-1);
        safety.stopFromManager(11001,11001);
        assertTrue(safety.stopped());
        assertFalse(new CaptureSafety().stopped());
    }
}
