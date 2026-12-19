// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import static org.junit.Assert.*;

public class WindowListScopeTest {
    private static final String APP = "example.sample", PAGE = APP + "/.Main";
    private final WindowListScope scope = new WindowListScope();
    private final AtomicInteger applied = new AtomicInteger();

    private Object blocked(String pkg, String page, Object... readings) throws Throwable {
        return scope.check(pkg, page, () -> {
            for (Object value : readings) scope.observeSwitch(value);
            return true;
        }, applied::incrementAndGet);
    }

    @Test public void changesOnlyAnObservedBlockForTheCurrentTarget() throws Throwable {
        assertEquals(true, scope.support(true, APP, PAGE, 0, () -> {
            assertEquals(true, blocked("example.other", PAGE, true));
            assertEquals(true, blocked(APP, APP + "/.Other", true));
            assertEquals(false, blocked(APP, PAGE, true));
            return true;
        }));
        assertEquals(1, applied.get());
        assertEquals(true, blocked(APP, PAGE, true));
        assertEquals(1, applied.get());
    }

    @Test public void acceptsNativePackageOnlyAndComponentFormats() throws Throwable {
        for (String page : new String[]{null, "", APP, PAGE, APP + "/example.sample.Home"}) {
            assertEquals(false, scope.support(true, APP, page, 10, () -> blocked(APP, page, true)));
        }
        assertEquals(5, applied.get());
    }

    @Test public void disabledOrMissingOrAmbiguousSwitchCannotRelaxTheList() throws Throwable {
        scope.support(true, APP, PAGE, 0, () -> {
            scope.observeSwitch(true);
            assertEquals(true, blocked(APP, PAGE));
            assertEquals(true, blocked(APP, PAGE, false));
            assertEquals(true, blocked(APP, PAGE, "true"));
            assertEquals(true, blocked(APP, PAGE, (Object)null));
            assertEquals(true, blocked(APP, PAGE, false, true));
            assertEquals(true, blocked(APP, PAGE, true, false));
            return false;
        });
        assertEquals(0, applied.get());
    }

    @Test public void unrelatedAndNativeEarlyReturnsAreIntact() throws Throwable {
        assertEquals(false, scope.support(true, APP, PAGE, 0, () -> false));
        assertEquals(true, scope.support(false, APP, PAGE, 0, () -> blocked(APP, PAGE, true)));
        assertEquals(false, scope.support(true, APP, PAGE, 0, () -> scope.check(APP, PAGE, () -> {
            scope.observeSwitch(true);
            return false;
        }, applied::incrementAndGet)));
        assertEquals(0, applied.get());
    }

    @Test public void rejectsInvalidTargetsAndSystemSurfaces() throws Throwable {
        for (String pkg : new String[]{null, "", " ", "android", "com.android.systemui",
                "com.android.launcher", "com.oplus.launcher", "com.android.settings",
                "com.android.permissioncontroller", "com.android.cellbroadcastreceiver.module"}) {
            assertEquals(pkg, true, scope.support(true, pkg, null, 0, () -> blocked(pkg, null, true)));
        }
        for (String name : new String[]{"other.app/.Main", APP + "/", APP + "//.Main"})
            assertEquals(true, scope.support(true, APP, name, 0, () -> blocked(APP, name, true)));
        assertEquals(true, scope.support(true, APP, PAGE, -1, () -> blocked(APP, PAGE, true)));
        assertEquals(0, applied.get());
    }

    @Test public void nestedCallsHaveIndependentSwitchObservations() throws Throwable {
        scope.support(true, APP, PAGE, 0, () -> {
            assertEquals(true, scope.check(APP, PAGE, () -> {
                assertEquals(true, blocked(APP, PAGE, true));
                assertEquals(true, scope.support(false, APP, PAGE, 0, () -> blocked(APP, PAGE, true)));
                assertEquals(false, scope.support(true, "other", null, 0, () -> blocked("other", null, true)));
                return true;
            }, applied::incrementAndGet));
            assertEquals(false, blocked(APP, PAGE, true));
            assertEquals(true, blocked(APP, PAGE));
            return false;
        });
        assertEquals(2, applied.get());
    }

    @Test public void throwsAndOtherThreadsCannotLeakARelease() throws Throwable {
        assertThrows(IllegalArgumentException.class, () -> scope.support(true, APP, PAGE, 0, () -> {
            assertThrows(IllegalStateException.class, () -> scope.check(APP, PAGE, () -> {
                scope.observeSwitch(true);
                throw new IllegalStateException();
            }, applied::incrementAndGet));
            assertEquals(true, blocked(APP, PAGE));
            assertEquals(true, scope.check(APP, PAGE, () -> {
                CompletableFuture.runAsync(() -> scope.observeSwitch(true)).get();
                return true;
            }, applied::incrementAndGet));
            throw new IllegalArgumentException();
        }));
        assertEquals(true, blocked(APP, PAGE, true));
        assertEquals(0, applied.get());
    }
}
