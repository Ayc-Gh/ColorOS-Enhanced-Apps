// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import static io.github.oshin.x7ucamera.RearPalmGate.*;
import static org.junit.Assert.*;

import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;

public class RearPalmGateTest {
    private final RearPalmGate gate = new RearPalmGate();
    private final Object presenter = new Object(), mode = new Object();

    private Object configure(boolean stock) throws Throwable {
        return gate.preview(presenter, mode, () -> gate.check(presenter, () ->
                gate.support(mode, SWITCH, () -> gate.answer(PRODUCT, stock))));
    }

    private Object consume(Object p, Object m) throws Throwable {
        return gate.consume(p, m, () -> gate.answer(PRODUCT, false));
    }

    @Test public void onlyValidSetupArmsThisPresenter() throws Throwable {
        assertEquals("pending", gate.state());
        assertEquals(false, consume(presenter, mode));
        assertEquals(true, configure(false));
        assertEquals("configured", gate.state());
        assertEquals(true, consume(presenter, mode));
        assertEquals(false, consume(new Object(), mode));
        assertEquals(false, consume(presenter, new Object()));
        assertEquals(false, consume(presenter, null));
        assertEquals(false, consume(null, mode));
        assertEquals(false, gate.answer(PRODUCT, false));
        gate.clear();
        assertEquals(false, consume(presenter, mode));
        assertEquals("previous", gate.state());
    }

    @Test public void historyAfterPauseDoesNotGrantAnotherPreviewOrCallback() throws Throwable {
        assertEquals(true, configure(false));
        gate.clear();
        gate.clear();
        assertEquals("previous", gate.state());
        assertEquals(false, gate.preview(presenter, null, () -> gate.answer(PRODUCT, false)));
        assertEquals(false, consume(presenter, mode));
        assertEquals(true, configure(false));
        assertEquals(true, consume(presenter, mode));
    }

    @Test public void aPositiveProductFlagCannotConfirmARejectedRequest() throws Throwable {
        for (boolean stock : new boolean[]{false, true}) {
            assertEquals(false, gate.preview(presenter, mode, () -> gate.check(presenter, () -> {
                assertEquals(true, gate.support(mode, SWITCH, () -> gate.answer(PRODUCT, stock)));
                return false;
            })));
            assertEquals("rejected", gate.state());
            assertEquals(false, consume(presenter, mode));
        }
    }

    @Test public void stockModesNeverArmOrOverride() throws Throwable {
        assertEquals(true, configure(true));
        assertEquals("stock", gate.state());
        assertEquals(false, consume(presenter, mode));
        // An earlier OEM branch can already support gesture capture without reading PRODUCT.
        gate.preview(presenter, mode, () -> gate.check(presenter, () -> true));
        assertEquals("stock", gate.state());
        assertEquals(false, consume(presenter, mode));
        assertEquals(true, gate.answer(PRODUCT, true));
    }

    @Test public void noPromotionOutsidePreciseCallPath() throws Throwable {
        assertEquals(false, gate.support(mode, SWITCH, () -> gate.answer(PRODUCT, false)));
        assertEquals(false, gate.check(presenter, () ->
                gate.support(mode, SWITCH, () -> gate.answer(PRODUCT, false))));
        gate.preview(presenter, mode, () -> {
            assertEquals(false, gate.answer(PRODUCT, false));
            assertEquals(false, gate.check(new Object(), () ->
                    gate.support(mode, SWITCH, () -> gate.answer(PRODUCT, false))));
            return gate.check(presenter, () -> {
                assertEquals(false, gate.support(new Object(), SWITCH, () -> gate.answer(PRODUCT, false)));
                assertEquals(false, gate.support(mode, "pref_camera_gesture_shutter_toast",
                        () -> gate.answer(PRODUCT, false)));
                return gate.support(mode, SWITCH, () -> {
                    assertEquals(false, gate.answer("com.oplus.support.night.gesture_shutter", false));
                    assertNull(gate.answer(PRODUCT, null));
                    assertEquals(0, gate.answer(PRODUCT, 0));
                    return false;
                });
            });
        });
        assertEquals(false, consume(presenter, mode));
    }

    @Test public void nullModeAndRejectedFinalDecisionRemainStock() throws Throwable {
        assertEquals(false, gate.preview(presenter, null, () -> gate.check(presenter, () ->
                gate.support(mode, SWITCH, () -> gate.answer(PRODUCT, false)))));
        assertEquals(false, gate.preview(presenter, mode, () -> gate.check(presenter, () -> {
            assertEquals(true, gate.support(mode, SWITCH, () -> gate.answer(PRODUCT, false)));
            return false;
        })));
        assertEquals(false, consume(presenter, mode));
    }

    @Test public void crossThreadAndSupersededCallsCannotInheritPermission() throws Throwable {
        gate.preview(presenter, mode, () -> gate.check(presenter, () -> gate.support(mode, SWITCH, () -> {
            FutureTask<Object> unrelated = new FutureTask<>(() -> gate.answer(PRODUCT, false));
            new Thread(unrelated).start();
            assertEquals(false, unrelated.get());
            return gate.answer(PRODUCT, false);
        })));
        assertEquals(false, gate.consume(presenter, mode, () -> {
            configure(false);
            return gate.answer(PRODUCT, false);
        }));
        assertEquals(false, gate.preview(presenter, mode, () -> gate.check(presenter, () ->
                gate.support(mode, SWITCH, () -> {
                    gate.clear();
                    return gate.answer(PRODUCT, false);
                }))));
        assertEquals(false, consume(presenter, mode));
    }

    @Test public void failedHostCallIsPropagatedExactlyOnceAndDisarms() throws Throwable {
        configure(false);
        var count = new AtomicInteger();
        var expected = new IllegalStateException("OEM");
        try {
            gate.preview(presenter, mode, () -> gate.check(presenter, () -> gate.support(mode, SWITCH, () -> {
                count.incrementAndGet();
                assertEquals(true, gate.answer(PRODUCT, false));
                throw expected;
            })));
            fail();
        } catch (IllegalStateException failure) {
            assertSame(expected, failure);
        }
        assertEquals(1, count.get());
        assertEquals(false, gate.answer(PRODUCT, false));
        assertEquals(false, consume(presenter, mode));
        assertEquals(true, configure(false));
    }

    @Test public void lateMismatchPermanentlyFallsBack() throws Throwable {
        configure(false);
        gate.disable();
        assertEquals(false, consume(presenter, mode));
        assertEquals(false, configure(false));
        assertEquals(true, configure(true));
        assertEquals("unavailable", gate.state());
    }

    @Test public void repeatedQueriesAreNotGeneralConfigurationOverrides() throws Throwable {
        configure(false);
        gate.consume(presenter, mode, () -> {
            assertEquals(true, gate.answer(PRODUCT, false));
            assertEquals(false, gate.answer(PRODUCT, false));
            return null;
        });
        assertEquals(false, gate.answer(PRODUCT, false));
    }
}
