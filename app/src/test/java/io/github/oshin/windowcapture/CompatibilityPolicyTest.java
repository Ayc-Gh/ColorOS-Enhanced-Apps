// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import org.junit.Test;
import static org.junit.Assert.*;

public class CompatibilityPolicyTest {
    @Test public void theHardwareBoundaryDoesNotRequireFirmwareMetadata() {
        assertTrue(CompatibilityPolicy.device("PHY110"));
        assertFalse(CompatibilityPolicy.device(null));
        assertFalse(CompatibilityPolicy.device(""));
        assertFalse(CompatibilityPolicy.device("PHY120"));
        assertFalse(CompatibilityPolicy.device("PHY110_17.0.2.300(CN01)"));
    }
}
