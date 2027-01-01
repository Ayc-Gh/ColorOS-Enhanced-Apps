// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import java.util.*;
import org.junit.Test;

import static io.github.oshin.windowcapture.KeyboardStyle.Option.*;
import static org.junit.Assert.*;

public final class KeyboardStyleTest {
    @Test public void legacyRadiusAndAppIdentityAreNotMigrated() {
        for (int px = 30; px <= 250; px += 10) {
            Map<String, Object> data = Map.of("keyboard_blur_radius", px,
                    "keyboard_blur_launcher_uids", Set.of("org.example.app:15565"),
                    "keyboard_blur_enabled", true, "keyboard_blur_packages", Set.of("org.example.app"));
            var style = KeyboardStyle.from(data);
            assertEquals(px, style.get(BLUR));
            assertEquals(Map.of("keyboard_blur_radius", px), style.snapshot());
            assertFalse(style.keys() || style.edges() || style.words() || style.material());
        }
    }

    @Test public void onlyOneSetOfSharedAppearanceKeys() {
        Set<String> keys = new HashSet<>();
        for (var option : values()) {
            assertTrue(keys.add(option.key));
            assertTrue(option.key.startsWith("keyboard_"));
            assertFalse(option.key.contains("dark") || option.key.contains("light_"));
        }
        assertEquals(16, keys.size());
        assertTrue(Collections.disjoint(keys, Set.of(Config.KEYBOARD_BLUR_PACKAGES,
                Config.KEYBOARD_BLUR_IDENTITIES, Config.KEYBOARD_BLUR_ENABLED, Config.LOG, Config.CAPTURE)));
        assertTrue(Collections.disjoint(keys, Set.of(Config.WINDOW_KEYS)));
    }

    @Test public void absentInvalidAndZeroAreDistinct() {
        for (var option : values()) {
            for (Object invalid : List.of(-1, -7, option.max + 1, Integer.MAX_VALUE, false, 1L, 1f, "1"))
                assertSame(KeyboardStyle.DEFAULT, KeyboardStyle.from(Map.of(option.key, invalid)));
            assertEquals(option == BLUR ? KeyboardStyle.NATIVE : 0, option.read(0));
            assertEquals(option.max, option.read(option.max));
            assertNull(KeyboardStyle.DEFAULT.optional(option));
        }
        assertEquals(0, KeyboardStyle.DEFAULT.with(KEY, 0).get(KEY));
        assertEquals(0xffffff, KeyboardStyle.DEFAULT.with(TEXT, 0xffffff).get(TEXT));
    }

    @Test public void externalRadiusChangeRetainsSeparateMaterialForRestore() {
        var radius = KeyboardStyle.DEFAULT.with(BLUR, 490);
        assertSame(KeyboardStyle.DEFAULT, radius.afterNativeRadiusChange());
        for (var tint : List.of(BASE, MATERIAL)) {
            var tinted = radius.with(tint, 0);
            var retained = tinted.afterNativeRadiusChange();
            assertEquals(KeyboardStyle.NATIVE, retained.get(BLUR));
            assertEquals(0, retained.get(tint));
            assertTrue(retained.material());
            assertSame(retained, retained.afterNativeRadiusChange());
            assertEquals(490, tinted.get(BLUR));
        }
    }

    @Test public void changingOneOptionCannotChangeAnother() {
        var original = KeyboardStyle.DEFAULT;
        for (var option : values()) original = original.with(option, option.max);
        assertEquals(16, original.snapshot().size());
        assertEquals(original, KeyboardStyle.from(original.snapshot()));
        for (var option : values()) {
            var reset = original.with(option, KeyboardStyle.NATIVE);
            assertFalse(reset.has(option));
            assertEquals(15, reset.snapshot().size());
            for (var other : values()) assertEquals(option == other ? -1 : other.max, reset.get(other));
        }
        assertEquals(16, original.snapshot().size());
    }

    @Test public void popupDefaultsFollowLegacyColorsWithoutAddingPreferences() {
        var nativeStyle = KeyboardStyle.DEFAULT;
        assertFalse(nativeStyle.hasPopupFill());
        assertEquals(-1, nativeStyle.popupText());
        assertEquals(0x4080afef, nativeStyle.popupFill(0x4080afef));
        var old = Map.of("keyboard_pressed_color", 0xaa2244, "keyboard_text_color", 0x667788,
                "keyboard_key_opacity", 0);
        var inherited = KeyboardStyle.from(old);
        assertTrue(inherited.hasPopupFill());
        assertEquals(0x40aa2244, inherited.popupFill(0x4080afef));
        assertEquals(0x667788, inherited.popupText());
        assertEquals(old, inherited.snapshot());
        var custom = inherited.with(POPUP_BACKGROUND, 0).with(POPUP_TEXT, 0xffffff).with(POPUP_OPACITY, 50);
        assertEquals(0x80000000, custom.popupFill(0x4080afef));
        assertEquals(0xffffff, custom.popupText());
        assertEquals(0xaa2244, custom.keyColor(true));
        assertEquals(0x667788, custom.get(TEXT));
        assertEquals(0x80aa2244, custom.with(POPUP_BACKGROUND, -1).popupFill(0x4080afef));
        assertEquals(0x40000000, custom.with(POPUP_OPACITY, -1).popupFill(0x4080afef));
        assertEquals(0x667788, custom.with(POPUP_TEXT, -1).popupText());
        assertEquals(inherited, custom.with(POPUP_BACKGROUND, -1).with(POPUP_TEXT, -1).with(POPUP_OPACITY, -1));
    }

