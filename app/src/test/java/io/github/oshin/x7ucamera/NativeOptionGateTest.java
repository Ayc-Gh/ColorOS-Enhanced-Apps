// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import static org.junit.Assert.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;

public final class NativeOptionGateTest {
    @Test public void keepOemSettingAndAnyLaterRestrictionsWhenAlreadySupported() {
        var gate = new NativeOptionGate(() -> fail("no replacement storage"));
        assertEquals("pending", gate.state());
        assertTrue(gate.answer(true));
        assertFalse(gate.answer(false));
        assertEquals("stock", gate.state());
    }

    @Test public void firstMissActivatesOnlyItsOwnVolatileSetting() {
        var n = new AtomicInteger();
        var lens = new NativeOptionGate(n::incrementAndGet);
        var white = new NativeOptionGate(n::incrementAndGet);
        assertTrue(lens.answer(false));
        assertTrue(lens.answer(false));
        assertEquals(1, n.get());
        assertEquals("pending", white.state());
        assertEquals("exposed", lens.state());
    }

    @Test public void missingStorageCannotLeaveAnUnrecoverableSwitch() {
        var n = new AtomicInteger();
        var gate = new NativeOptionGate(() -> { n.incrementAndGet(); throw new IllegalStateException(); });
        assertFalse(gate.answer(false));
        assertFalse(gate.answer(false));
        assertTrue(gate.answer(true));
        assertEquals(1, n.get());
        assertEquals("unavailable", gate.state());
    }
}
