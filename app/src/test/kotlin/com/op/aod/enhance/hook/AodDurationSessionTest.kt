package com.op.aod.enhance.hook

import android.view.Display
import com.op.aod.enhance.data.AodConfigContract
import org.junit.Assert.*
import org.junit.Test

class AodDurationSessionTest {
    private val panorama = AodDurationPolicy.NATIVE_TIMEOUT_REASON

    @Test fun proximityReturnUsesTheOriginalDeadlineAndNeverForcesAVisibleScreen() {
        val s = AodDurationSession(9, 1000L, AodConfigContract.DURATION_MODE_5_MINUTES, 2)
        s.allowHide(0)
        assertFalse(s.visible)
        assertFalse(s.claimReplay(9))
        assertFalse(s.resumeOnNativeShow(Display.STATE_OFF, panorama, 19_221))
        assertFalse(s.resumeOnNativeShow(Display.STATE_DOZE, "other", 21_000))
        assertTrue(s.resumeOnNativeShow(Display.STATE_DOZE, panorama, 43_566))
        assertEquals(42_566L, s.elapsedMs(43_566))
        assertEquals(301_000L, s.startedAtMs + s.targetMs!!)
        assertFalse(s.resumeOnNativeShow(Display.STATE_DOZE, panorama, 43_568))
        assertTrue(AodDurationPolicy.shouldDeferClockHide(3, s.visible, s.mode, 48_324, s.targetMs))
        assertTrue(s.claimReplay(9))
        s.allowHide(0)
        assertFalse(s.resumeOnNativeShow(Display.STATE_DOZE, panorama, 50_000))
    }

    @Test fun expiredOrTerminatedSessionsCannotBeRearmedByNativeShows() {
        fun paused() = AodDurationSession(9, 1000L, AodConfigContract.DURATION_MODE_30_SECONDS, 2)
            .apply { allowHide(0) }
        assertFalse(paused().resumeOnNativeShow(Display.STATE_DOZE, panorama, 31_000))
        assertFalse(paused().apply { end() }.resumeOnNativeShow(Display.STATE_DOZE, panorama, 25_000))
        for (other in listOf(1, 3, 12, 99, null)) {
            val s = paused()
            s.allowHide(other)
            s.allowHide(0)
            assertFalse(s.resumeOnNativeShow(Display.STATE_DOZE, panorama, 25_000))
        }
    }

    @Test fun systemAlwaysAndCustomStayDistinctAcrossMultipleCovers() {
        for (m in listOf(AodConfigContract.DURATION_MODE_SYSTEM,
            AodConfigContract.DURATION_MODE_ALWAYS, AodConfigContract.DURATION_MODE_CUSTOM)) {
            val s = AodDurationSession(3, 1000L, m, 2)
            repeat(2) { turn ->
                s.allowHide(0)
                val now = 40_000L + 91_000L * turn
                val expected = m == AodConfigContract.DURATION_MODE_ALWAYS ||
                    (m == AodConfigContract.DURATION_MODE_CUSTOM && turn == 0)
                assertEquals(expected, s.resumeOnNativeShow(Display.STATE_DOZE, panorama, now))
            }
        }
    }

    @Test fun lowLightHideReleasesOffEvenWithTheSameNativeReason() {
        for (mode in listOf(AodConfigContract.DURATION_MODE_CUSTOM, AodConfigContract.DURATION_MODE_ALWAYS)) {
            val session = AodDurationSession(1, 1000, mode, 1440)
            fun intercept() = AodDurationPolicy.shouldInterceptNativeTimeout(
                Display.STATE_OFF, AodDurationPolicy.NATIVE_TIMEOUT_REASON, mode,
                session.elapsedMs(9763), session.targetMs, session.visible,
            )
            assertTrue(intercept())
            session.allowHide()
            assertFalse(intercept())
            assertEquals(AodDurationSession.Phase.HIDDEN, session.phase)
        }
    }

    @Test fun wakeEndsSessionAndNewSessionHasIndependentDeadline() {
        val old = AodDurationSession(1, 1000, AodConfigContract.DURATION_MODE_1_MINUTE, 5)
        old.end()
        val next = AodDurationSession(2, 9000, AodConfigContract.DURATION_MODE_1_MINUTE, 5)
        assertFalse(old.visible)
        assertTrue(next.visible)
        assertEquals(0L, next.elapsedMs(9000))
        assertEquals(60_000L, next.targetMs)
    }

    @Test fun replayIsSingleUseAndMatchesTheSessionThatScheduledIt() {
        val old = AodDurationSession(1, 1000, AodConfigContract.DURATION_MODE_1_MINUTE, 5)
        val next = AodDurationSession(2, 9000, AodConfigContract.DURATION_MODE_1_MINUTE, 5)
        old.end()
        assertFalse(old.claimReplay(1))
        assertFalse(next.claimReplay(1))
        assertTrue(next.claimReplay(2))
        assertFalse(next.claimReplay(2))
        old.allowHide()
        assertEquals(AodDurationSession.Phase.ENDED, old.phase)
    }
}
