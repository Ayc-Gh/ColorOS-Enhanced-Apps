package com.op.aod.enhance.hook

import com.op.aod.enhance.data.AodConfig
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

internal class AodConfigCache(
    private val clock: () -> Long,
    private val load: () -> AodConfig?,
    private val onChange: () -> Unit,
) {
    private data class Snapshot(
        val config: AodConfig = AodConfig(),
        val sampledAt: Long? = null,
        val state: String = "unknown",
    )

    private val snapshot = AtomicReference(Snapshot())
    private val refreshing = AtomicBoolean()
    val state: String get() = snapshot.get().state

    fun invalidate() {
        // Keep the last value available while another hook is refreshing it.
        snapshot.updateAndGet { it.copy(sampledAt = null) }
    }

    fun read(): AodConfig {
        val now = clock()
        val previous = snapshot.get()
        val ttl = if (previous.state == "failed") FAILURE_BACKOFF_NS else CACHE_TTL_NS
        if (previous.sampledAt?.let { now - it < ttl } == true || !refreshing.compareAndSet(false, true)) {
            return snapshot.get().config
        }
        val notify = try {
            if (snapshot.get() !== previous) {
                true
            } else {
                val loaded = load()
                val next = Snapshot(loaded ?: AodConfig(), now, if (loaded == null) "failed" else "ok")
                !snapshot.compareAndSet(previous, next) ||
                    previous.config != next.config ||
                    (previous.state == "failed") != (next.state == "failed")
            }
        } finally {
            refreshing.set(false)
        }
        // On invalidation, an observer may already have read the old value
        // while this refresh was busy. Let it try again after releasing the slot.
        if (notify) onChange()
        return snapshot.get().config
    }

    private companion object {
        const val CACHE_TTL_NS = 500_000_000L
        const val FAILURE_BACKOFF_NS = 5_000_000_000L
    }
}
