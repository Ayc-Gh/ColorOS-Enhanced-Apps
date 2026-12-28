// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import static io.github.oshin.x7ucamera.VideoBackupScope.Step.*;
import static org.junit.Assert.*;

import io.github.oshin.x7ucamera.VideoBackupScope.Call;
import io.github.oshin.x7ucamera.VideoBackupScope.Step;
import java.util.concurrent.FutureTask;
import org.junit.Test;

public class VideoBackupScopeTest {
    private final VideoBackupScope<Object> scope = new VideoBackupScope<>();
    private final Object session = new Object();
    private final Object presenter = new Object();
    private final Object key = new Object();

    private Object effects(Object target, Call read) throws Throwable {
        return scope.enter(EFFECTS, s -> s == target, () -> {
            assertSame(presenter, scope.resolve(PRESENTER, (s, p) -> p == presenter, () -> presenter));
            return scope.enter(FILTER, s -> s == target, () ->
                    scope.enter(MODEL, s -> s == target, () ->
                            scope.enter(INDEX, s -> s == target, () -> {
                                assertSame(key, scope.resolve(KEY, (s, k) -> k == key, () -> key));
                                return read.run();
                            })));
        });
    }

    @Test public void onlyFirstReadInFirstEffectDecision() throws Throwable {
        assertEquals(false, effects(session, () -> scope.take(session)));
        Object marker = new Object();
        assertSame(marker, scope.save(session, () -> {
            assertFalse(scope.take(session));
            assertSame(marker, effects(session, () -> {
                assertTrue(scope.take(session));
                assertFalse(scope.take(session));
                return marker;
            }));
            assertEquals(false, effects(session, () -> scope.take(session)));
            return marker;
        }));
        assertFalse(scope.active());
    }

    @Test public void aDifferentBindingCannotAcquireOrReuseTheRead() throws Throwable {
        var equal = new String("session");
        scope.save(equal, () -> effects(equal, () -> {
            assertFalse(scope.take(new String("session")));
            assertFalse(scope.take(equal));
            return null;
        }));
        assertEquals(false, scope.save(equal, () -> effects(session, () -> scope.take(equal))));
    }

    @Test public void rejectedOrMissingStepsDoNotGrantAccess() throws Throwable {
        Step[] steps = {EFFECTS, PRESENTER, FILTER, MODEL, INDEX, KEY};
        for (Step lost : steps) {
            for (boolean omit : new boolean[]{true, false}) {
                assertEquals(false, scope.save(session, () -> trace(steps, 0, lost, omit)));
            }
        }
    }

    private Object trace(Step[] steps, int i, Step lost, boolean omit) throws Throwable {
        if (i == steps.length) return scope.take(session);
        Step step = steps[i];
        Call next = () -> trace(steps, i + 1, lost, omit);
        if (omit && step == lost) return next.run();
        if (step == PRESENTER || step == KEY) {
            scope.resolve(step, (s, r) -> step != lost, () -> key);
            return next.run();
        }
        return scope.enter(step, s -> step != lost, next);
    }

    @Test public void missingPresenterStopsTheDecisionEvenIfALaterLookupSucceeds() throws Throwable {
        scope.save(session, () -> scope.enter(EFFECTS, s -> true, () -> {
            assertNull(scope.resolve(PRESENTER, (s, v) -> true, () -> null));
            assertSame(presenter, scope.resolve(PRESENTER, (s, v) -> true, () -> presenter));
            assertEquals(false, trace(new Step[]{FILTER, MODEL, INDEX, KEY}, 0, null, false));
            return null;
        }));
    }

    @Test public void nestedCallsCannotBorrowOrDiscardTheParentRead() throws Throwable {
        var child = new Object();
        scope.save(session, () -> effects(session, () -> {
            assertEquals(false, scope.save(null, () -> scope.take(session)));
            assertEquals(false, effects(session, () -> scope.take(session)));
            assertEquals(true, scope.save(child, () -> effects(child, () -> scope.take(child))));
            assertTrue(scope.take(session));
            return null;
        }));
        assertFalse(scope.active());
    }

