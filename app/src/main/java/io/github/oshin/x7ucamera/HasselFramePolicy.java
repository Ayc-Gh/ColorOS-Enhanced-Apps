// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

/** Restrict the blur to the four built-in dark photo frames whose artwork already uses light ink. */
final class HasselFramePolicy {
    private HasselFramePolicy() {}

    static final int MASTER = 9;
    static final int SOLID = 0;
    static final int BLUR = 2;
    static final String BLACK = "#1E1E1E";

    // Ordinary capture uses -1, delayed creation uses 3. Quick previews may omit the 10-bit flag.
    // This is the input stage, distinct from the final compositor's own stage.
    static boolean normal(String mode, boolean live, boolean tenBit, boolean quick, int stage) {
        return "common".equals(mode) && !live && !tenBit && !quick && (stage == -1 || stage == 3);
    }

    static boolean accepts(String style, String brand, boolean capture, boolean gallery,
            boolean visual, boolean settings, boolean export, boolean testPath) {
        if (!capture || gallery || visual || settings || export || testPath
                || !"HASSELBLAD".equals(brand)) return false;
        return builtIn(style);
    }

    private static boolean builtIn(String style) {
        if (style == null) return false;
        return switch (style) {
            case "hassel_style_1", "hassel_style_2", "hassel_style_3", "hassel_style_4" -> true;
            default -> false;
        };
    }

    // No bitmap pixels are read. The OEM renderer uses the six slots as
    // left / top / right / bottom / overlay / gradient.
    static boolean matches(String expected, String style, int original, String color,
            String path, boolean hasColorCard, Object[] layers) {
        return builtIn(expected) && expected.equals(style)
                && original == SOLID && BLACK.equalsIgnoreCase(color)
                && (path == null || path.isEmpty()) && !hasColorCard
                && layers != null && layers.length == 6 && layers[3] != null
                && (layers[1] != null) == "hassel_style_4".equals(style)
                && layers[0] == null && layers[2] == null && layers[4] == null && layers[5] == null;
    }
}
