package com.op.aod.enhance.hook

import com.op.aod.enhance.data.AodConfig
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AodConfigCacheTest {
    @Test fun callbackDuringRefreshDiscardsOlderResultWithoutBrieflyReturningDefaults() {
        val initial = AodConfig(blockSingleClick = true)
        val stale = initial.copy(enablePanoramic = true)
        val updated = initial.copy(blockLowLightHide = true)
        val loadStarted = CountDownLatch(1)
        val finishStaleLoad = CountDownLatch(1)
        val notifications = AtomicInteger()
        var reads = 0
        val cache = AodConfigCache({ 0L }, {
            when (++reads) {
                1 -> initial
                2 -> {
                    loadStarted.countDown()
                    check(finishStaleLoad.await(5, TimeUnit.SECONDS))
                    stale
                }
                else -> updated
            }
        }, { notifications.incrementAndGet() })
        val executor = Executors.newSingleThreadExecutor()
        try {
            assertEquals(initial, cache.read())
            cache.invalidate()
            val ongoing = executor.submit(Callable { cache.read() })
            assertTrue(loadStarted.await(5, TimeUnit.SECONDS))
            cache.invalidate()
            assertEquals(initial, cache.read())
            finishStaleLoad.countDown()
            assertEquals(initial, ongoing.get(5, TimeUnit.SECONDS))
            assertEquals(2, notifications.get())
            assertEquals(updated, cache.read())
            assertEquals(3, notifications.get())
            assertEquals(3, reads)
        } finally {
            finishStaleLoad.countDown()
            executor.shutdownNow()
        }
    }

    @Test fun readFailureUsesNativeDefaultsAndPreferenceChangeAllowsImmediateRecovery() {
        val custom = AodConfig(blockSingleClick = true)
        var value: AodConfig? = custom
        var now = 0L
        var stateChanges = 0
        val cache = AodConfigCache({ now }, { value }, { stateChanges++ })
        assertEquals(custom, cache.read())
        value = null
        now += 500_000_000L
        assertEquals(AodConfig(), cache.read())
        assertEquals("failed", cache.state)
        value = custom
        now++
        assertEquals(AodConfig(), cache.read())
        cache.invalidate()
        assertEquals(custom, cache.read())
        assertEquals("ok", cache.state)
        assertEquals(3, stateChanges)
    }
}
