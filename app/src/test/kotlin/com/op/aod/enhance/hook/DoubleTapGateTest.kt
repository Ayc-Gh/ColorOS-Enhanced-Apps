package com.op.aod.enhance.hook

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DoubleTapGateTest {

    object HostState {
        @JvmStatic fun interactive() = false
        @JvmStatic fun goingToSleep() = true
    }

    @Test fun confirmedTapPreservesInteractiveActionsAndTheLegacyFallback() {
        val interactive = HostState::class.java.getMethod("interactive")
        val asleep = HostState::class.java.getMethod("goingToSleep")
        assertFalse(SingleClickBlockHook.shouldBlockConfirmed(true, interactive))
        assertTrue(SingleClickBlockHook.shouldBlockConfirmed(true, asleep))
        assertTrue(SingleClickBlockHook.shouldBlockConfirmed(true, null))
        assertFalse(SingleClickBlockHook.shouldBlockConfirmed(false, asleep))
        assertFalse(SingleClickBlockHook.shouldBlockConfirmed(false, null))
    }

    @Test
    fun firstTapIsBlockedAndSecondFastTapIsAllowed() {
        val gate = DoubleTapGate(350L)
        assertFalse(gate.shouldAllow(1000L))
        assertTrue(gate.shouldAllow(1200L))
        assertFalse(gate.shouldAllow(1400L))
    }

    @Test
    fun slowSecondTapIsBlocked() {
        val gate = DoubleTapGate(350L)
        assertFalse(gate.shouldAllow(1000L))
        assertFalse(gate.shouldAllow(1400L))
    }

    @Test
    fun backwardsTimestampIsNeverTreatedAsDoubleTap() {
        val gate = DoubleTapGate(350L)
        assertFalse(gate.shouldAllow(1000L))
        assertFalse(gate.shouldAllow(500L))
    }

    @Test fun duplicateCallbackInOneMillisecondDoesNotWakeOrConsumeTheNextTap() {
        val gate = DoubleTapGate()
        assertFalse(gate.shouldAllow(1000L))
        assertFalse(gate.shouldAllow(1000L))
        assertTrue(gate.shouldAllow(1120L))
    }

    @Test fun resetAndTheExactTimeoutStartANewPair() {
        val gate = DoubleTapGate()
        assertFalse(gate.shouldAllow(1000L))
        gate.reset()
        assertFalse(gate.shouldAllow(1110L))
        assertFalse(gate.shouldAllow(1460L))
        assertTrue(gate.shouldAllow(1809L))
    }
}
