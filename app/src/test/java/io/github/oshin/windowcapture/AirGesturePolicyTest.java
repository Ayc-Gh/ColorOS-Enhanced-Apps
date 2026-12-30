// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;
import org.junit.Test;
import static org.junit.Assert.*;

public class AirGesturePolicyTest {
    private static final String[] UI={"oplus.software.aon_gestureui_side_enable","oplus.software.aon_gestureui_enable","oplus.software.aon_gesture_press","oplus.software.aon_gesture_control_enable"};
    @Test public void exposesOemControlsInGestureHost(){for(String name:UI)assertTrue(name,AirGesturePolicy.expose(true,"com.oplus.gesture",name));}
    @Test public void disabledRestoresEveryNativeDecision(){for(String name:UI)assertFalse(name,AirGesturePolicy.expose(false,"com.oplus.gesture",name));}
    @Test public void doesNotChangeAonServiceEvenForAllowedControl(){for(String name:UI)assertFalse(name,AirGesturePolicy.expose(true,"com.aiunit.aon",name));}
    @Test public void neverSelectsIncompatibleHardwareEngines(){for(String name:new String[]{"oplus.software.aon_sensorhub_enable","oplus.software.aon_explorer_enable"})assertFalse(name,AirGesturePolicy.expose(true,"com.oplus.gesture",name));}
    @Test public void preservesUnrelatedAndNativeCallFeatures(){for(String name:new String[]{"oplus.software.aon_phone_enable","oplus.software.aon_phone_mute","oplus.software.aon_enable","oplus.software.aon_gestureui_enable_extra","","unrelated"})assertFalse(name,AirGesturePolicy.expose(true,"com.oplus.gesture",name));}
    @Test public void rejectsUnknownHostAndNull(){assertFalse(AirGesturePolicy.expose(true,null,UI[0]));assertFalse(AirGesturePolicy.expose(true,"com.oplus.gesture.ui",UI[0]));assertFalse(AirGesturePolicy.expose(true,"com.oplus.gesture",null));}

    // mb.f.d still checks the host's own AON capability after asking hasFeature().
    public static class Settings {
        public static boolean a,b,c,d,e,f,g,h,i,j,k,l,m;
        static boolean menu(boolean enabled, boolean nativeUi) {
            if (!c) {
                d = (nativeUi || AirGesturePolicy.expose(enabled, AirGesturePolicy.PACKAGE, UI[1])) && b;
                c = true;
            }
            return d;
        }
        static boolean press(boolean enabled) {
            if (!l) {
                m = AirGesturePolicy.expose(enabled, AirGesturePolicy.PACKAGE, UI[2]);
                l = true;
            }
            return m;
        }
    }

    @Test public void hotToggleRechecksNativeMenuWithoutOverwritingDecisions() throws Exception {
        var cache = new AirGesturePolicy.MenuCache(Settings.class);
        Settings.a = Settings.b = Settings.e = Settings.f = Settings.g = Settings.i = true;
        Settings.c = Settings.l = false;
        assertTrue(Settings.menu(true, false));
        assertTrue(Settings.press(true));
        assertTrue(Settings.menu(false, false)); // Warm OEM results without invalidation.
        assertTrue(Settings.press(false));
        cache.invalidate();
        assertFalse(Settings.c || Settings.e || Settings.l);
        assertTrue(Settings.d && Settings.f && Settings.m);
        assertTrue(Settings.a && Settings.b && Settings.g && Settings.i);
        assertFalse(Settings.menu(false, false));
        assertFalse(Settings.press(false));
        cache.invalidate();
        assertTrue(Settings.menu(true, false));
        assertTrue(Settings.press(true));
        cache.invalidate();
        assertTrue(Settings.menu(false, true));
        Settings.b = false;
        cache.invalidate();
        assertFalse(Settings.menu(true, false));
    }

    public static class ChangedSettings {
        public static boolean c,d,e,f,l;
        public static int m;
    }

    @Test public void mismatchedCacheLayoutIsRejectedBeforeAnyWrite() {
        ChangedSettings.c = ChangedSettings.e = ChangedSettings.l = true;
        assertThrows(NoSuchFieldException.class, () -> new AirGesturePolicy.MenuCache(ChangedSettings.class));
        assertTrue(ChangedSettings.c && ChangedSettings.e && ChangedSettings.l);
    }
}
