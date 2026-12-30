package com.op.aod.enhance.hook

import android.view.Display
import com.op.aod.enhance.data.AodConfigContract

/** A physical OFF cannot extend a session whose UI was allowed to hide. */
internal class AodDurationSession(
    val id: Long,
    val startedAtMs: Long,
    val mode: Int,
    val customMinutes: Int,
) {
    enum class Phase { VISIBLE, PROXIMITY_HIDDEN, HIDDEN, ENDED }
    @Volatile var phase = Phase.VISIBLE
        private set
    private var replayClaimed = false
    val targetMs = AodDurationPolicy.targetDurationMs(mode, customMinutes)
    val visible get() = phase == Phase.VISIBLE
    fun elapsedMs(now: Long) = (now - startedAtMs).coerceAtLeast(0L)
    fun replayAtMs(hasOff: Boolean, hasHide: Boolean): Long? {
        if (!visible || replayClaimed || (!hasOff && !hasHide)) return null
        return targetMs?.let { startedAtMs + it }
    }
    fun claimReplay(expectedId: Long): Boolean {
        if (id != expectedId || !visible || replayClaimed) return false
        replayClaimed = true
        return true
    }
    // Only a temporary proximity hide is reversible within the same dream.
    // Other hides (schedule, low light, user switch, deadline) remain final.
    fun allowHide(reason: Int? = null) {
        if (!visible && phase != Phase.PROXIMITY_HIDDEN) return
        phase = if (reason == PROXIMITY_HIDE && !replayClaimed &&
            mode != AodConfigContract.DURATION_MODE_SYSTEM) Phase.PROXIMITY_HIDDEN else Phase.HIDDEN
    }

    /** Must be called under the controller lock. Never request a display wake. */
    fun resumeOnNativeShow(state: Int, reason: String?, nowMs: Long): Boolean {
        if (phase != Phase.PROXIMITY_HIDDEN || replayClaimed ||
            state != Display.STATE_DOZE || reason != AodDurationPolicy.NATIVE_TIMEOUT_REASON) return false
        if (!AodDurationPolicy.shouldDeferEnergySavingHide(true, mode, elapsedMs(nowMs), targetMs)) {
            phase = Phase.HIDDEN
            return false
        }
        phase = Phase.VISIBLE
        return true
    }
    fun end() { phase = Phase.ENDED }

    private companion object {
        // PHY110 SystemUI 179902: notifyProxCallback -> hideClock(0).
        const val PROXIMITY_HIDE = 0
    }
}