    @Test public void popupOpacityIsIndependentAndPreservesNativeRgb() {
        for (int pct = 0; pct <= 100; pct++) {
            var fill = KeyboardStyle.DEFAULT.with(POPUP_OPACITY, pct);
            assertTrue(fill.hasPopupFill());
            assertEquals((Math.round(pct * 255f / 100f) << 24) | 0x012345, fill.popupFill(0x99012345));
            assertEquals(-1, fill.popupText());
            assertFalse(fill.keys() || fill.material() || fill.words() || fill.edges());
        }
        var caption = KeyboardStyle.DEFAULT.with(POPUP_TEXT, 0);
        assertEquals(0, caption.popupText());
        assertFalse(caption.hasPopupFill() || caption.keys());
        assertFalse(KeyboardStyle.DEFAULT.with(KEY, 0x123456).with(OPACITY, 25).hasPopupFill());
    }

    @Test public void visualDraftCannotChangeStoredStyle() {
        var live = KeyboardStyle.from(Map.of(BLUR.key, 170, MATERIAL.key, 0));
        var preview = live.with(BLUR, 499).with(PRESSED, 0x654321);
        assertNotEquals(live, preview);
        assertEquals(Map.of(BLUR.key, 170, MATERIAL.key, 0), live.snapshot());
        assertThrows(IllegalArgumentException.class, () -> live.with(OPACITY, 101));
        assertThrows(IllegalArgumentException.class, () -> live.with(BLUR, 0));
    }

    @Test public void materialChannelsPreserveCurrentThemeWhenNotOverridden() {
        for (int stock : new int[]{0xcce1e1e1, 0x990d0d0d, 0, 0xffffffff}) {
            var style = KeyboardStyle.DEFAULT;
            assertEquals(stock, KeyboardDrawing.material(stock, style));
            for (int color : new int[]{0, 0xffffff, 0x003eff, 0x128044}) {
                var tinted = style.with(BASE, color);
                assertEquals((stock & 0xff000000) | color, KeyboardDrawing.material(stock, tinted));
                for (int pct = 0; pct <= 100; pct++) {
                    int a = Math.round((100 - pct) * 2.55f) << 24;
                    assertEquals(a | color, KeyboardDrawing.material(stock, tinted.with(MATERIAL, pct)));
                    assertEquals(a | (stock & 0xffffff), KeyboardDrawing.material(stock, style.with(MATERIAL, pct)));
                }
            }
        }
    }

    @Test public void normalAndPressedAreSeparateEvenWhenOnlyOneIsCustomized() {
        var normal = KeyboardStyle.DEFAULT.with(KEY, 0x102030);
        assertEquals(0x102030, normal.keyColor(false));
        assertEquals(-1, normal.keyColor(true));
        var pressed = KeyboardStyle.DEFAULT.with(PRESSED, 0xffffff);
        assertEquals(-1, pressed.keyColor(false));
        assertEquals(0xffffff, pressed.keyColor(true));
        assertEquals(0x80102030, KeyboardStyle.rgb(0x80ffffff, normal.keyColor(false)));
        assertEquals(0x80ffffff, KeyboardStyle.rgb(0x80ffffff, normal.keyColor(true)));
    }

    @Test public void customizingOnlyOneTextChannelLeavesAllOthersNative() {
        for (var selected : List.of(TEXT, ICON, FIRST, CANDIDATE, PINYIN)) {
            var custom = KeyboardStyle.DEFAULT.with(selected, 0);
            assertTrue(custom.has(selected));
            assertEquals(selected == TEXT || selected == ICON, custom.keys());
            assertEquals(!custom.keys(), custom.words());
            assertFalse(custom.material() || custom.edges());
            for (var other : values()) if (selected != other) assertNull(custom.optional(other));
        }
    }

    @Test public void effectEndpointsAndAlphaRounding() {
        assertEquals(0, KeyboardStyle.alpha(0));
        assertEquals(128, KeyboardStyle.alpha(50));
        assertEquals(255, KeyboardStyle.alpha(100));
        assertEquals(500, SHADOW.max);
        assertEquals(500, HIGHLIGHT.max);
        for (int i = 0; i <= 500; i++) {
            var style = KeyboardStyle.DEFAULT.with(SHADOW, i).with(HIGHLIGHT, 500 - i);
            assertTrue(style.edges());
            assertFalse(style.material() || style.keys() || style.words());
        }
    }
}
