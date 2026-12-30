// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/** Expose OEM gesture controls without changing any recognition-engine feature. */
public final class AirGesturePolicy {
    public static final String PACKAGE="com.oplus.gesture";
    static final String MENU="oplus.software.aon_gestureui_enable";
    private AirGesturePolicy() {}
    public static boolean expose(boolean enabled,String packageName,String feature) {
        if(!enabled||!PACKAGE.equals(packageName)||feature==null)return false;
        return switch(feature) {
            case "oplus.software.aon_gestureui_side_enable",
                 MENU,
                 "oplus.software.aon_gesture_press",
                 "oplus.software.aon_gesture_control_enable" -> true;
            default -> false;
        };
    }

    /** mb.f caches (queried, result) pairs for menu, side and press respectively.
     * Leave every result and the separate native AON/phone checks untouched. */
    static final class MenuCache {
        private final Field menu, side, press;

        MenuCache(Class<?> settings) throws NoSuchFieldException {
            menu = flag(settings, "c", "d");
            side = flag(settings, "e", "f");
            press = flag(settings, "l", "m");
        }

        private static Field flag(Class<?> owner, String queried, String result) throws NoSuchFieldException {
            Field flag = owner.getDeclaredField(queried);
            for (Field field : new Field[]{flag, owner.getDeclaredField(result)}) {
                int modifiers = field.getModifiers();
                if (field.getType() != boolean.class || !Modifier.isStatic(modifiers)
                        || !Modifier.isPublic(modifiers) || Modifier.isFinal(modifiers)) {
                    throw new NoSuchFieldException(field.getName());
                }
            }
            return flag;
        }

        void invalidate() throws IllegalAccessException {
            menu.setBoolean(null, false);
            side.setBoolean(null, false);
            press.setBoolean(null, false);
        }
    }
}