    @Test public void exceptionRestoresParentAndPropagatesUnchanged() throws Throwable {
        var failure = new Exception();
        try {
            scope.save(session, () -> effects(session, () -> {
                try {
                    scope.save(new Object(), () -> { throw failure; });
                    fail();
                } catch (Exception original) {
                    assertSame(failure, original);
                }
                assertTrue(scope.take(session));
                throw failure;
            }));
            fail();
        } catch (Exception original) {
            assertSame(failure, original);
        }
        assertFalse(scope.active());
        assertFalse(scope.take(session));
    }

    @Test public void onlyAnUnchangedConfirmedStockIndexSurvivesWithdrawal() throws Throwable {
        for (int value : new int[]{-1, 0, 1, 20, 23}) {
            scope.save(session, () -> effects(session, () -> {
                scope.confirm(session, value);
                assertFalse(scope.stockResult(session, value, 20));
                assertFalse(scope.confirmed(session));
                assertTrue(scope.take(session));
                scope.confirm(session, value);
                assertTrue(scope.confirmed(session));
                assertFalse(scope.confirmed(new Object()));
                assertEquals(value >= 0 && value < 20, scope.stockResult(session, value, 20));
                assertFalse(scope.stockResult(new Object(), value, 20));
                assertFalse(scope.stockResult(session, value + 1, 20));
                return null;
            }));
            assertFalse(scope.stockResult(session, value, 20));
        }
    }

    private Object panel(Integer stored, int index, Object group, Object query, Call check) throws Throwable {
        return scope.save(session, () -> scope.enter(EFFECTS, s -> true, () -> {
            scope.resolve(PRESENTER, (s, who) -> who == presenter, () -> presenter);
            scope.enter(FILTER, s -> true, () ->
                    scope.enter(MODEL, s -> true, () ->
                            scope.enter(INDEX, s -> true, () -> {
                                scope.resolve(KEY, (s, value) -> value == key, () -> key);
                                if (stored != null) {
                                    assertTrue(scope.take(session));
                                    scope.confirm(session, stored);
                                }
                                return index;
                            })));
            assertSame(group, scope.resolve(ROOT, (s, view) -> true, () -> group));
            return scope.group(query, check);
        }));
    }

    @Test public void ignoresOnlyTheSharedFilterPageDuringTheOriginalImageCheck() throws Throwable {
        Object group = new Object();
        Call child = () -> scope.child((s, view) -> s == session && view == group, () -> true);
        assertEquals(true, child.run());
        assertEquals(false, panel(0, 0, group, group, child));
        assertEquals(true, panel(null, 0, group, group, child));
        assertEquals(true, panel(1, 0, group, group, child));
        assertEquals(true, panel(0, 1, group, group, child));
        assertEquals(true, panel(0, 0, group, new Object(), child));
        assertEquals(true, panel(0, 0, group, group, () -> scope.child((s, view) -> false, () -> true)));
        assertEquals(false, panel(0, 0, group, group, () -> scope.child((s, view) -> false, () -> false)));
        assertEquals(true, child.run());
    }

    @Test public void nestedOrRepeatedChildChecksKeepTheirOriginalAnswers() throws Throwable {
        Object group = new Object();
        Call child = () -> scope.child((s, view) -> true, () -> true);
        panel(0, 0, group, group, () -> {
            assertEquals(true, scope.save(null, child));
            assertEquals(true, scope.group(new Object(), child));
            assertEquals(false, scope.child((s, view) -> true, child));
            assertEquals(true, child.run());
            return null;
        });
        assertFalse(scope.active());
    }

    @Test public void failingPanelCallCannotLeakIntoOrdinaryMenuQueries() throws Throwable {
        Object group = new Object();
        var error = new IllegalStateException();
        try {
            panel(0, 0, group, group, () -> { throw error; });
            fail();
        } catch (IllegalStateException e) {
            assertSame(error, e);
        }
        assertFalse(scope.active());
        assertEquals(true, scope.child((s, view) -> true, () -> true));
    }

    @Test public void readPermissionIsThreadConfined() throws Throwable {
        scope.save(session, () -> effects(session, () -> {
            var other = new FutureTask<>(() -> scope.active() || scope.take(session));
            new Thread(other).start();
            assertFalse(other.get(5, java.util.concurrent.TimeUnit.SECONDS));
            assertTrue(scope.take(session));
            return null;
        }));
    }
}
