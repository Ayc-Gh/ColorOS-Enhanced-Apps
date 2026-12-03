// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import org.junit.Test;

import static org.junit.Assert.*;

public final class GpuSessionStateTest {
    @Test public void preparingWithoutSubmittingDoesNotRetainASurface() {
        var route = new GpuSessionState();
        route.prepare();
        assertNull(route.ready());
        route.retire();
        assertTrue(route.canDispose());
        assertNull(route.submit());
    }

    @Test public void synchronousRejectionReleasesItsSubmissionExactlyOnce() {
        var route = new GpuSessionState();
        var rejected = route.submit();
        assertNull(route.ready());
        assertTrue(route.finish(rejected));
        assertFalse(route.finish(rejected));
        route.configured(rejected);
        assertNull(route.ready());
        route.retire();
        assertTrue(route.canDispose());
    }

    @Test public void staleCallbacksCannotAuthorizeOrInvalidateANewerCapture() {
        var route = new GpuSessionState();
        var first = route.submit();
        route.configured(first);
        assertSame(first, route.ready());
        var second = route.submit();
        route.configured(first);
        assertNull(route.ready());
        route.configured(second);
        assertFalse(route.finish(first));
        assertSame(second, route.ready());
        assertTrue(route.finish(second));
        assertNull(route.ready());
    }

    @Test public void replacementAndRetirementWaitForTheActualClosingCallback() {
        var route = new GpuSessionState();
        var active = route.submit();
        route.configured(active);
        route.supersede(active);
        assertNull(route.ready());
        route.retire();
        assertFalse(route.canDispose());
        assertFalse(route.finish(active));
        assertTrue(route.canDispose());
    }

    @Test public void rejectedCurrentRouteWaitsForOlderCameraUsersBeforeDisposing() {
        var route = new GpuSessionState();
        var older = route.submit();
        var current = route.submit();
        assertTrue(route.reject(current));
        assertTrue(route.retired());
        assertNull(route.submit());
        assertFalse(route.canDispose());
        assertFalse(route.reject(current));
        assertFalse(route.finish(older));
        assertTrue(route.canDispose());
    }

    @Test public void failureFromASupersededSubmissionCannotRetireTheNewerRoute() {
        var route = new GpuSessionState();
        var stale = route.submit();
        var newest = route.submit();
        route.configured(newest);
        assertFalse(route.reject(stale));
        assertFalse(route.retired());
        assertSame(newest, route.ready());
    }

    @Test public void aFailedPreparationCannotRetireTheSameSurfaceAfterItIsReused() {
        var route = new GpuSessionState();
        long first = route.prepare();
        long replacement = route.prepare();
        assertFalse(route.abandon(first));
        var configured = route.submit();
        assertNotNull(configured);
        assertTrue(route.abandon(replacement));
        assertFalse(route.canDispose());
        route.finish(configured);
        assertTrue(route.canDispose());
    }
}
