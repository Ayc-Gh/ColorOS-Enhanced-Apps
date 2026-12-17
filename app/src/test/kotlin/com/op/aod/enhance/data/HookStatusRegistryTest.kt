package com.op.aod.enhance.data

import org.junit.Assert.*
import org.junit.Test

class HookStatusRegistryTest {
    @Test fun laterPackageCallbackCannotDisableAWorkingFeature() {
        val r = HookStatusRegistry()
        assertTrue(r.claimInstallation())
        val key = "Duration.NativeTimeout"
        r.begin(key)
        r.registered(key, "timer", "DozeService")
        r.seal(key)
        r.hit(key, "timer")
        if (r.claimInstallation()) r.failed(key, "second loader cannot resolve DozeService")
        assertTrue(r.ready(key))
        val status = r.snapshot().single()
        assertEquals("loaded", status.state)
        assertEquals(setOf("timer"), status.hits)
        assertTrue(status.failures.isEmpty())
        // A legitimate failure from the active installation must still disable it.
        r.failed(key, "native timeout missing")
        assertFalse(r.ready(key))
    }

    @Test fun oneInstallerPerRegistryEvenWhenCallbacksRace() {
        val r = HookStatusRegistry()
        val winners = java.util.concurrent.atomic.AtomicInteger()
        val start = java.util.concurrent.CountDownLatch(1)
        val threads = List(8) {
            kotlin.concurrent.thread {
                start.await()
                if (r.claimInstallation()) winners.incrementAndGet()
            }
        }
        start.countDown()
        threads.forEach { it.join() }
        assertEquals(1, winners.get())
        assertTrue(HookStatusRegistry().claimInstallation())
    }

    @Test fun swallowedFailureCannotReportSuccessWithoutARegisteredPath() {
        val r = HookStatusRegistry(); r.begin("brightness")
        assertEquals("unavailable", r.snapshot().single().state)
    }
    @Test fun obsoleteAbsentAlternativeDoesNotHideWorkingModernPaths() {
        val r = HookStatusRegistry(); r.begin("tap"); r.skipped("tap", "obsolete")
        r.registered("tap", "normal", "modern path")
        assertEquals("loaded", r.snapshot().single().state)
        r.failed("tap", "present but unsupported")
        assertEquals("failed", r.snapshot().single().state)
        r.seal("tap");assertFalse(r.ready("tap"))
    }
    @Test fun hooksStayNativeUntilFeatureInstallationCompletes(){
        val r=HookStatusRegistry();r.registered("feature","id","path");assertFalse(r.ready("feature"));r.seal("feature");assertTrue(r.ready("feature"))
    }
    @Test fun snapshotsKeepRegistrationSeparateFromHitsAndDoNotChangeRetroactively() {
        val r = HookStatusRegistry(); r.registered("tap", "normal", "path")
        val old = r.snapshot().single(); assertTrue(old.hits.isEmpty())
        r.hit("tap", "normal"); assertEquals(setOf("normal"), r.snapshot().single().hits)
        assertTrue(old.hits.isEmpty())
    }
}
