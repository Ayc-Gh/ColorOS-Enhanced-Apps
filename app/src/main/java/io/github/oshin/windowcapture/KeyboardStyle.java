// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/** One theme-independent snapshot. Absence is native. Zero and RGB black are real values. */
final class KeyboardStyle {
    static final int NATIVE = -1;
    static final int RGB = 0x00ffffff;

    enum Option {
        BLUR(Config.KEYBOARD_BLUR_RADIUS, KeyboardBlurPolicy.MAX_RADIUS),
        MATERIAL("keyboard_material_transparency", 100),
        OPACITY("keyboard_key_opacity", 100),
        HIGHLIGHT("keyboard_key_highlight", 500),
        SHADOW("keyboard_key_shadow", 500),
        BASE("keyboard_base_color", RGB),
        TEXT("keyboard_text_color", RGB),
        ICON("keyboard_icon_color", RGB),
        KEY("keyboard_key_color", RGB),
        PRESSED("keyboard_pressed_color", RGB),
        PINYIN("keyboard_pinyin_color", RGB),
        CANDIDATE("keyboard_candidate_color", RGB),
        FIRST("keyboard_first_candidate_color", RGB),
        POPUP_BACKGROUND("keyboard_popup_background_color", RGB),
        POPUP_TEXT("keyboard_popup_text_color", RGB),
        POPUP_OPACITY("keyboard_popup_opacity", 100);

        final String key;
        final int max;
        Option(String key, int max) { this.key = key; this.max = max; }
        int read(Object raw) {
            return raw instanceof Integer value && value >= (this == BLUR ? KeyboardBlurPolicy.MIN_RADIUS : 0) && value <= max ? value : NATIVE;
        }
        boolean color() { return max == RGB; }
    }

    private static final Option[] OPTIONS = Option.values();
    static final KeyboardStyle DEFAULT = new KeyboardStyle(Map.of());
    private final int[] values;

    private KeyboardStyle(Map<String, ?> settings) {
        values = new int[OPTIONS.length];
        for (Option option : OPTIONS) values[option.ordinal()] = option.read(settings.get(option.key));
    }

    private KeyboardStyle(int[] values) { this.values = values; }

    static KeyboardStyle from(Map<String, ?> settings) {
        if (settings == null || settings.isEmpty()) return DEFAULT;
        KeyboardStyle style = new KeyboardStyle(settings);
        return style.equals(DEFAULT) ? DEFAULT : style;
    }

    // Immutable copy for a draft preview or a partially refreshed renderer.
    KeyboardStyle with(Option option, int value) {
        if (value != NATIVE && option.read(value) == NATIVE) throw new IllegalArgumentException(option.key);
        if (get(option) == value) return this;
        int[] changed = values.clone();
        changed[option.ordinal()] = value;
        return new KeyboardStyle(changed);
    }

    int get(Option option) { return values[option.ordinal()]; }
    boolean has(Option option) { return get(option) != NATIVE; }
    int or(Option option, int fallback) { return has(option) ? get(option) : fallback; }
    Integer optional(Option option) { return has(option) ? get(option) : null; }
    // A native radius update cannot undo a separately applied blur tint.
    KeyboardStyle afterNativeRadiusChange() {
        return material() ? with(Option.BLUR, NATIVE) : DEFAULT;
    }

    boolean material() { return has(Option.MATERIAL) || has(Option.BASE); }
    boolean keys() {
        return has(Option.TEXT) || has(Option.ICON) || has(Option.KEY)
                || has(Option.PRESSED) || has(Option.OPACITY);
    }
    boolean edges() { return has(Option.HIGHLIGHT) || has(Option.SHADOW); }
    boolean words() { return has(Option.PINYIN) || has(Option.CANDIDATE) || has(Option.FIRST); }
    int keyColor(boolean down) { return get(down ? Option.PRESSED : Option.KEY); }

    // Existing profiles already use pressed/text colors for the native short-press preview.
    int popupText() { return or(Option.POPUP_TEXT, get(Option.TEXT)); }
    boolean hasPopupFill() {
        return has(Option.POPUP_BACKGROUND) || has(Option.PRESSED) || has(Option.POPUP_OPACITY);
    }
    int popupFill(int original) {
        int color = rgb(original, or(Option.POPUP_BACKGROUND, get(Option.PRESSED)));
        return has(Option.POPUP_OPACITY) ? (alpha(get(Option.POPUP_OPACITY)) << 24) | (color & RGB) : color;
    }

    static int rgb(int original, int color) {
        return color == NATIVE ? original : (original & 0xff000000) | (color & RGB);
    }
    static int alpha(int percentage) { return (percentage * 255 + 50) / 100; }

    // Diagnostic data contains appearance numbers only, independent of the current editor.
    Map<String, Integer> snapshot() {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (Option option : OPTIONS) if (has(option)) out.put(option.key, get(option));
        return out;
    }

    @Override public boolean equals(Object other) {
        return other instanceof KeyboardStyle style && Arrays.equals(values, style.values);
    }
    @Override public int hashCode() { return Arrays.hashCode(values); }
}
