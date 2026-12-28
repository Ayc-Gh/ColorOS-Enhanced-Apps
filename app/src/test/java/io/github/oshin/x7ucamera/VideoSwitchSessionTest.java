// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import static io.github.oshin.x7ucamera.CameraOption.*;
import static io.github.oshin.x7ucamera.VideoSwitchSession.*;
import static org.junit.Assert.*;
import org.junit.Test;

public class VideoSwitchSessionTest {
    @Test public void exposureAloneDoesNotApplyTheEffectOrPersistAnything() {
        var s = new VideoSwitchSession();
        assertNull(s.read(LENS));
        assertNull(s.read(WB));
        assertFalse(s.update(LENS, "on"));
        s.activate(LOCK_LENS);
        assertEquals("off", s.read(LENS));
        assertNull(s.read(WB));
        assertFalse(s.update(WB, "on"));
        assertTrue(s.update(LENS, "on"));
        assertEquals("on", s.read(LENS));
        s.activate(LOCK_WB);
        s.activate(LOCK_LENS);
        assertEquals("on", s.read(LENS));
        assertEquals("off", s.read(WB));
        assertTrue(s.update(WB, "on"));
        assertTrue(s.update(LENS, null));
        assertEquals("off", s.read(LENS));
        assertEquals("on", s.read(WB));
        var fresh = new VideoSwitchSession();
        fresh.activate(LOCK_WB);
        assertNull(fresh.read(LENS));
        assertEquals("off", fresh.read(WB));
    }

    @Test public void unrelatedControlsStayNativeAndMalformedWritesNeverEscape() {
        var session = new VideoSwitchSession();
        assertNull(owner(null));
        assertNull(owner("pref_video_lock_wb"));
        assertEquals(LOCK_LENS, owner(LENS));
        assertEquals(LOCK_WB, owner(WB));
        assertThrows(IllegalArgumentException.class, () -> session.activate(FPS24));
        session.activate(LOCK_LENS);
        assertFalse(session.update(null, "on"));
        assertFalse(session.update("other", "on"));
        assertTrue(session.update(LENS, true));
        assertTrue(session.update(LENS, "ON"));
        assertEquals("off", session.read(LENS));
    }

    @Test public void failedBindingCanNeverExposeAnUnisolatedControlLater() {
        var gate = new NativeOptionGate(() -> fail("unexpected ownership"));
        gate.decline();
        assertFalse(gate.answer(false));
        assertTrue(gate.answer(true));
        assertEquals("unavailable", gate.state());
        var ready = new NativeOptionGate(() -> {});
        assertTrue(ready.answer(false));
        ready.decline();
        assertEquals("exposed", ready.state());
    }
}
