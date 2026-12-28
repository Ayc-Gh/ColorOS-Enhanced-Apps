// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import static org.junit.Assert.*;

public class GalleryReversePolicyTest {
    private static final String KEY = "is_support_reverse";
    private final GalleryReversePolicy policy = new GalleryReversePolicy();

    private Object menu(GalleryReversePolicy.Original original) throws Throwable {
        return policy.trim(() -> policy.flag(6, KEY, false, () -> policy.getter(original)));
    }

    @Test public void exactDevicePackageAndProcess() {
        String host = "com.coloros.gallery3d";
        assertTrue(GalleryReversePolicy.eligible("PHY110", host, host));
        assertFalse(GalleryReversePolicy.eligible("PHY110", host, host + ":memories"));
        assertFalse(GalleryReversePolicy.eligible("PHY110", "com.oplus.camera", host));
        assertFalse(GalleryReversePolicy.eligible("PHY110 ", host, host));
        assertFalse(GalleryReversePolicy.eligible(null, host, host));
        assertFalse(GalleryReversePolicy.eligible("PHY110", null, null));
        assertNotEquals(GalleryPolicy.KEY, GalleryReversePolicy.KEY);
    }

    @Test public void startsOffAndDoesNotRecord() throws Throwable {
        assertEquals(false, menu(() -> false));
        assertNull(policy.status());
        assertFalse(policy.inTrim());
    }

    @Test public void originalMissingGateRunsExactlyOnce() throws Throwable {
        policy.enable(true);
        AtomicInteger calls = new AtomicInteger();
        assertEquals(true, menu(() -> { calls.incrementAndGet(); return false; }));
        assertEquals(1, calls.get());
        assertEquals(Boolean.FALSE, policy.status().nativeSupport);
        assertTrue(policy.status().expanded);
        assertTrue(policy.status().queried);
        assertFalse(policy.inTrim());
    }

    @Test public void nativeSupportAndUnexpectedResultsAreUnchanged() throws Throwable {
        policy.enable(true);
        assertSame(Boolean.TRUE, menu(() -> Boolean.TRUE));
        assertTrue(policy.status().nativeSupport);
        assertFalse(policy.status().expanded);
        assertNull(menu(() -> null));
        Object other = new Object();
        assertSame(other, menu(() -> other));
    }

    @Test public void directGetterAndMissingCallerAreUnchanged() throws Throwable {
        policy.enable(true);
        assertEquals(false, policy.getter(() -> false));
        assertEquals(false, policy.trim(() -> policy.getter(() -> false)));
        assertEquals(false, policy.flag(6, KEY, false, () -> policy.getter(() -> false)));
        assertFalse(policy.status().queried);
    }

    @Test public void rejectsOtherConfigRequestsAndOtherDefaults() throws Throwable {
        policy.enable(true);
        for (Object[] args : new Object[][]{
                {6, null, false}, {6, "is_support_reverse_1", false},
                {6, GalleryPolicy.FEATURE, false}, {6, "is_authorize_access_ai_de_blur", false},
                {6, "is_realme_brand", false}, {6, KEY, true}, {6, KEY, null}, {2, KEY, false},
                {6L, KEY, false}, {null, KEY, false}}) {
            assertEquals(false, policy.trim(() -> policy.flag(args[0], args[1], args[2],
                    () -> policy.getter(() -> false))));
        }
        assertFalse(policy.status().queried);
    }

    @Test public void preservesNullAndRejectedServiceWithoutInventingGetterHit() throws Throwable {
        policy.enable(true);
        assertEquals(false, policy.trim(() -> policy.flag(6, KEY, false, () -> false)));
        assertTrue(policy.status().queried);
        assertNull(policy.status().nativeSupport);
        assertFalse(policy.status().expanded);
        assertNull(policy.trim(() -> policy.flag(6, KEY, false, () -> null)));
        assertEquals(false, policy.trim(() -> policy.flag(6, KEY, false, () -> {
            assertEquals(true, policy.getter(() -> false));
            return false;
        })));
        assertEquals(Boolean.FALSE, policy.status().nativeSupport);
        assertFalse(policy.status().expanded);
    }

    @Test public void reentrantWrongKeyAndRepeatGetterStayStock() throws Throwable {
        policy.enable(true);
        assertEquals(true, policy.trim(() -> policy.flag(6, KEY, false, () -> {
            assertEquals(false, policy.flag(6, "another_feature", false,
                    () -> policy.getter(() -> false)));
            assertEquals(false, policy.flag(6, KEY, false, () -> policy.getter(() -> false)));
            Object first = policy.getter(() -> false);
            assertEquals(false, policy.getter(() -> false));
            return first;
        })));
        assertFalse(policy.inTrim());
    }

    @Test public void exceptionsPropagateOnceAndRestoreOuterScope() throws Throwable {
        policy.enable(true);
        AtomicInteger calls = new AtomicInteger();
        IllegalStateException error = new IllegalStateException("stock");
        assertEquals(true, policy.trim(() -> {
            Throwable caught = assertThrows(IllegalStateException.class, () ->
                    menu(() -> { calls.incrementAndGet(); throw error; }));
            assertSame(error, caught);
            return policy.flag(6, KEY, false, () -> policy.getter(() -> false));
        }));
        assertEquals(1, calls.get());
        assertFalse(policy.inTrim());
        assertSame(error, assertThrows(IllegalStateException.class,
                () -> policy.trim(() -> { throw error; })));
        assertFalse(policy.inTrim());
    }

    @Test public void cannotCrossThreads() throws Throwable {
        policy.enable(true);
        assertEquals(true, policy.trim(() -> policy.flag(6, KEY, false, () -> {
            FutureTask<Object> other = new FutureTask<>(() -> {
                try { return policy.getter(() -> false); }
                catch (Throwable t) { throw new AssertionError(t); }
            });
            new Thread(other).start();
            assertEquals(false, other.get(5, TimeUnit.SECONDS));
            return policy.getter(() -> false);
        })));
    }

    @Test public void preferenceChangeInvalidatesInflightScopes() throws Throwable {
        policy.enable(true);
        assertEquals(false, menu(() -> {
            policy.enable(false);
            policy.enable(true);
            return false;
        }));
        assertFalse(policy.status().queried);
        assertEquals(true, menu(() -> false));
        policy.enable(false);
        assertNull(policy.status());
        assertEquals(false, menu(() -> false));
    }
}
